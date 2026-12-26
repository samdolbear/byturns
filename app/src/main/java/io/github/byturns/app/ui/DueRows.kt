package io.github.byturns.app.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.byturns.app.R
import io.github.byturns.app.data.Checklist
import java.time.LocalDate

/**
 * Which done items are folded into "2 done". Only those already done when the screen was opened: one ticked now
 * stays where it is until the user leaves, so nothing moves under the thumb.
 */
@Stable
class Folding(done: Set<String>) {
    private var folded by mutableStateOf(done)
    private var opened by mutableStateOf(emptySet<String>())

    fun isFolded(row: ItemRow) = row.isDone && row.occurrence!!.id in folded
    fun isOpen(group: String) = group in opened
    fun toggle(group: String) { opened = if (group in opened) opened - group else opened + group }

    /** One that was unticked again, and then ticked, is new to this visit. */
    fun keepOnly(done: Set<String>) { if (!done.containsAll(folded)) folded = folded intersect done }
}

/** Folds again each time the user comes back, whether from another screen or another app. */
@Composable
fun rememberFolding(groups: List<ListGroup>): Folding {
    val done = groups.flatMap { it.rows }.filter { it.isDone }.map { it.occurrence!!.id }.toSet()
    var visit by remember { mutableStateOf(0) }
    LifecycleStartEffect(Unit) { onStopOrDispose { visit++ } }
    val folding = remember(visit) { Folding(done) }
    LaunchedEffect(folding, done) { folding.keepOnly(done) }
    return folding
}

@Composable
fun SectionHeading(text: String) = Text(
    text, Modifier.fillMaxWidth().padding(start = sideMargin + 6.dp, end = sideMargin + 6.dp, top = 20.dp, bottom = 2.dp).semantics { heading() },
    style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary,
)

fun LazyListScope.sectionHeading(key: String, @StringRes text: Int) = item(key, "section") { SectionHeading(stringResource(text)) }

fun LazyListScope.overdueRows(rows: List<ItemRow>, lists: Map<String, Checklist>, day: LocalDate, model: AppViewModel, nav: Navigator) = items(rows, { it.occurrence!!.id }, { "item" }) { row ->
    DueLine(row, lists.getValue(row.item.checklistId), day, model, nav, Modifier.animateItem())
}

/**
 * Each checklist's name, what is due from it, then one line for what is done. A collapsed one is only its name and count.
 *
 * @param section keeps the keys apart, as a checklist can be in several.
 * @param collapsed whether the checklist with this ID is, in this section.
 */
fun LazyListScope.dueRows(
    section: String, groups: List<ListGroup>, day: LocalDate, folding: Folding, collapsed: (String) -> Boolean, onCollapse: (String) -> Unit,
    model: AppViewModel, nav: Navigator,
) {
    for (group in groups) {
        val key = "$section/${group.checklist.id}"
        val coming = group.rows.all { it.occurrence == null }
        val isCollapsed = collapsed(group.checklist.id)
        item(key, "header") {
            val progress = when {
                !coming -> stringResource(R.string.progress, group.done, group.rows.size)
                isCollapsed -> pluralStringResource(R.plurals.item_count, group.rows.size, group.rows.size)
                else -> null
            }
            val time = group.checklist.schedule.time?.takeIf { group.checklist.isRoutine }?.let { clock(it) }
            GroupHeader(
                group.checklist.name, if (time != null && progress != null) stringResource(R.string.time_and_progress, time, progress) else time ?: progress.orEmpty(),
                Modifier.clickable { nav.open("list/${group.checklist.id}") }, ListColour.of(group.checklist.colour).color,
                isCollapsed, { onCollapse(group.checklist.id) },
            )
        }
        if (isCollapsed) continue
        val (folded, shown) = group.rows.partition(folding::isFolded)
        items(shown, { "$section/${it.item.id}" }, { "item" }) { DueLine(it, group.checklist, day, model, nav) }
        if (folded.isEmpty()) continue
        item("$key/done", "done") {
            Text(
                stringResource(if (folding.isOpen(key)) R.string.done_shown else R.string.done_folded, folded.size),
                Modifier.fillMaxWidth().clickable(role = Role.Button) { folding.toggle(key) }.heightIn(min = 48.dp).wrapContentHeight().padding(start = 54.dp, end = 18.dp),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (folding.isOpen(key)) items(folded, { "$section/${it.item.id}" }, { "item" }) { DueLine(it, group.checklist, day, model, nav) }
    }
}

@Composable
private fun DueLine(row: ItemRow, list: Checklist, day: LocalDate, model: AppViewModel, nav: Navigator, modifier: Modifier = Modifier) {
    val details = model.showDetails.collectAsStateWithLifecycle().value == true
    ItemLine(row, aboutDue(row, list, day, details), { model.tick(row) }, { nav.openItem(row) }, modifier, onSetAside = { model.setAside(row, it) }, onEdit = { nav.open("editItem/${row.item.id}") }.takeIf { row.opensSteps })
}
