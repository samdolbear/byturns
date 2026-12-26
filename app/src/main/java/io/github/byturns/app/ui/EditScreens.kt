package io.github.byturns.app.ui

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.TimePickerDialogDefaults
import androidx.compose.material3.TimePickerDisplayMode
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Checklist
import io.github.byturns.app.data.ChecklistKind
import io.github.byturns.app.data.HistoryKeeper
import io.github.byturns.app.data.Item
import io.github.byturns.app.data.Reminder
import io.github.byturns.app.data.Schedule
import io.github.byturns.app.data.isSet
import io.github.byturns.app.data.newId
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.MonthDay
import java.time.format.TextStyle

/** The parts of a schedule being edited, in a form that survives the phone being turned. */
private val ReminderSaver = listSaver<Reminder, String>(
    { listOf(it.minutesBefore?.toString().orEmpty(), it.daysBefore?.toString().orEmpty(), it.time?.toString().orEmpty()) },
    { (minutes, days, time) -> Reminder(minutes.toIntOrNull(), days.toIntOrNull(), time.ifEmpty { null }?.let(LocalTime::parse)) },
)

internal class ScheduleForm(pattern: Pattern, start: LocalDate?, time: LocalTime?) {
    constructor(schedule: Schedule, inRoutine: Boolean) : this(schedule.pattern(inRoutine), schedule.start, schedule.time)

    var pattern by mutableStateOf(pattern)
    var start by mutableStateOf(start)
    var time by mutableStateOf(time)

    /** @param base the schedule as it was. An unchanged repeat keeps its rule and its first day; a new one starts today or later. */
    fun applyTo(base: Schedule, inRoutine: Boolean, today: LocalDate): Schedule =
        if (base.pattern(inRoutine) == pattern && base.start != null) base.copy(start = start, time = time)
        else base.with(pattern).copy(start = maxOf(start ?: today, today), time = time)

    fun choose(repeat: Repeat, today: LocalDate) {
        if (repeat == pattern.repeat) return
        pattern = Pattern(
            repeat, every = if (repeat == Repeat.EVERY_DAYS) 2 else 1, days = pattern.days.ifEmpty { setOf(today.dayOfWeek) },
            weeks = setOf(weekOfMonth(today)), dates = setOf(today.dayOfMonth.takeIf { it <= 28 } ?: LAST), yearly = MonthDay.from(maxOf(start ?: today, today)),
        ).only()
    }

    /** Leaves out what this kind of repeat doesn't use, so that two equal repeats compare as equal. */
    private fun Pattern.only() = copy(
        days = if (repeat == Repeat.ON_DAYS || repeat == Repeat.MONTHLY) days else emptySet(), weeks = if (repeat == Repeat.MONTHLY) weeks else emptySet(),
        dates = if (repeat == Repeat.MONTH_DATES) dates else emptySet(), yearly = if (repeat == Repeat.YEARLY) yearly else null,
    )

    companion object {
        val Saver = listSaver<ScheduleForm, String>(
            {
                val p = it.pattern
                listOf(p.repeat.name, p.every.toString(), p.days.joinToString(","), p.weeks.joinToString(","), p.dates.joinToString(","),
                    p.yearly?.toString().orEmpty(), it.start?.toString().orEmpty(), it.time?.toString().orEmpty())
            },
            { saved ->
                fun <T> parts(i: Int, read: (String) -> T) = saved[i].split(",").filter { it.isNotEmpty() }.map(read)
                ScheduleForm(
                    Pattern(
                        Repeat.valueOf(saved[0]), saved[1].toInt(), parts(2, DayOfWeek::valueOf).toSet(), parts(3, String::toInt).toSet(),
                        parts(4, String::toInt).toSet(), parts(5, MonthDay::parse).firstOrNull(),
                    ),
                    parts(6, LocalDate::parse).firstOrNull(), parts(7, LocalTime::parse).firstOrNull(),
                )
            },
        )
    }
}

