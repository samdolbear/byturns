package io.github.byturns.app.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Outcome

val sideMargin = 12.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabBar(@StringRes title: Int, model: AppViewModel, nav: Navigator, vararg more: Pair<Int, () -> Unit>) = TopAppBar(
    title = { Text(stringResource(title)) },
    actions = {
        UndoButtons(model)
        MoreMenu(*more, R.string.settings to { nav.open(Navigator.SETTINGS) })
    },
    colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, maxLines = 1) },
    navigationIcon = { IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back)) } },
    actions = actions,
    colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
)

@Composable
fun MoreMenu(vararg choices: Pair<Int, () -> Unit>) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton({ open = true }) { Icon(painterResource(R.drawable.ic_more_vert), stringResource(R.string.more)) }
        DropdownMenu(open, { open = false }) {
            for ((label, action) in choices) DropdownMenuItem({ Text(stringResource(label)) }, { open = false; action() })
        }
    }
}

@Composable
fun SheetRow(@StringRes label: Int, onClick: () -> Unit) = Text(
    stringResource(label), Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 24.dp, vertical = 16.dp),
    style = MaterialTheme.typography.bodyLarge,
)

/** An empty screen says what to do next, with one main button. */
@Composable
fun EmptyScreen(@StringRes message: Int, @StringRes button: Int, modifier: Modifier = Modifier, other: Pair<Int, () -> Unit>? = null, onClick: () -> Unit) = Column(
    modifier.fillMaxSize().padding(32.dp), Arrangement.spacedBy(16.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Text(stringResource(message), style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
    Button(onClick) { Text(stringResource(button)) }
    if (other != null) TextButton(other.second) { Text(stringResource(other.first)) }
}

@Composable
fun ColourDot(colour: Color, size: Int = 10) = Box(Modifier.size(size.dp).background(colour, CircleShape))

/** A list's or section's name, with its progress on the right. */
@Composable
fun GroupHeader(
    name: String, right: String, modifier: Modifier = Modifier, colour: Color? = null, collapsed: Boolean = false, onCollapse: (() -> Unit)? = null,
) = Row(
    // The arrow's button brings its own space around it.
    modifier.fillMaxWidth().heightIn(min = 40.dp).padding(start = sideMargin + 6.dp)
        .then(if (onCollapse == null) Modifier.padding(end = sideMargin + 6.dp, top = 12.dp, bottom = 4.dp) else Modifier),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (colour != null) {
        ColourDot(colour)
        Spacer(Modifier.width(10.dp))
    }
    Text(name, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
    Text(right, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (onCollapse != null) IconButton(onCollapse) {
        Icon(
            painterResource(if (collapsed) R.drawable.ic_expand else R.drawable.ic_collapse),
            stringResource(if (collapsed) R.string.expand_list else R.string.collapse_list, name), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * One item. The square ticks it; the rest of the row opens it.
 *
 * @param second the line under the item, left out when there is nothing to say.
 */
@Composable
fun ItemLine(
    row: ItemRow, about: About, onTick: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier,
    onSetAside: (Outcome) -> Unit = {}, setAside: List<Outcome> = row.setAsideChoices, onEdit: (() -> Unit)? = null, onHistory: (() -> Unit)? = null, handle: (@Composable () -> Unit)? = null,
) {
    var showMenu by remember(row.item.id) { mutableStateOf(false) }
    var showNote by remember(row.item.id) { mutableStateOf(false) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TickBox(row.isDone, enabled = row.canTick && handle == null, label = row.item.text, onTick)
            Column(
                Modifier.weight(1f).combinedClickable(
                    enabled = handle == null, onClick = onOpen,
                    onLongClickLabel = stringResource(R.string.more_choices), onLongClick = { showMenu = true }.takeIf { setAside.isNotEmpty() || onEdit != null },
                ).padding(vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        row.item.text, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.bodyLarge,
                        color = if (row.isDone || row.isNotDone || !row.canTick) quiet else MaterialTheme.colorScheme.onSurface,
                        textDecoration = if (row.isDone) TextDecoration.LineThrough else null,
                    )
                    if (row.item.isKey) KeyTag()
                }
                DropdownMenu(showMenu, { showMenu = false }) {
                    for (outcome in setAside) DropdownMenuItem({ Text(stringResource(if (outcome == Outcome.SKIPPED) R.string.skip_this_time else outcome.label())) }, { showMenu = false; onSetAside(outcome) })
                    if (onEdit != null) DropdownMenuItem({ Text(stringResource(R.string.edit_item)) }, { showMenu = false; onEdit() })
                }
                for (line in about.lines) {
                    val status = MaterialTheme.colorScheme.error.takeIf { row.overdue } ?: quiet
                    Text(
                        buildAnnotatedString {
                            if (line.status != null) withStyle(SpanStyle(status)) { append(line.status) }
                            if (line.status != null && line.text != null) append(" · ")
                            if (line.text != null) append(line.text)
                        },
                        style = MaterialTheme.typography.bodySmall, color = quiet,
                        maxLines = if (line.isNote) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (row.item.note.isNotEmpty() && !about.wholeNote && handle == null) IconButton({ showNote = !showNote }) {
                Icon(painterResource(R.drawable.ic_notes), stringResource(if (showNote) R.string.hide_note else R.string.show_note), tint = quiet)
            }
            // Last, so the dots of every row line up.
            if (onHistory != null && handle == null && row.lastTimes.isNotEmpty()) Box(
                Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp).clickable(onClickLabel = stringResource(R.string.see_history), role = Role.Button, onClick = onHistory),
                Alignment.CenterEnd,
            ) { LastTimes(row.lastTimes) }
            handle?.invoke()
        }
        if (showNote && !about.wholeNote) Text(row.item.note, Modifier.padding(start = 54.dp, end = 18.dp, bottom = 10.dp), style = MaterialTheme.typography.bodyMedium, color = quiet)
        HorizontalDivider(Modifier.padding(horizontal = sideMargin), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
    }
}

@Composable
internal fun KeyTag() = Text(
    stringResource(R.string.key_item),
    Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp),
    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSecondaryContainer,
)

/** Filled is done, hollow is not done, a dash is skipped or paused. */
@Composable
private fun LastTimes(outcomes: List<Outcome>) {
    val counted = outcomes.filter { it == Outcome.DONE || it == Outcome.NOT_DONE }
    val spoken = stringResource(R.string.last_times, counted.count { it == Outcome.DONE }, counted.size)
    val colour = MaterialTheme.colorScheme.onSurfaceVariant
    Canvas(Modifier.padding(horizontal = 8.dp).size((outcomes.size * 10).dp, 8.dp).semantics { contentDescription = spoken }) {
        val radius = 3.dp.toPx()
        outcomes.forEachIndexed { i, outcome ->
            val centre = Offset(5.dp.toPx() + i * 10.dp.toPx(), size.height / 2)
            when (outcome) {
                Outcome.DONE -> drawCircle(colour, radius, centre)
                Outcome.NOT_DONE -> drawCircle(colour, radius - 0.5.dp.toPx(), centre, style = Stroke(1.dp.toPx()))
                else -> drawLine(colour, centre.copy(x = centre.x - radius), centre.copy(x = centre.x + radius), 1.5.dp.toPx())
            }
        }
    }
}

/** A 22 dp square in a 48 dp tap area. It fills, then the tick draws itself, in 150 ms. */
@Composable
private fun TickBox(done: Boolean, enabled: Boolean, label: String, onTick: () -> Unit) {
    val view = LocalView.current
    val amount by animateFloatAsState(if (done) 1f else 0f, tween(150), label = "tick")
    val colours = MaterialTheme.colorScheme
    val edge = if (enabled) colours.outline else colours.outlineVariant
    Canvas(
        Modifier.size(48.dp).toggleable(done, enabled = enabled, role = Role.Checkbox) {
            if (it) view.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.KEYBOARD_TAP)
            onTick()
        }.semantics { contentDescription = label }.padding(13.dp),
    ) {
        val corner = CornerRadius(4.dp.toPx())
        val line = 2.dp.toPx()
        drawRoundRect(edge, Offset(line / 2, line / 2), Size(size.width - line, size.height - line), corner, Stroke(line), alpha = 1 - amount)
        drawRoundRect(colours.primary, cornerRadius = corner, alpha = amount)
        if (amount > 0f) {
            val tick = Path().apply {
                moveTo(size.width * 0.25f, size.height * 0.52f)
                lineTo(size.width * 0.43f, size.height * 0.70f)
                lineTo(size.width * 0.76f, size.height * 0.32f)
            }
            val drawn = Path()
            PathMeasure().apply { setPath(tick, false) }.run { getSegment(0f, length * amount, drawn, true) }
            drawPath(drawn, colours.onPrimary, style = Stroke(line, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** What pressing and holding offers: to skip it, to say it won't be done, or to take either back. */
val ItemRow.setAsideChoices get() = if (canSetAside) listOf(Outcome.SKIPPED, Outcome.NOT_DONE, Outcome.OPEN) - occurrence!!.outcome else emptyList()

fun AppViewModel.setAside(row: ItemRow, outcome: Outcome) {
    val occurrence = row.occurrence?.takeIf { row.canSetAside } ?: return
    launch { store.mark(occurrence.id, outcome) }
}

/** The name of an item that opens steps leads to them. Any other name opens the item to edit. */
fun Navigator.openItem(row: ItemRow) = open(
    when {
        row.procedure != null && row.occurrence != null -> "run/${row.procedure.id}/${row.occurrence.id}"
        row.item.opensRotationId != null -> "rotation/${row.item.opensRotationId}"
        row.procedure != null -> "list/${row.procedure.id}"
        else -> "editItem/${row.item.id}"
    },
)

val ItemRow.opensSteps get() = procedure != null || item.opensRotationId != null

/** Ticks or unticks a row. */
fun AppViewModel.tick(row: ItemRow) {
    val occurrence = row.occurrence ?: return row.earlyDue?.let { due -> launch { store.markEarly(row.item.id, due) } } ?: Unit
    launch { store.mark(occurrence.id, if (row.isDone) Outcome.OPEN else Outcome.DONE) }
}

/** Undo and redo, as in a word processor: always in the same place, grey when there is nothing to do. */
@Composable
fun UndoButtons(model: AppViewModel) {
    val state by model.store.undoState.collectAsStateWithLifecycle()
    IconButton({ model.launch { model.store.undo() } }, enabled = state.canUndo) { Icon(painterResource(R.drawable.ic_undo), stringResource(R.string.undo)) }
    IconButton({ model.launch { model.store.redo() } }, enabled = state.canRedo) { Icon(painterResource(R.drawable.ic_redo), stringResource(R.string.redo)) }
}
