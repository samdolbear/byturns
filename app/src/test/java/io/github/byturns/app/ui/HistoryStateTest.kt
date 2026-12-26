package io.github.byturns.app.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.byturns.app.data.ByturnsDatabase
import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import io.github.byturns.app.data.HistoryKeeper
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.Schedule
import io.github.byturns.app.data.Store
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
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HistoryStateTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), ByturnsDatabase::class.java).build()
    private var now = ZonedDateTime.parse("2026-12-21T10:00Z[Europe/London]") // a Monday
    private val store = Store(db) { now }
    private val december = YearMonth.of(2026, 12)

    @After fun close() = db.close()

    private suspend fun make(rule: String = "FREQ=DAILY", keep: Boolean = false) {
        store.saveChecklist(Checklist("chores", name = "Chores", kind = ChecklistKind.RECURRING, colour = "green", position = 0, state = unsaved))
        store.saveItem(Item("a", "chores", text = "a", position = 0, schedule = Schedule(rule), keepUntilDone = keep, state = unsaved))
    }

    private suspend fun history(): HistoryState {
        store.bringUpToDate()
        val engine = store.keeper.engine()
        val day = Day(engine, engine.dayOf(now.toLocalDateTime()), now.toLocalDateTime())
        return HistoryState(store.lists.item("a")!!, store.lists.checklist("chores")!!, day, store.history.watchItem("a").first().associateBy { it.dueDate })
    }

    private suspend fun row(day: Int) = history().rows.getValue(december.atDay(day))
    private suspend fun today() = history().let { todayState(it.day, listOf(it.checklist), listOf(it.item), it.rows.values.toList()) }

    /** The plan's check for step 11. */
    @Test fun aPastDayChangedToDoneShowsInTheHistory() = runTest {
        make()
        now = now.plusDays(3)
        assertEquals(Outcome.NOT_DONE, row(22).outcome)
        assertEquals(0 to 3, history().tally(december))
        store.mark(row(22).id, Outcome.DONE)
        assertEquals(Outcome.DONE, row(22).outcome)
        assertTrue(row(22).editedLater)
        // Known to be done, but not when.
        assertNull(row(22).doneAt)
        assertEquals(1 to 3, history().tally(december))
        now = now.plusDays(1)
        assertEquals(Outcome.DONE, row(22).outcome)
        store.undo()
        assertEquals(Outcome.NOT_DONE, row(22).outcome)
    }

    @Test fun whatADayCanBeChangedToDependsOnWhetherItsTimeIsUp() = runTest {
        make("FREQ=WEEKLY;BYDAY=MO,WE,FR")
        now = now.plusDays(2)
        store.mark(row(23).id, Outcome.DONE)
        store.markEarly("a", december.atDay(25))
        val history = history()
        assertEquals(listOf(Outcome.DONE, Outcome.SKIPPED, Outcome.NOT_DONE), history.choices(row(21)))
        assertEquals(listOf(Outcome.DONE, Outcome.SKIPPED, Outcome.NOT_DONE, Outcome.OPEN), history.choices(row(23)))
        assertEquals(listOf(Outcome.DONE, Outcome.OPEN), history.choices(row(25)))
    }

    @Test fun anOverdueItemCanBePutBackToOpen() = runTest {
        make("FREQ=MONTHLY;BYMONTHDAY=21", keep = true)
        now = now.plusDays(20)
        assertTrue(Outcome.OPEN in history().choices(row(21)))
        store.mark(row(21).id, Outcome.DONE)
        store.mark(row(21).id, Outcome.OPEN)
        assertEquals(1, today().overdue.size)
    }

    @Test fun aSkippedItemLeavesTodayAndIsNotCounted() = runTest {
        make()
        assertFalse(today().isEmpty)
        store.mark(row(21).id, Outcome.SKIPPED)
        assertTrue(today().isEmpty)
        assertEquals(0 to 0, history().tally(december))
        now = now.plusDays(1)
        assertEquals(Outcome.SKIPPED, row(21).outcome)
        assertFalse(today().isEmpty)
    }

    @Test fun onlyWhatIsDueAndNotDoneCanBeSkipped() = runTest {
        make("FREQ=WEEKLY;BYDAY=MO,WE")
        val item = history().item
        assertTrue(ItemRow(item, row(21)).canSetAside)
        store.mark(row(21).id, Outcome.SKIPPED)
        assertTrue(ItemRow(item, row(21)).canSetAside)
        store.mark(row(21).id, Outcome.DONE)
        assertFalse(ItemRow(item, row(21)).canSetAside)
        assertFalse(ItemRow(item, null, earlyDue = december.atDay(23)).canSetAside)
    }

    /** Step 29 of the plan: the next time it is due stays as it was. */
    @Test fun skippingLeavesTheNextTimeAlone() = runTest {
        make("FREQ=WEEKLY;BYDAY=MO,WE")
        store.mark(row(21).id, Outcome.SKIPPED)
        now = now.plusDays(2)
        assertEquals(mapOf(21 to Outcome.SKIPPED, 23 to Outcome.OPEN), history().rows.map { it.key.dayOfMonth to it.value.outcome }.toMap())
    }

    @Test fun aMonthIsLaidOutInWholeWeeks() = runTest {
        make()
        val weeks = history().weeks(december)
        // 1 December 2026 is a Tuesday.
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), weeks.first().map { it?.dayOfMonth })
        assertEquals(listOf(28, 29, 30, 31, null, null, null), weeks.last().map { it?.dayOfMonth })
        assertEquals((1..31).toList(), weeks.flatten().filterNotNull().map(LocalDate::getDayOfMonth))
        store.saveSetting(HistoryKeeper.WEEK_START, "SUNDAY")
        assertEquals(listOf(null, null, 1, 2, 3, 4, 5), history().weeks(december).first().map { it?.dayOfMonth })
    }

    @Test fun theMonthsRunFromTheFirstTimeItWasDueToNow() = runTest {
        make()
        now = now.plusMonths(2)
        val history = history()
        assertEquals(december to YearMonth.of(2027, 2), history.firstMonth to history.lastMonth)
    }
}