@Composable
fun EditItemScreen(itemId: String?, listId: String?, model: AppViewModel, nav: Navigator, undo: UndoBar) {
    val lists = model.checklists.collectAsStateWithLifecycle().value ?: return
    val items = model.items.collectAsStateWithLifecycle().value ?: return
    val state = model.today.collectAsStateWithLifecycle().value ?: return
    val today = state.today
    val old = remember { items.find { it.id == itemId } }
    if (itemId != null && old == null) return LaunchedEffect(Unit) { nav.back() }

    val newItemId = rememberSaveable { newId() }
    var chosenList by rememberSaveable { mutableStateOf(old?.checklistId ?: listId ?: lists.firstOrNull { !it.isProcedure }?.id) }
    val list = lists.find { it.id == chosenList } ?: return
    var text by rememberSaveable { mutableStateOf(old?.text.orEmpty()) }
    var sectionId by rememberSaveable { mutableStateOf(old?.sectionId) }
    var note by rememberSaveable { mutableStateOf(old?.note.orEmpty()) }
    var isKey by rememberSaveable { mutableStateOf(old?.isKey ?: false) }
    var keep by rememberSaveable { mutableStateOf(old?.keepUntilDone ?: false) }
    var reminder by rememberSaveable(stateSaver = ReminderSaver) { mutableStateOf(old?.reminder ?: Reminder()) }
    val schedule = rememberSaveable(list.isRoutine, saver = ScheduleForm.Saver) {
        ScheduleForm(old?.schedule ?: if (list.isRoutine) Schedule() else Schedule("FREQ=DAILY"), list.isRoutine)
    }
    // "p/" or "r/", then the ID of the procedure or rotation it opens.
    var opens by rememberSaveable { mutableStateOf(old?.opensProcedureId?.let { "p/$it" } ?: old?.opensRotationId?.let { "r/$it" }) }
    val rotations = model.rotations.collectAsStateWithLifecycle().value.orEmpty()
    val sections by remember(list.id) { model.sections(list.id) }.collectAsStateWithLifecycle(null)
    val deleted = stringResource(R.string.deleted)
    var pasted by rememberSaveable { mutableStateOf<String?>(null) }

    fun save() {
        val base = old ?: Item(newItemId, list.id, text = "", position = 0, state = unsaved)
        val item = base.copy(
            checklistId = list.id, sectionId = sectionId?.takeIf { id -> sections?.any { it.id == id } != false }, text = text.trim().ifEmpty { base.text }, note = note.trim(),
            isKey = isKey, keepUntilDone = keep, schedule = schedule.applyTo(base.schedule, list.isRoutine, today), reminder = reminder,
            opensProcedureId = opens?.takeIf { it.startsWith("p/") }?.drop(2), opensRotationId = opens?.takeIf { it.startsWith("r/") }?.drop(2),
        )
        if (reminder.isSet && reminder != base.reminder) model.reminderQuestion.value = ReminderQuestion.NOTIFICATIONS
        model.launch { model.store.saveItem(item) }
    }

    EditScreen(if (old == null) R.string.new_item else R.string.edit_item, old == null, text.isNotBlank(), nav, ::save,
        onDelete = old?.let { item -> {
            model.launch { model.store.deleteItem(item.id); undo.show(deleted.format(item.text), model) }
            nav.back()
        } },
    ) {
        NameField(R.string.item_text, text, isNew = old == null) {
            // Several lines at once are a paste. Enter, one key at a time, isn't.
            if (old == null && it.length > text.length + 1 && it.lines().count(String::isNotBlank) > 1) pasted = it else text = it
        }
        Choice(R.string.list, list.name, lists.filter { it.isProcedure == list.isProcedure }.map { it.id to it.name }) { chosenList = it; sectionId = null }
        if (!sections.isNullOrEmpty()) {
            val none = stringResource(R.string.no_section)
            Choice(R.string.section, sections.orEmpty().find { it.id == sectionId }?.name ?: none, listOf(null to none) + sections.orEmpty().map { it.id to it.name }) { sectionId = it }
        }
        // A step has no day of its own, so it has nothing to do with repeats, times and reminders.
        val choices = listOf(null to stringResource(R.string.opens_nothing)) + lists.filter { it.isProcedure }.map { "p/${it.id}" to it.name } +
            rotations.map { "r/${it.rotation.id}" to stringResource(R.string.rotation_named, it.rotation.name) }
        if (!list.isProcedure && choices.size > 1) Choice(R.string.opens, choices.find { it.first == opens }?.second ?: choices.first().second, choices) { opens = it }
        if (!list.isProcedure) RepeatFields(schedule, schedule.applyTo(old?.schedule ?: Schedule(), list.isRoutine, today), list.isRoutine, state) { keep = true }
        if (!list.isProcedure) TimeField(schedule)
        // A routine's own time counts for the items that follow it.
        if (!list.isProcedure) ReminderField(reminder, schedule.time != null || (list.isRoutine && schedule.pattern.repeat == Repeat.WITH_ROUTINE && list.schedule.time != null)) { reminder = it }
        if (old != null) Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { save(); nav.renew(); nav.open("history/${old.id}") }.padding(vertical = 12.dp)) {
            Text(stringResource(R.string.history), style = MaterialTheme.typography.bodyLarge)
            Text(stringResource(R.string.history_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SwitchRow(R.string.key_item_title, R.string.key_item_note, isKey) { isKey = it }
        if (!list.isProcedure) SwitchRow(R.string.keep_title, R.string.keep_note, keep) { keep = it }
        OutlinedTextField(
            note, { note = it }, Modifier.fillMaxWidth().padding(top = 8.dp), minLines = 2, label = { Text(stringResource(R.string.note)) },
            placeholder = { Text(stringResource(R.string.note_hint)) }, keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
        )
    }
    pasted?.let { lines ->
        AlertDialog(
            { pasted = null },
            title = { Text(stringResource(R.string.add_as_several, lines.lines().count(String::isNotBlank))) },
            text = { Text(stringResource(R.string.add_as_several_note)) },
            confirmButton = { TextButton({ pasted = null; nav.back(); model.incoming.value = Incoming(lines); nav.openAgain("addText/${list.id}") }) { Text(stringResource(R.string.preview)) } },
            dismissButton = { TextButton({ pasted = null; text = lines }) { Text(stringResource(R.string.as_one_item)) } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EditChecklistScreen(id: String, model: AppViewModel, nav: Navigator, undo: UndoBar) {
    val lists = model.checklists.collectAsStateWithLifecycle().value ?: return
    val state = model.today.collectAsStateWithLifecycle().value ?: return
    val today = state.today
    val old = remember { lists.find { it.id == id } }
    if (id.isNotEmpty() && old == null) return LaunchedEffect(Unit) { nav.back() }

    val newListId = rememberSaveable { newId() }
    var name by rememberSaveable { mutableStateOf(old?.name.orEmpty()) }
    var kind by rememberSaveable { mutableStateOf(old?.kind ?: ChecklistKind.ROUTINE) }
    var colour by rememberSaveable { mutableStateOf(old?.colour ?: ListColour.next(lists.size)) }
    val schedule = rememberSaveable(saver = ScheduleForm.Saver) { ScheduleForm(old?.schedule?.takeIf { it.rule != null } ?: Schedule("FREQ=DAILY"), false) }
    val deleted = stringResource(R.string.deleted)

    fun save() {
        val base = old ?: Checklist(newListId, name = "", kind = kind, colour = colour, position = 0, state = unsaved)
        val its = if (kind == ChecklistKind.ROUTINE) schedule.applyTo(base.schedule, false, today) else base.schedule
        model.launch { model.store.saveChecklist(base.copy(name = name.trim().ifEmpty { base.name }, kind = kind, colour = colour, schedule = its)) }
    }

    EditScreen(if (old == null) R.string.new_checklist else R.string.edit_checklist, old == null, name.isNotBlank(), nav, ::save, onAdded = { nav.open("list/$newListId") },
        onDelete = old?.let { list -> {
            model.launch { model.store.deleteChecklist(list.id); undo.show(deleted.format(list.name), model) }
            nav.tab(Navigator.LISTS)
        } },
    ) {
        NameField(R.string.checklist_name, name, isNew = old == null) { name = it }
        // The kind is chosen once: changing it later would change what every item's history means.
        if (old == null) {
            FieldLabel(R.string.kind)
            RadioRow(stringResource(R.string.kind_routine), kind == ChecklistKind.ROUTINE, stringResource(R.string.kind_routine_note)) { kind = ChecklistKind.ROUTINE }
            RadioRow(stringResource(R.string.kind_recurring), kind == ChecklistKind.RECURRING, stringResource(R.string.kind_recurring_note)) { kind = ChecklistKind.RECURRING }
            RadioRow(stringResource(R.string.kind_procedure), kind == ChecklistKind.PROCEDURE, stringResource(R.string.kind_procedure_note)) { kind = ChecklistKind.PROCEDURE }
        }
        if (kind == ChecklistKind.ROUTINE) {
            RepeatFields(schedule, schedule.applyTo(old?.schedule ?: Schedule(), false, today), null, state)
            TimeField(schedule)
        }
        FieldLabel(R.string.colour)
        FlowRow(maxItemsInEachRow = 4) {
            for (choice in ListColour.entries) {
                val label = stringResource(choice.label)
                Box(
                    Modifier.size(48.dp).selectable(choice == ListColour.of(colour), role = Role.RadioButton) { colour = choice.id }.semantics { contentDescription = label }
                        .then(if (choice == ListColour.of(colour)) Modifier.padding(4.dp).border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
                    Alignment.Center,
                ) { ColourDot(choice.color, 26) }
            }
        }
    }
}

@Composable
fun SettingsScreen(look: Look, model: AppViewModel, nav: Navigator) = Scaffold(topBar = { BackBar(stringResource(R.string.settings), nav::back) }) { padding ->
    Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        fun save(name: String, value: String) = model.launch { model.store.saveSetting(name, value) }
        FieldLabel(R.string.dark_mode)
        val labels = mapOf(DarkMode.SYSTEM to R.string.theme_system, DarkMode.LIGHT to R.string.theme_light, DarkMode.DARK to R.string.theme_dark)
        for ((mode, label) in labels) RadioRow(stringResource(label), look.darkMode == mode) { save(AppViewModel.DARK_MODE, mode.name) }
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            SwitchRow(R.string.wallpaper_colours, R.string.wallpaper_colours_note, look.wallpaperColours) { save(AppViewModel.WALLPAPER_COLOURS, it.toString()) }
        }
        val reminders = allowedNow(model)
        ValueRow(R.string.reminders, stringResource(if (!reminders.notifications) R.string.notifications_off else if (reminders.all) R.string.reminders_ok else R.string.reminders_may_be_late)) { nav.open(Navigator.REMINDERS) }
        FieldLabel(R.string.your_data)
        val backups by model.backups.state.collectAsStateWithLifecycle()
        ValueRow(R.string.backups, stringResource(if (backups.failed) R.string.backup_failed else if (backups.folder == null) R.string.backups_off else R.string.backups_note)) { nav.open(Navigator.BACKUPS) }
        val days = model.today.collectAsStateWithLifecycle().value?.engine?.settings ?: return@Column
        FieldLabel(R.string.days_and_weeks)
        // Any time at all: someone on night shifts may start their day in the afternoon.
        var choosingStart by remember { mutableStateOf(false) }
        ValueRow(R.string.day_start, stringResource(R.string.day_start_note, clock(days.dayStart))) { choosingStart = true }
        if (choosingStart) ClockDialog(R.string.day_start, days.dayStart, { choosingStart = false }) { save(HistoryKeeper.DAY_START, it.toString()) }
        Choice(R.string.week_start, days.weekStart.label(TextStyle.FULL), DayOfWeek.entries.map { it to it.label(TextStyle.FULL) }) { save(HistoryKeeper.WEEK_START, it.name) }
    }
}

/** Changes to something that exists are saved on leaving, as one change to undo. Something new is only kept if it is added. */
@Composable
private fun EditScreen(
    @StringRes title: Int, isNew: Boolean, canAdd: Boolean, nav: Navigator, onSave: () -> Unit, onDelete: (() -> Unit)?, onAdded: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    val activity = LocalActivity.current
    // It can still be tapped while it fades out.
    var closed by remember { mutableStateOf(false) }
    fun close(action: () -> Unit) { if (!closed) { closed = true; action() } }
    fun leave() = close { if (!isNew) onSave(); nav.back() }

    BackHandler { leave() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (!isNew && !closed && activity?.isChangingConfigurations != true) onSave() }
    Scaffold(
        topBar = {
            BackBar(stringResource(title), ::leave) {
                if (onDelete != null) TextButton({ close(onDelete) }) { Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error) }
                if (isNew) TextButton({ close { onSave(); nav.back(); onAdded() } }, enabled = canAdd) { Text(stringResource(R.string.add)) }
            }
        },
    ) { padding ->
        Column(Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 24.dp), content = content)
    }
}

/** A new item or list starts with the keyboard open, ready to type. */
@Composable
private fun NameField(@StringRes label: Int, value: String, isNew: Boolean, onChange: (String) -> Unit) {
    val focus = remember { FocusRequester() }
    OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(stringResource(label)) },
        keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences),
    )
    LaunchedEffect(Unit) { if (isNew && value.isEmpty()) focus.requestFocus() }
}

