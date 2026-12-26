package io.github.byturns.app.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.byturns.app.ByturnsApp
import io.github.byturns.app.R
import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import io.github.byturns.app.data.HistoryKeeper
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import io.github.byturns.app.data.Rotation
import io.github.byturns.app.data.Run
import io.github.byturns.app.data.Section
import io.github.byturns.app.text.ListContents
import io.github.byturns.app.text.TextFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate

/** One line on a screen: an item, and the occurrence a tick would change. */
data class ItemRow(
    val item: Item,
    val occurrence: Occurrence?,
    val overdue: Boolean = false,
    val nextDue: LocalDate? = null,
    val lastTimes: List<Outcome> = emptyList(),
    /** Not due yet, but can be ticked already: the day it is due. */
    val earlyDue: LocalDate? = null,
    /** The procedure it opens this time. In a rotation, the one whose turn it is. */
    val procedure: Checklist? = null,
    /** How many of its steps have an answer, out of how many. */
    val answered: Int = 0,
    val steps: Int = 0,
) {
    val isDone get() = occurrence?.outcome == Outcome.DONE
    val canTick get() = occurrence != null || earlyDue != null
    val isSkipped get() = occurrence?.outcome == Outcome.SKIPPED
    val isNotDone get() = occurrence?.outcome == Outcome.NOT_DONE
    /** Whether "Skip this time" and "Not done" can be chosen, or taken back. */
    val canSetAside get() = occurrence?.outcome == Outcome.OPEN || isSkipped || isNotDone
}

data class SectionGroup(val section: Section?, val rows: List<ItemRow>)

