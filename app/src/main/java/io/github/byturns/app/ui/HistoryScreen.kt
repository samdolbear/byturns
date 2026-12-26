package io.github.byturns.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Occurrence
import io.github.byturns.app.data.Outcome
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** One item's past, a month at a time. Tapping a day it was due changes what became of it. */
@Composable
fun HistoryScreen(itemId: String, model: AppViewModel, nav: Navigator) {
    val items = model.items.collectAsStateWithLifecycle().value ?: return
    // Undoing can take the item away.
    if (items.none { it.id == itemId }) return LaunchedEffect(Unit) { nav.back() }
    val history = remember(itemId) { model.itemHistory(itemId) }.collectAsStateWithLifecycle(null).value ?: return
    var shown by rememberSaveable { mutableStateOf(YearMonth.from(history.day.today).toString()) }
    val month = YearMonth.parse(shown).coerceIn(history.firstMonth, history.lastMonth)
    var changing by rememberSaveable { mutableStateOf<String?>(null) }

    Scaffold(topBar = { BackBar(history.item.text, nav::back) { UndoButtons(model) } }) { padding ->
        Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = sideMargin)) {
            Text(
                if (history.checklist.isProcedure) stringResource(R.string.step_of, history.checklist.name) else history.item.schedule.inWords(history.checklist.isRoutine), Modifier.padding(horizontal = 6.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            MonthBar(month, history) { shown = it.toString() }
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                for (i in 0L..6L) Text(
                    history.day.engine.settings.weekStart.plus(i).getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()), Modifier.weight(1f),
                    textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            for (week in history.weeks(month)) Row(Modifier.fillMaxWidth()) {
                for (date in week) Box(Modifier.weight(1f).height(48.dp), Alignment.Center) {
                    if (date != null) DayCell(date, history.rows[date]?.outcome, date == history.day.today) { changing = date.toString() }
                }
            }
            Key()
        }
    }
    changing?.let(LocalDate::parse)?.let(history.rows::get)?.let { ChangeDay(it, history, model) { changing = null } }
}

@Composable
private fun MonthBar(month: YearMonth, history: HistoryState, onMonth: (YearMonth) -> Unit) = Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
    val (done, counted) = history.tally(month)
    IconButton({ onMonth(month.minusMonths(1)) }, enabled = month > history.firstMonth) { Icon(painterResource(R.drawable.ic_previous), stringResource(R.string.previous_month)) }
    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(month.format(DateTimeFormatter.ofPattern("LLLL yyyy", Locale.getDefault())), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text(
            if (counted == 0) stringResource(R.string.nothing_counted) else stringResource(R.string.done_of, done, counted),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    IconButton({ onMonth(month.plusMonths(1)) }, enabled = month < history.lastMonth) { Icon(painterResource(R.drawable.ic_next), stringResource(R.string.next_month)) }
}

/** A day it wasn't due is only its number. */
@Composable
private fun DayCell(date: LocalDate, outcome: Outcome?, isToday: Boolean, onOpen: () -> Unit) {
    val spoken = shortDate(date) + (outcome?.let { ", " + stringResource(it.label()) } ?: "")
    val modifier = if (outcome == null) Modifier else Modifier.clip(CircleShape).clickable(onClick = onOpen)
    Box(
        modifier.size(44.dp).clearAndSetSemantics {
            contentDescription = spoken
            if (outcome != null) { role = Role.Button; onClick { onOpen(); true } }
        },
        Alignment.Center,
    ) {
        if (outcome != null) Mark(outcome, Modifier.size(44.dp))
        Text(
            date.dayOfMonth.toString(), style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (isToday) FontWeight.Bold else null,
            color = when {
                outcome == Outcome.DONE -> MaterialTheme.colorScheme.onPrimary
                isToday -> MaterialTheme.colorScheme.primary
                outcome == null -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                else -> MaterialTheme.colorScheme.onSurface
            },
        )
    }
}

/** The same shapes as the row of dots in a checklist: filled is done, hollow is not done, a dash doesn't count. A dot is still open.
 * @param underNumber leaves room for the day's number above a dash or dot. */
@Composable
private fun Mark(outcome: Outcome, modifier: Modifier, underNumber: Boolean = true) {
    val primary = MaterialTheme.colorScheme.primary
    val outline = MaterialTheme.colorScheme.outline
    Canvas(modifier) {
        val unit = size.minDimension / 44
        val below = if (underNumber) Offset(center.x, center.y + 14 * unit) else center
        when (outcome) {
            Outcome.DONE -> drawCircle(primary, 17 * unit)
            Outcome.NOT_DONE -> drawCircle(outline, 16 * unit, style = Stroke(1.5.dp.toPx()))
            Outcome.OPEN -> drawCircle(primary, 2.5f * unit, below)
            Outcome.SKIPPED, Outcome.PAUSED -> drawLine(outline, below.copy(x = below.x - 6 * unit), below.copy(x = below.x + 6 * unit), 2.dp.toPx())
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Key() = FlowRow(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 16.dp), Arrangement.spacedBy(16.dp), Arrangement.spacedBy(4.dp)) {
    for (outcome in listOf(Outcome.DONE, Outcome.NOT_DONE, Outcome.SKIPPED, Outcome.OPEN)) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Mark(outcome, Modifier.size(24.dp), underNumber = false)
        Text(
            stringResource(if (outcome == Outcome.SKIPPED) R.string.skipped_or_paused else outcome.label()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChangeDay(row: Occurrence, history: HistoryState, model: AppViewModel, onClose: () -> Unit) = ModalBottomSheet(onClose) {
    Column(Modifier.padding(bottom = 16.dp)) {
        Text(shortDate(row.dueDate), Modifier.padding(horizontal = 24.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        val about = when {
            row.doneAt != null -> stringResource(R.string.done_on_at, shortDate(row.doneAt.toLocalDate()), clock(row.doneAt.toLocalTime()))
            row.editedLater -> stringResource(R.string.changed_later)
            row.outcome == Outcome.PAUSED -> stringResource(R.string.outcome_paused)
            else -> null
        }
        if (about != null) Text(about, Modifier.padding(horizontal = 24.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        for (choice in history.choices(row)) Row(
            Modifier.fillMaxWidth().selectable(row.outcome == choice, role = Role.RadioButton) {
                if (row.outcome != choice) model.changeDay(history, row, choice)
                onClose()
            }.heightIn(min = 56.dp).padding(horizontal = 24.dp),
            Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
        ) {
            RadioButton(row.outcome == choice, null)
            Column {
                Text(stringResource(choice.label()), style = MaterialTheme.typography.bodyLarge)
                if (choice == Outcome.SKIPPED) Text(stringResource(R.string.skipped_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A step belongs to the run on that day, so its ID here is the run's. */
private fun AppViewModel.changeDay(history: HistoryState, row: Occurrence, to: Outcome) = launch {
    if (!history.checklist.isProcedure) return@launch store.mark(row.id, to)
    store.runs.run(row.id)?.let { store.markSteps(it, mapOf(row.itemId to to)) }
}

@StringRes
fun Outcome.label() = when (this) {
    Outcome.DONE -> R.string.outcome_done
    Outcome.NOT_DONE -> R.string.outcome_not_done
    Outcome.SKIPPED -> R.string.outcome_skipped
    Outcome.PAUSED -> R.string.outcome_paused
    Outcome.OPEN -> R.string.outcome_open
}
