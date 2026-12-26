package io.github.byturns.app.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.byturns.app.data.Outcome.DONE
import io.github.byturns.app.data.Outcome.NOT_DONE
import io.github.byturns.app.data.Outcome.OPEN
import io.github.byturns.app.data.Outcome.SKIPPED
import io.github.byturns.app.schedule.RotationQueue
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProcedureTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ByturnsDatabase::class.java).build()
    private var now = ZonedDateTime.parse("2026-12-05T10:00Z[Europe/London]") // a Saturday
    private val store = Store(db) { now }
    private val unsaved = RowState(Instant.EPOCH)

    @After fun close() = db.close()

    private fun list(id: String, kind: ChecklistKind) = Checklist(id, id, kind, colour = "green", position = 0, state = unsaved)
    private suspend fun procedure(id: String, vararg steps: String) {
        store.saveChecklist(list(id, ChecklistKind.PROCEDURE))
        for (step in steps) store.saveItem(Item(step, id, text = step, position = 0, state = unsaved))
    }
    private suspend fun stretch(rule: String = "FREQ=DAILY") {
        store.saveChecklist(list("day", ChecklistKind.RECURRING))
        procedure("stretching", "calves", "hips", "wrists")
        store.saveItem(Item("stretch", "day", text = "Stretch", position = 0, schedule = Schedule(rule), opensProcedureId = "stretching", state = unsaved))
    }
    private suspend fun latest(item: String = "stretch") = store.history.forItem(item).last()
    private suspend fun run() = latest().let { RunKeeper.runOf(it, listOfNotNull(store.runs.run(it.id)))!! }
    private suspend fun steps(run: String) = store.runs.steps(run).associate { it.itemId to it.outcome }
    private suspend fun answer(vararg steps: Pair<String, Outcome>) = store.markSteps(run(), steps.toMap())

    /** The plan's check for step 17. */
    @Test fun aRoomEachWeekend() = runTest {
        store.saveChecklist(list("chores", ChecklistKind.RECURRING))
        for (room in listOf("bathroom", "kitchen", "landing")) procedure(room, "$room floor", "$room dust")
        store.saveRotation(Rotation("rooms", "Rooms", state = unsaved), listOf("bathroom", "kitchen", "landing"))
        store.saveItem(Item("clean", "chores", text = "Clean", position = 0, schedule = Schedule("FREQ=WEEKLY;BYDAY=SA"), opensRotationId = "rooms", state = unsaved))
        assertEquals("bathroom", latest("clean").procedureId)
        store.mark(latest("clean").id, DONE)
        assertEquals(mapOf("bathroom floor" to DONE, "bathroom dust" to DONE), steps(latest("clean").id))

        now = now.plusWeeks(1); store.bringUpToDate()
        assertEquals("kitchen", latest("clean").procedureId)
        now = now.plusWeeks(1); store.bringUpToDate() // not done on weekend 2
        assertEquals("kitchen", latest("clean").procedureId)
        store.skipTurn("rooms")
        assertEquals("kitchen" to SKIPPED, latest("clean").let { it.procedureId to it.outcome })
        now = now.plusWeeks(1); store.bringUpToDate()
        assertEquals("landing", latest("clean").procedureId)
        assertEquals(listOf(DONE, NOT_DONE, SKIPPED, OPEN), store.history.forItem("clean").map { it.outcome })
    }

    @Test fun answeringEveryStepFinishesIt() = runTest {
        stretch()
        answer("calves" to DONE)
        assertEquals(OPEN, latest().outcome)
        assertEquals(1, store.runs.watchProgress().first().single().answered)
        answer("hips" to SKIPPED)
        answer("wrists" to NOT_DONE)
        assertEquals(DONE, latest().outcome)
        assertNotNull(run().finishedAt)
        answer("wrists" to OPEN)
        assertEquals(OPEN, latest().outcome)
        assertNull(run().finishedAt)
        store.undo()
        assertEquals(DONE, latest().outcome)
    }

    @Test fun whatTheStepsCountAsTogether() {
        assertEquals(OPEN, RunKeeper.together(emptyList()))
        assertEquals(OPEN, RunKeeper.together(listOf(DONE, OPEN)))
        assertEquals(DONE, RunKeeper.together(listOf(NOT_DONE, DONE, SKIPPED)))
        assertEquals(NOT_DONE, RunKeeper.together(listOf(NOT_DONE, SKIPPED)))
        assertEquals(SKIPPED, RunKeeper.together(listOf(SKIPPED, SKIPPED)))
    }

    @Test fun theBoxTicksEveryStepButKeepsTheirOwnAnswers() = runTest {
        stretch()
        answer("hips" to SKIPPED)
        store.mark(latest().id, DONE)
        assertEquals(mapOf("calves" to DONE, "hips" to SKIPPED, "wrists" to DONE), steps(latest().id))
        store.mark(latest().id, OPEN)
        assertEquals(mapOf("calves" to OPEN, "hips" to SKIPPED, "wrists" to OPEN), steps(latest().id))
        store.undo(); store.undo()
        assertEquals(mapOf("hips" to SKIPPED), steps(latest().id))
        store.redo()
        assertEquals(DONE, latest().outcome)
        assertEquals(DONE, steps(latest().id)["wrists"])
    }

    @Test fun halfDoneIsNotDoneOnceItsTimeIsUp() = runTest {
        stretch()
        val first = latest().id
        answer("calves" to DONE)
        now = now.plusDays(2); store.bringUpToDate()
        assertEquals(listOf(NOT_DONE, NOT_DONE, OPEN), store.history.forItem("stretch").map { it.outcome })
        assertEquals(mapOf("calves" to DONE, "hips" to NOT_DONE, "wrists" to NOT_DONE), steps(first))
        // A day the app wasn't opened counts for the steps too.
        assertEquals(3, steps(store.history.forItem("stretch")[1].id).values.count { it == NOT_DONE })
        // Correcting a step doesn't say the whole was done, but correcting the whole changes the steps that were missed.
        store.markSteps(store.runs.run(first)!!, mapOf("calves" to NOT_DONE))
        assertEquals(NOT_DONE, store.history.byId(first)!!.outcome)
        store.mark(first, DONE)
        assertEquals(setOf(DONE), steps(first).values.toSet())
    }

    @Test fun aStepAddedLaterDoesNotOpenAFinishedOne() = runTest {
        stretch()
        store.mark(latest().id, DONE)
        store.saveItem(Item("neck", "stretching", text = "neck", position = 9, state = unsaved))
        answer("hips" to NOT_DONE)
        assertEquals(DONE, latest().outcome)
        assertEquals(3, steps(latest().id).size)
    }

    @Test fun openedFromListsItIsAnExtraTimeThatEndsWithItsDay() = runTest {
        procedure("packing", "socks", "charger")
        fun day() = now.toLocalDate()
        suspend fun shown() = RunKeeper.runNow("packing", emptyList(), store.runs.watchRuns("packing").first(), day())
        store.markSteps(shown(), mapOf("socks" to DONE))
        assertEquals(OPEN, shown().outcome)
        store.markSteps(shown(), mapOf("charger" to DONE))
        val finished = shown()
        assertEquals(DONE, finished.outcome)
        store.start(RunKeeper.newRun("packing", store.runs.watchRuns("packing").first(), day()))
        assertEquals(OPEN, shown().outcome)
        assertEquals(emptyMap<String, Outcome>(), steps(shown().id))
        store.undo()
        assertEquals(finished.id, shown().id)
        store.redo()
        store.markSteps(shown(), mapOf("socks" to DONE))
        val second = shown().id
        now = now.plusDays(1); store.bringUpToDate()
        assertEquals(mapOf("socks" to DONE, "charger" to NOT_DONE), steps(second))
        assertEquals(OPEN, shown().outcome)
        assertEquals(2, store.runs.watchRuns("packing").first().size)
    }

    @Test fun doneEarlyDoesItsStepsToo() = runTest {
        stretch("FREQ=WEEKLY;BYDAY=SU")
        store.markEarly("stretch", now.toLocalDate().plusDays(1))
        assertEquals(setOf(DONE), steps(latest().id).values.toSet())
        assertEquals(3, steps(latest().id).size)
    }

    @Test fun markedNotDoneDuringTheDayItStaysThatWay() = runTest {
        stretch()
        store.mark(latest().id, NOT_DONE)
        store.bringUpToDate()
        assertEquals(NOT_DONE, latest().outcome)
        assertEquals(false, latest().editedLater)
        store.mark(latest().id, OPEN)
        assertEquals(OPEN, latest().outcome)
    }

    @Test fun deletingAProcedureLeavesItsItemAndPassesTheTurnOn() = runTest {
        stretch()
        for (room in listOf("a", "b", "c")) procedure(room, "$room 1")
        store.saveRotation(Rotation("rooms", "Rooms", state = unsaved), listOf("a", "b", "c"))
        suspend fun turn() = store.lists.rotation("rooms")!!.let { RotationQueue.current(store.lists.allEntries("rooms"), it.currentEntryId)?.procedureId }
        store.skipTurn("rooms")
        assertEquals("b", turn())
        store.deleteChecklist("b")
        assertEquals("c", turn())
        store.undo()
        assertEquals("b", turn())
        store.saveRotation(store.lists.rotation("rooms")!!, listOf("c", "b"))
        assertEquals("b", turn())
        store.skipTurn("rooms")
        assertEquals("c", turn())

        store.deleteChecklist("stretching")
        assertNull(store.lists.item("stretch")!!.opensProcedureId)
        assertNull(latest().procedureId)
        store.undo()
        assertEquals("stretching", latest().procedureId)
    }
}