@Composable
internal fun FieldLabel(@StringRes label: Int) =
    Text(stringResource(label), Modifier.padding(top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)

@Composable
internal fun RadioRow(label: String, selected: Boolean, note: String? = null, onSelect: () -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = onSelect), verticalAlignment = Alignment.CenterVertically,
) {
    RadioButton(selected, null, Modifier.padding(horizontal = 12.dp))
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SwitchRow(@StringRes title: Int, @StringRes note: Int, on: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(on, role = Role.Switch, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Switch(on, null)
}

/** A row that shows its value, and opens a list of choices. */
@Composable
internal fun <T> Choice(@StringRes label: Int, value: String, choices: List<Pair<T, String>>, inWords: String? = null, onChoose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(label, inWords ?: value) { open = true }
    if (open) AlertDialog(
        { open = false },
        title = { Text(stringResource(label)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { for ((id, name) in choices) RadioRow(name, name == value) { onChoose(id); open = false } } },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
internal fun ValueRow(@StringRes label: Int, value: String, onClick: () -> Unit) = Column(
    Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(role = Role.Button, onClick = onClick).padding(vertical = 8.dp), Arrangement.Center,
) {
    Text(stringResource(label), style = MaterialTheme.typography.bodyLarge)
    Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/**
 * @param result the schedule as it would be saved now, to read back.
 * @param inRoutine null when editing the routine itself, which can't follow another one or happen just once.
 * @param onOnce a one-off that is missed should stay, as it won't come round again.
 */
@Composable
private fun RepeatFields(form: ScheduleForm, result: Schedule, inRoutine: Boolean?, state: TodayState, onOnce: () -> Unit = {}) {
    val pattern = form.pattern
    val choices = buildList {
        if (inRoutine == true) add(Repeat.WITH_ROUTINE to stringResource(R.string.repeat_routine))
        add(Repeat.DAILY to stringResource(R.string.repeat_daily))
        add(Repeat.WEEKDAYS to stringResource(R.string.repeat_weekdays))
        add(Repeat.ON_DAYS to stringResource(R.string.repeat_weekly))
        add(Repeat.EVERY_DAYS to stringResource(R.string.repeat_every_days_choice))
        // A routine is run on one day, so "any day" means nothing in it.
        if (inRoutine == false) {
            add(Repeat.ANY_DAY to stringResource(R.string.repeat_any_day))
            add(Repeat.ANY_DAY_MONTH to stringResource(R.string.repeat_any_day_month))
        }
        add(Repeat.MONTHLY to stringResource(R.string.repeat_monthly_choice))
        add(Repeat.MONTH_DATES to stringResource(R.string.repeat_dates_choice))
        add(Repeat.YEARLY to stringResource(R.string.repeat_yearly_choice))
        if (inRoutine != null) add(Repeat.ONCE to stringResource(R.string.repeat_once_choice))
        // A rule made elsewhere that these choices can't show. It stays as it is unless another is chosen.
        if (none { it.first == pattern.repeat }) add(pattern.repeat to stringResource(R.string.repeat_other))
    }
    val words = result.inWords(inRoutine == true)
    val next = remember(result, state.today) {
        if (pattern.repeat in setOf(Repeat.WITH_ROUTINE, Repeat.ANY_DAY, Repeat.ANY_DAY_MONTH, Repeat.ONCE)) null
        else state.engine.firstDue(result, state.today)
    }
    Choice(
        R.string.repeats, choices.first { it.first == pattern.repeat }.second, choices,
        inWords = if (next == null) words else stringResource(R.string.rule_and_next_due, words, shortDate(next)),
    ) {
        if (it == Repeat.ONCE && pattern.repeat != Repeat.ONCE) onOnce()
        form.choose(it, state.today)
    }

    when (pattern.repeat) {
        Repeat.EVERY_DAYS -> EveryRow(R.plurals.every_days, form, least = 2)
        Repeat.ON_DAYS -> EveryRow(R.plurals.every_weeks, form)
        Repeat.MONTHLY, Repeat.MONTH_DATES -> EveryRow(R.plurals.every_months, form)
        else -> {}
    }
    if (pattern.repeat == Repeat.MONTHLY) {
        PickRow(listOf(1, 2, 3, 4, LAST).zip(stringArrayResource(R.array.ordinals_short)), pattern.weeks) { form.pattern = pattern.copy(weeks = pattern.weeks.toggle(it)) }
    }
    if (pattern.repeat == Repeat.MONTHLY || pattern.repeat == Repeat.ON_DAYS) {
        PickRow(DayOfWeek.entries.map { it to it.label(TextStyle.SHORT) }, pattern.days) { form.pattern = pattern.copy(days = pattern.days.toggle(it)) }
    }
    if (pattern.repeat == Repeat.MONTH_DATES) {
        val dates = (1..28).chunked(7).map { week -> week.map { it to it.toString() } } + listOf(listOf(LAST to stringResource(R.string.last_day_choice)))
        for (row in dates) PickRow(row, pattern.dates) { form.pattern = pattern.copy(dates = pattern.dates.toggle(it)) }
    }
    val start = result.start ?: state.today
    when {
        pattern.repeat == Repeat.ONCE -> DateField(R.string.date, start, state.today) { form.start = it }
        pattern.repeat == Repeat.YEARLY -> DateField(R.string.date, start, state.today) { form.start = it; form.pattern = pattern.copy(yearly = MonthDay.from(it)) }
        pattern.every > 1 -> DateField(R.string.counted_from, start, state.today) { form.start = it }
    }
}

/** At least one stays chosen. */
private fun <T> Set<T>.toggle(choice: T) = (if (choice in this) this - choice else this + choice).ifEmpty { this }

/** "Every 2 weeks", with buttons for fewer and more. */
@Composable
private fun EveryRow(@PluralsRes unit: Int, form: ScheduleForm, least: Int = 1) {
    val every = form.pattern.every
    PlusMinusRow(pluralStringResource(unit, every, every), R.string.less_often_apart, R.string.more_often_apart, every, least..99) { form.pattern = form.pattern.copy(every = it) }
}

/** A number in words, with buttons for one fewer and one more. The labels are for screen readers. */
@Composable
internal fun PlusMinusRow(inWords: String, @StringRes fewerLabel: Int, @StringRes moreLabel: Int, value: Int, range: IntRange, onChange: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(inWords, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
    val (fewer, more) = stringResource(fewerLabel) to stringResource(moreLabel)
    TextButton({ onChange(value - 1) }, Modifier.semantics { contentDescription = fewer }, enabled = value > range.first) { Text("\u2212", style = MaterialTheme.typography.titleLarge) }
    TextButton({ onChange(value + 1) }, Modifier.semantics { contentDescription = more }, enabled = value < range.last) { Text("+", style = MaterialTheme.typography.titleLarge) }
}

/** Only today or later can be chosen: an earlier first day would fill the days since with "not done". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateField(@StringRes label: Int, date: LocalDate, today: LocalDate, onChoose: (LocalDate) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(label, shortDate(date)) { open = true }
    if (!open) return
    // The picker works in UTC days.
    val picker = rememberDatePickerState(
        date.toEpochDay() * DAY_MILLIS,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.toEpochDay() * DAY_MILLIS
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    DatePickerDialog(
        { open = false },
        confirmButton = {
            TextButton({ picker.selectedDateMillis?.let { onChoose(LocalDate.ofEpochDay(it / DAY_MILLIS)) }; open = false }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(picker) }
}

/** The date picker and the week's dates count in UTC days. */
const val DAY_MILLIS = 86_400_000L

/** Equal boxes in a row, to pick one or several from. */
@Composable
private fun <T> PickRow(choices: List<Pair<T, String>>, chosen: Set<T>, onPick: (T) -> Unit) = Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), Arrangement.spacedBy(4.dp)) {
    val colours = MaterialTheme.colorScheme
    for ((choice, label) in choices) {
        val on = choice in chosen
        Box(
            Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp)).background(if (on) colours.primary else colours.surfaceContainer)
                .toggleable(on, role = Role.Checkbox) { onPick(choice) },
            Alignment.Center,
        ) { Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) colours.onPrimary else colours.onSurface) }
    }
}

@Composable
private fun TimeField(form: ScheduleForm) {
    var open by remember { mutableStateOf(false) }
    ValueRow(R.string.time, form.time?.let { clock(it) } ?: stringResource(R.string.no_time)) { open = true }
    if (open) ClockDialog(R.string.time, form.time ?: LocalTime.of(9, 0), { open = false }, onClear = { form.time = null }.takeIf { form.time != null }) { form.time = it }
}

/** A dial, or boxes to type in. It opens with whichever was used last on this phone. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ClockDialog(@StringRes title: Int, time: LocalTime, onClose: () -> Unit, onClear: (() -> Unit)? = null, onSave: (LocalTime) -> Unit) {
    val picker = rememberTimePickerState(time.hour, time.minute)
    val context = LocalContext.current
    val saved = remember { context.getSharedPreferences("time_picker", Context.MODE_PRIVATE) }
    var typing by rememberSaveable { mutableStateOf(saved.getBoolean("typing", false)) }
    TimePickerDialog(
        onClose,
        title = { Text(stringResource(title), Modifier.padding(bottom = 16.dp), style = MaterialTheme.typography.titleMedium) },
        modeToggleButton = {
            TimePickerDialogDefaults.DisplayModeToggle(
                onDisplayModeChange = { typing = !typing; saved.edit { putBoolean("typing", typing) } },
                displayMode = if (typing) TimePickerDisplayMode.Input else TimePickerDisplayMode.Picker,
            )
        },
        confirmButton = { TextButton({ onSave(LocalTime.of(picker.hour, picker.minute)); onClose() }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onClose) { Text(stringResource(R.string.cancel)) } },
    ) {
        if (typing) TimeInput(picker) else TimePicker(picker)
        if (onClear != null) TextButton({ onClear(); onClose() }) { Text(stringResource(R.string.clear_time)) }
    }
}
