package io.github.byturns.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.byturns.app.backup.BackupFile
import io.github.byturns.app.backup.HistoryCsv
import io.github.byturns.app.data.ByturnsDatabase
import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.Rotation
import io.github.byturns.app.data.Schedule
import io.github.byturns.app.data.Store
import io.github.byturns.app.text.AddPlan
import io.github.byturns.app.text.Existing
import io.github.byturns.app.text.Line
import io.github.byturns.app.text.ListContents
import io.github.byturns.app.text.Problem
import io.github.byturns.app.text.TextFormat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.StringReader
import java.io.StringWriter
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ProcedureStateTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ByturnsDatabase::class.java).build()
    private var now = ZonedDateTime.parse("2026-12-21T10:00Z[Europe/London]") // a Monday
    private val store = Store(db) { now }

    @After fun close() = db.close()

    private suspend fun day() = store.keeper.engine().let { Day(it, it.dayOf(now.toLocalDateTime()), now.toLocalDateTime()) }
    private suspend fun has() = Existing(store.lists.checklists(), store.lists.everySection().filter { it.state.deletedAt == null }, store.lists.watchItems().first(), store.lists.rotations())
    private suspend fun plan(text: String) = day().let { AddPlan.of(TextFormat.lines(text), has(), null, "New", it.today, it.engine) { "green" } }
    private suspend fun paste(text: String) = plan(text).also { plan ->
        assertEquals(emptyList<Any>(), plan.bad)
        plan.toSave(plan.items.map { it.line }.toSet()).let { store.saveAll(it.lists, it.sections, it.items) }
    }
    private suspend fun item(text: String) = store.lists.items().single { it.text == text }
    private suspend fun shown(name: String, opener: String? = null): ChecklistState {
        val list = store.lists.checklists().single { it.name == name && it.isProcedure }
        val occurrence = opener?.let { store.history.forItem(item(it).id).last().id }
        return procedureState(
            day(), list, store.lists.sections(list.id), store.lists.watchItems().first(), store.runs.watchRuns(list.id).first(), store.runs.watchSteps(list.id).first(),
            store.runs.watchOccurrences(list.id).first(), occurrence,
        )
    }
    private suspend fun today() = todayState(
        day(), store.lists.checklists(), store.lists.watchItems().first(), store.history.watchToday(day().today, day().engine.dayStart(day().today)).first(),
        store.runs.watchProgress().first().associate { it.runId to it.answered },
    )
    private suspend fun answer(state: ChecklistState, vararg answers: Pair<String, Outcome>) = store.markSteps(state.run!!, answers.associate { (name, outcome) -> state.rows.single { it.item.text == name }.item.id to outcome })

    private val stretching = """
        # Morning every day 06:00
        Stretch !key !opens Stretching
        Drink water
        # Stretching !procedure
        Calves
        > Knee bent
        ## Upper body
        Wrists
        Shoulders
    """.trimIndent()

    @Test fun aPastedProcedureIsOpenedByItsItem() = runTest {
        paste(stretching)
        assertEquals(listOf(ChecklistKind.ROUTINE, ChecklistKind.PROCEDURE), store.lists.checklists().map { it.kind })
        val row = today().due.single().rows.first()
        assertEquals(listOf("Stretching", 0, 3), listOf(row.procedure!!.name, row.answered, row.steps))
        answer(shown("Stretching", "Stretch"), "Calves" to Outcome.DONE)
        assertEquals(1, today().due.single().rows.first().answered)
        val state = shown("Stretching", "Stretch")
        assertEquals(listOf(1, 3), listOf(state.done, state.total))
        assertEquals("Stretch", state.opener!!.text)
        assertEquals(listOf(null, "Upper body"), state.groups.map { it.section?.name })
        // From Lists it is the same run, as it is due.
        assertEquals(state.run!!.id, shown("Stretching").run!!.id)
        // Pasting it again changes nothing.
        assertTrue(plan(stretching).items.all { it.isSame })
    }

    @Test fun eachStepShowsItsLastTimes() = runTest {
        paste(stretching)
        answer(shown("Stretching", "Stretch"), "Calves" to Outcome.DONE, "Wrists" to Outcome.SKIPPED, "Shoulders" to Outcome.NOT_DONE)
        now = now.plusDays(1); store.bringUpToDate()
        now = now.plusDays(1); store.bringUpToDate()
        val rows = shown("Stretching", "Stretch").rows.associate { it.item.text to it.lastTimes }
        assertEquals(listOf(Outcome.DONE, Outcome.NOT_DONE), rows["Calves"])
        assertEquals(listOf(Outcome.SKIPPED, Outcome.NOT_DONE), rows["Wrists"])
        val calves = store.runs.watchStep(item("Calves").id).first().map { it.asOccurrence(day().engine) }
        assertEquals(listOf(21, 22), calves.map { it.dueDate.dayOfMonth })
    }

    @Test fun aRowMarkedNotDoneStaysOnTodayAndCounts() = runTest {
        paste(stretching)
        store.mark(store.history.forItem(item("Drink water").id).last().id, Outcome.NOT_DONE)
        val row = today().due.single().rows.last()
        assertTrue(row.isNotDone)
        assertEquals(listOf(Outcome.SKIPPED, Outcome.OPEN), row.setAsideChoices)
        store.mark(store.history.forItem(item("Drink water").id).last().id, Outcome.SKIPPED)
        assertEquals(1, today().due.single().rows.size)
    }

    @Test fun aRotationShowsWhoseTurnItIs() = runTest {
        paste("# Kitchen !procedure\nWipe\n# Bathroom !procedure\nScrub")
        val rooms = store.lists.checklists().map { it.id }
        store.saveRotation(Rotation("rooms", "Rooms", state = unsaved), rooms)
        paste("# Chores\nClean every mon !opens rooms")
        suspend fun turn() = rotationStates(store.lists.rotations(), store.lists.watchEveryEntry().first(), store.lists.checklists(), store.runs.watchLastDone().first()).single()
        assertEquals("Kitchen", turn().now!!.procedure.name)
        assertEquals("Kitchen", today().due.single().rows.single().procedure!!.name)
        answer(shown("Kitchen", "Clean"), "Wipe" to Outcome.DONE)
        assertEquals("Bathroom", turn().now!!.procedure.name)
        assertEquals(day().today, turn().turns.first().lastDone)
        assertNull(turn().turns.last().lastDone)
        // What was done today is still the kitchen.
        assertEquals("Kitchen", today().due.single().rows.single().procedure!!.name)
        store.undo()
        assertEquals("Kitchen", turn().now!!.procedure.name)
    }

    @Test fun aRoutineCanBeTurnedIntoAProcedureOfTheSameName() = runTest {
        paste("# Stretching every day\nCalves\n# Morning every day\nStretch")
        paste("# Stretching !procedure\nCalves\nHips\n# Morning\nStretch !opens Stretching")
        assertEquals(listOf(ChecklistKind.ROUTINE, ChecklistKind.ROUTINE, ChecklistKind.PROCEDURE), store.lists.checklists().map { it.kind })
        assertEquals("Stretching", today().due.last().rows.single().procedure!!.name)
    }

    @Test fun whatIsWrongInAProcedureIsSaid() = runTest {
        suspend fun problems(text: String) = plan(text).bad.map { it.line to it.bad.problem }
        assertEquals(listOf(1 to Problem.STEP_HAS_NO_DAYS), problems("# Pack !procedure\nSocks every day"))
        assertEquals(listOf(0 to Problem.STEP_HAS_NO_DAYS), problems("# Pack every day !procedure\nSocks"))
        assertEquals(listOf(1 to Problem.NO_SUCH_PROCEDURE), problems("# Trips\nPack every mon !opens Packing"))
        assertEquals(listOf(1 to Problem.NEEDS_NAME), problems("# Trips\nPack !opens"))
        assertEquals(listOf(1 to Problem.NOT_UNDERSTOOD), problems("# Trips\nPack !procedure"))
        assertEquals("Say !opens twice", (TextFormat.read("\"Say !opens twice\"", day().today) as Line.Entry).text)
        // An item isn't linked to a procedure left out of the paste.
        val plan = plan("# Trips\nPack every mon !opens Packing\n# Packing !procedure\nSocks")
        assertNull(plan.toSave(setOf(1)).items.single().opensProcedureId)
    }

    @Test fun writtenAsTextItReadsBackTheSame() = runTest {
        paste(stretching)
        val names = store.lists.checklists().associate { it.id to it.name }
        val items = store.lists.watchItems().first()
        val contents = store.lists.checklists().map { list ->
            ListContents(list, store.lists.sections(list.id), items.filter { it.checklistId == list.id }, items.mapNotNull { item -> names[item.opensProcedureId]?.let { item.id to it } }.toMap())
        }
        val text = TextFormat.write(contents, "comment", day().today, day().engine)
        assertTrue(text, "# Stretching !procedure" in text && "Stretch !key !opens Stretching" in text)
        assertTrue(plan(text).let { plan -> plan.bad.isEmpty() && plan.items.all { it.isSame } })
    }

    @Test fun stepsAreInTheBackupAndTheTable() = runTest {
        paste(stretching)
        answer(shown("Stretching", "Stretch"), "Calves" to Outcome.DONE)
        val file = StringWriter().also { BackupFile.write(db, now, it) }.toString()
        val table = StringWriter().also { HistoryCsv.write(db, it) }.toString()
        assertTrue(table, table.lines().any { it.startsWith("Stretching,,Calves,2026-12-21,,done,,2026-12-21T10:00,false,") })
        store.replaceWith(BackupFile.read(StringReader(file)))
        assertEquals(1, shown("Stretching", "Stretch").done)
        // One made before there were runs restores as well.
        val older = file.replace(Regex("\"runs\":\\[.*?],\"run_steps\":\\[.*?],"), "").replace("\"schema\":4", "\"schema\":3")
        assertFalse("run_steps" in older)
        store.replaceWith(BackupFile.read(StringReader(older)))
        assertEquals(0, shown("Stretching", "Stretch").done)
        assertEquals(3, shown("Stretching", "Stretch").total)
    }
}