/** @property run for a procedure, the run its rows belong to. @property opener the item it was opened from. */
data class ChecklistState(
    val checklist: Checklist, val today: LocalDate, val groups: List<SectionGroup>,
    val run: Run? = null, val opener: Item? = null, val timeIsUp: Boolean = false, val next: Run? = null,
) {
    val rows get() = groups.flatMap { it.rows }
    private val due get() = rows.filter { it.occurrence != null && it.occurrence.outcome != Outcome.PAUSED && it.occurrence.outcome != Outcome.SKIPPED }
    val total get() = due.size
    val done get() = due.count { it.isDone }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val store = (app as ByturnsApp).store
    val backups = (app as ByturnsApp).backups
    val reminders = (app as ByturnsApp).reminders

    /** The question about reminders now on screen. */
    val reminderQuestion = MutableStateFlow<ReminderQuestion?>(null)

    /** The checklist of a reminder that was tapped, until it is on screen. */
    val openList = MutableStateFlow<String?>(null)
    private val day = MutableStateFlow<Day?>(null)

    val look: StateFlow<Look?> = store.lists.watchSettings().map { settings ->
        val byName = settings.associate { it.name to it.value }
        Look(DarkMode.entries.find { it.name == byName[DARK_MODE] } ?: DarkMode.SYSTEM, byName[WALLPAPER_COLOURS] == "true")
    }.shared()

    val checklists: StateFlow<List<Checklist>?> = store.lists.watchChecklists().shared()
    val items: StateFlow<List<Item>?> = store.lists.watchItems().shared()

    val everySection: StateFlow<List<Section>?> = store.lists.watchEverySection().shared()

    /** Text from another app, a file or a paste, until the screen that previews it has opened. */
    val incoming = MutableStateFlow<Incoming?>(null)

    suspend fun readText(file: Uri) = readText(getApplication<Application>().contentResolver, file)

    /** The lists as text, without their history. */
    fun share(context: Context, lists: List<Checklist>) = launch {
        val now = day.value ?: return@launch
        val items = store.lists.items()
        val names = store.lists.checklists().associate { it.id to it.name } + store.lists.rotations().associate { it.id to it.name }
        val opens = items.mapNotNull { item -> names[item.opensProcedureId ?: item.opensRotationId]?.let { item.id to it } }.toMap()
        val contents = lists.map { list -> ListContents(list, store.lists.sections(list.id), items.filter { it.checklistId == list.id }, opens) }
        shareText(context, TextFormat.write(contents, context.getString(R.string.text_comment), now.today, now.engine))
    }

    val today: StateFlow<TodayState?> = day.filterNotNull().flatMapLatest { day ->
        combine(store.lists.watchChecklists(), store.lists.watchItems(), store.history.watchToday(day.today, day.engine.dayStart(day.today)), store.runs.watchProgress()) { lists, items, rows, progress ->
            todayState(day, lists, items, rows, progress.associate { it.runId to it.answered })
        }
    }.flowOn(Dispatchers.Default).shared()

    /** Worked out only while This week is on screen. */
    val week: StateFlow<WeekState?> = day.filterNotNull().flatMapLatest { day ->
        combine(store.lists.watchChecklists(), store.lists.watchItems(), store.history.watchToday(day.today, day.engine.dayStart(day.today)), store.runs.watchProgress()) { lists, items, rows, progress ->
            weekState(day, lists, items, rows, todayState(day, lists, items, rows, progress.associate { it.runId to it.answered }))
        }
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    /** Whether every item shows all it has: for reviewing. The same on every screen. */
    val showDetails = store.lists.watchSettings().map { all -> all.any { it.name == SHOW_DETAILS && it.value == "true" } }.shared()

    fun toggleDetails() = launch { store.changeSetting(SHOW_DETAILS) { if (it == "true") "false" else "true" } }

    val collapsedToday = collapsed(COLLAPSED_TODAY)
    val collapsedWeek = collapsed(COLLAPSED_WEEK)

    private fun collapsed(setting: String): StateFlow<Set<String>?> =
        store.lists.watchSettings().map { all -> all.find { it.name == setting }?.value.asCollapsed() }.shared()

    /** @param setting [COLLAPSED_TODAY] or [COLLAPSED_WEEK]. */
    fun toggleCollapsed(setting: String, lists: Set<String>) = launch {
        val today = day.value?.today ?: return@launch
        store.changeSetting(setting) { saved -> saved.toggled(lists).let { if (setting == COLLAPSED_WEEK) it.withoutPastDays(today) else it } }
    }

    /** Runs while the app is on screen. Starts again when the user changes when a day or week starts. */
    suspend fun keepUpToDate() = store.lists.watchSettings()
        .map { all -> all.filter { it.name == HistoryKeeper.DAY_START || it.name == HistoryKeeper.WEEK_START }.map { it.value } }
        .distinctUntilChanged().collectLatest { followTheDays() }

    /** Fills in what came due, and does it again when the day ends. */
    private suspend fun followTheDays() {
        while (true) {
            store.bringUpToDate()
            val now = store.now()
            val engine = store.keeper.engine()
            val today = engine.dayOf(now.toLocalDateTime())
            day.value = Day(engine, today, now.toLocalDateTime())
            val nextDay = engine.dayStart(today.plusDays(1)).atZone(now.zone)
            delay(Duration.between(now, nextDay).toMillis().coerceAtLeast(1_000) + 500)
        }
    }

    fun checklist(id: String): Flow<ChecklistState?> = day.filterNotNull().flatMapLatest { day ->
        combine(store.lists.watchChecklists(), store.lists.watchSections(id), store.lists.watchItems(), store.history.watchRecent(id), store.runs.watchProgress()) { lists, sections, items, recent, progress ->
            lists.find { it.id == id }?.let { checklistState(day, it, sections, items.filter { item -> item.checklistId == id }, recent, Opens(lists, items, progress.associate { p -> p.runId to p.answered })) }
        }
    }.flowOn(Dispatchers.Default)

    /** @param occurrenceId what it was opened from, or null if from Lists. */
    fun procedure(id: String, occurrenceId: String?): Flow<ChecklistState?> = day.filterNotNull().flatMapLatest { day ->
        combine(
            combine(store.lists.watchChecklists(), store.lists.watchSections(id), store.lists.watchItems(), ::Triple),
            store.runs.watchRuns(id), store.runs.watchSteps(id), store.runs.watchOccurrences(id),
        ) { (lists, sections, items), runs, steps, occurrences -> lists.find { it.id == id }?.let { procedureState(day, it, sections, items, runs, steps, occurrences, occurrenceId) } }
    }.flowOn(Dispatchers.Default)

    val rotations: StateFlow<List<RotationState>?> = combine(
        store.lists.watchRotations(), store.lists.watchEveryEntry(), store.lists.watchChecklists(), store.runs.watchLastDone(),
    ) { rotations, entries, lists, last -> rotationStates(rotations, entries, lists, last) }.flowOn(Dispatchers.Default).shared()

    fun itemHistory(itemId: String): Flow<HistoryState?> = day.filterNotNull().flatMapLatest { day ->
        combine(store.lists.watchChecklists(), store.lists.watchItems(), store.history.watchItem(itemId), store.runs.watchStep(itemId)) { lists, items, rows, steps ->
            val item = items.find { it.id == itemId }
            val list = lists.find { it.id == item?.checklistId }
            if (item == null || list == null) null
            else HistoryState(item, list, day, (if (list.kind == ChecklistKind.PROCEDURE) steps.map { it.asOccurrence(day.engine) } else rows).associateBy { it.dueDate })
        }
    }.flowOn(Dispatchers.Default)

    fun sections(checklistId: String) = store.lists.watchSections(checklistId)

    fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    private fun <T> Flow<T>.shared(): StateFlow<T?> = stateIn(viewModelScope, SharingStarted.Eagerly, null)

    companion object {
        const val DARK_MODE = "dark_mode"
        const val WALLPAPER_COLOURS = "wallpaper_colours"
        const val SHOW_DETAILS = "show_details"
        const val COLLAPSED_TODAY = "collapsed_today"
        const val COLLAPSED_WEEK = "collapsed_week"
    }
}

val Checklist.isProcedure get() = kind == ChecklistKind.PROCEDURE

/** Items of a new kind of list follow the routine, if it is one. */
val Checklist.isRoutine get() = kind == ChecklistKind.ROUTINE
