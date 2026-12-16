package com.dinam.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.dowOf
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*
import com.dinam.app.ui.icons.ChevronLeft
import com.dinam.app.ui.icons.DragHandle
import com.dinam.app.ui.icons.ChevronRight
import com.dinam.app.ui.nav.Route
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private enum class Show { Open, Today, Timed, Anytime, Done }

/** Is [t] on [d]? Repeats from today on; overdue tasks also show on today; dated tasks on their date. */
fun taskOnDay(t: Task, d: LocalDate, today: LocalDate): Boolean = when {
    t.repeat == Repeat.Daily -> !d.isBefore(today)
    t.repeat == Repeat.Weekdays -> !d.isBefore(today) && dowOf(d) in 1..5
    !t.done && t.date != null && t.date < today.toString() && d == today -> true
    else -> t.date == d.toString()
}

/** Plan (RELEASE_1.1.0 §6): week strip, Show row, groups, search, select with bulk Done/Delete and Undo. */
@Composable
fun PlanScreen(vm: Vm) {
    val today = vm.appDate()
    var wk by rememberSaveable { mutableIntStateOf(0) }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var show by rememberSaveable { mutableStateOf(Show.Open) }
    var search by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    var selecting by rememberSaveable { mutableStateOf(false) }
    var sel by remember { mutableStateOf(setOf<String>()) }
    var doneOpen by rememberSaveable { mutableStateOf(false) }
    // the Done list and search include tasks finished long ago, which aren't loaded otherwise (R6)
    LaunchedEffect(doneOpen, q, show) { vm.needAllTasks(doneOpen || q.isNotBlank() || show == Show.Done) }
    // leaving Plan goes back to the window (P4)
    DisposableEffect(Unit) { onDispose { vm.needAllTasks(false) } }
    val all = vm.tasks.value.filter { t -> q.isBlank() || t.title.contains(q.trim(), true) || vm.itemsOf(t.id).any { it.text.contains(q.trim(), true) } }
    val dayD = day?.let { LocalDate.parse(it) }
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(wk.toLong())
    val week = (0..6).map { monday.plusDays(it.toLong()) }
    val rows = TaskRows(selecting, sel) { id -> sel = if (id in sel) sel - id else sel + id }
    Box(Modifier.fillMaxSize()) {
        // room under the last row for the + button or the select bar, which grow with the text size (TC-RUN-047)
        val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale.coerceIn(1f, 2f)
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 110.dp * fs + (if (selecting) 48.dp else 0.dp))) {
            item {
                PlanHeader(search, { search = it; if (!it) q = "" }, q, { q = it }, selecting) { selecting = !selecting; sel = emptySet() }
            }
            item {
                WeekStrip(vm, week, today, wk, { wk = it }, day, all) { d -> day = if (day == d) null else d }
            }
            if (dayD != null) dayItems(vm, dayD, today, all, rows) { day = null }
            else listItems(vm, today, all, show, { show = it }, doneOpen, { doneOpen = it }, rows)
        }
        if (selecting) SelectionBar(vm, sel, Modifier.align(Alignment.BottomCenter)) { selecting = false; sel = emptySet() }
        else DfFab(stringResource(R.string.plan_add_task), Modifier.align(Alignment.BottomEnd)) {
            vm.nav.open(Route.TaskEdit(null, dayD?.takeIf { !it.isBefore(today) }?.toString()))
        }
    }
}

/** How Plan's task rows behave: selecting (with what's selected) or not. */
private class TaskRows(val selecting: Boolean, val sel: Set<String>, val toggle: (String) -> Unit)

/** Tasks as one card whose rows are lazy items (P4: a long Done list composes only what's on screen). */
private fun LazyListScope.taskItems(vm: Vm, tasks: List<Task>, rows: TaskRows, keyPrefix: String) =
    cardItems(tasks, key = { "$keyPrefix:${it.id}" }) { i, t ->
        TaskRow(vm, t, true, i < tasks.lastIndex, rows.selecting, t.id in rows.sel) { rows.toggle(t.id) }
    }

/** The title, search and Select. */
@Composable
private fun PlanHeader(search: Boolean, setSearch: (Boolean) -> Unit, q: String, setQ: (String) -> Unit, selecting: Boolean, toggleSelect: () -> Unit) {
    Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.tab_plan), style = Df.type.headline, color = Df.colors.ink,
            modifier = Modifier.weight(1f).semantics { heading() })
        DfIconButton(Icons.Filled.Search, stringResource(R.string.plan_search), { setSearch(!search) })
        DfTextButton(stringResource(if (selecting) R.string.cancel else R.string.plan_select), toggleSelect)
    }
    if (search) SearchField(q, setQ, stringResource(R.string.plan_search_hint))
}

/** The week: back two weeks, ahead four; a day cell picks that day. */
@Composable
private fun WeekStrip(vm: Vm, week: List<LocalDate>, today: LocalDate, wk: Int, setWk: (Int) -> Unit, day: String?, all: List<Task>,
                      pick: (String) -> Unit) {
    Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
        DfIconButton(androidx.compose.material.icons.Icons.Filled.ChevronLeft, stringResource(R.string.plan_prev_week),
            { if (wk > -2) setWk(wk - 1) }, tint = if (wk > -2) Df.colors.ink else Df.colors.line)
        val dm = DateTimeFormatter.ofPattern("d MMM", locale())
        Text("${week.first().format(dm)} – ${week.last().format(dm)}", style = Df.type.label, color = Df.colors.ink,
            modifier = Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (wk != 0) DfTextButton(stringResource(R.string.plan_this_week), { setWk(0) })
        DfIconButton(androidx.compose.material.icons.Icons.Filled.ChevronRight, stringResource(R.string.plan_next_week),
            { if (wk < 4) setWk(wk + 1) }, tint = if (wk < 4) Df.colors.ink else Df.colors.line)
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        week.forEach { d -> DayCell(vm, d, today, d.toString() == day, all) { pick(d.toString()) } }
    }
}

/** One day's tasks (a day picked in the week). */
private fun LazyListScope.dayItems(vm: Vm, dayD: LocalDate, today: LocalDate, all: List<Task>, rows: TaskRows, showAll: () -> Unit) {
    val list = all.filter { taskOnDay(it, dayD, today) }.map { t -> if (t.repeat != Repeat.None && dayD.isAfter(today)) t.copy(done = false) else t }
        .sortedWith(compareBy({ it.done }, { tmin(it.time) ?: NO_TIME }))
    item {
        Row(Modifier.padding(top = Space.m), verticalAlignment = Alignment.CenterVertically) {
            DfPill(stringResource(R.string.plan_day_open, dayName(dayD, today), list.count { !it.done }), selected = true)
            if (vm.prefs.value.dayTypesOn) vm.kind(vm.kindOn(dayD))?.let { k -> Spacer(Modifier.width(Space.s))
                KindChip(k, if (!dayD.isBefore(today)) ({ vm.uiSheet = com.dinam.app.ui.nav.UiSheet.Kind(dayD.toString()) }) else null) }
            Spacer(Modifier.weight(1f)); DfTextButton(stringResource(R.string.plan_show_all), showAll)
        }
    }
    if (list.isEmpty()) item {
        DfCard(Modifier.padding(top = Space.m)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Emoji("🗓️", 30)
                Text(stringResource(R.string.plan_nothing_on, dayName(dayD, today)), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(stringResource(if (dayD.isBefore(today)) R.string.plan_none_due else R.string.plan_free_day),
                    style = Df.type.caption, color = Df.colors.mut)
            }
        }
    } else { item { Spacer(Modifier.height(Space.m)) }; taskItems(vm, list, rows, "day") }
}

/** Every task: a filter (Open, Today, Timed, Any time, Done), grouped by when; finished ones fold away under Open. */
private fun LazyListScope.listItems(vm: Vm, today: LocalDate, all: List<Task>, show: Show, setShow: (Show) -> Unit,
                                    doneOpen: Boolean, setDoneOpen: (Boolean) -> Unit, rows: TaskRows) {
    val todayS = today.toString()
    item {
        Row(Modifier.padding(top = Space.m).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(Show.Open to R.string.plan_open, Show.Today to R.string.task_today, Show.Timed to R.string.plan_timed,
                Show.Anytime to R.string.plan_anytime, Show.Done to R.string.plan_done).forEach { (s, l) ->
                DfPill(stringResource(l), selected = show == s, check = false, onClick = { setShow(s) })
            }
        }
    }
    val open = all.filter { !it.done }
    val list = when (show) {
        Show.Open -> open; Show.Today -> open.filter { TaskRepo.onToday(it, todayS, dowOf(today)) }
        Show.Timed -> open.filter { it.time != null }; Show.Anytime -> open.filter { it.time == null }
        Show.Done -> all.filter { it.done }.sortedByDescending { it.doneAt }
    }
    if (list.isEmpty()) item {
        DfCard(Modifier.padding(top = Space.m)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Emoji("📝", 30); Text(stringResource(R.string.plan_nothing_here), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(stringResource(R.string.plan_try_other), style = Df.type.caption, color = Df.colors.mut)
            }
        }
    } else if (show == Show.Done) { item { Spacer(Modifier.height(Space.m)) }; taskItems(vm, list, rows, "done") }
    else {
        fun byTime(l: List<Task>) = l.sortedWith(compareBy({ it.date ?: "9999-12-31" }, { tmin(it.time) ?: NO_TIME }, { it.sortOrder }))
        val groups = listOf(
            Triple(R.string.plan_overdue, true, byTime(list.filter { it.date != null && it.date < todayS })),
            Triple(R.string.task_today, false, byTime(list.filter { it.date == todayS || (it.date == null && it.repeat != Repeat.None) })),
            Triple(R.string.plan_upcoming, false, byTime(list.filter { it.date != null && it.date > todayS })),
            Triple(R.string.plan_someday, false, list.filter { it.date == null && it.repeat == Repeat.None }.sortedBy { it.sortOrder }))
        groups.filter { it.third.isNotEmpty() }.forEach { (title, alert, g) ->
            item { Row(Modifier.padding(top = Space.l, bottom = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(title), style = Df.type.titleSmall, color = if (alert) Df.colors.alert else Df.colors.ink,
                    modifier = Modifier.weight(1f).semantics { heading() })
                Text("${g.size}", style = Df.type.caption, color = Df.colors.mut) } }
            taskItems(vm, g, rows, "g$title")
        }
    }
    val done = all.filter { it.done }
    if (show == Show.Open && done.isNotEmpty()) {
        item {
            Row(Modifier.fillMaxWidth().padding(top = Space.l).heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.field))
                .selectable(doneOpen, role = Role.Button) { setDoneOpen(!doneOpen) }, verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.plan_done_n, done.size), style = Df.type.label, color = Df.colors.mut, modifier = Modifier.weight(1f))
                Icon(if (doneOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown, null, tint = Df.colors.mut)
            }
        }
        if (doneOpen) cardItems(done, key = { "folded:${it.id}" }) { i, t -> TaskRow(vm, t, true, i < done.lastIndex) }
    }
}

/** Selecting: how many, and Done or Delete for all of them (with Undo). */
@Composable
private fun SelectionBar(vm: Vm, sel: Set<String>, modifier: Modifier, finish: () -> Unit) {
    val doneMsg = stringResource(R.string.plan_bulk_done); val delMsg = stringResource(R.string.plan_bulk_deleted)
    val label = stringResource(R.string.plan_n_selected, sel.size)
    val buttons: @Composable () -> Unit = {
        DfButton(stringResource(R.string.plan_done), { val ids = sel; finish(); vm.undoable(doneMsg) { TaskRepo.complete(ids) } },
            enabled = sel.isNotEmpty())
        DfButton(stringResource(R.string.delete), { val ids = sel; finish(); vm.undoable(delMsg) { TaskRepo.delete(ids) } },
            kind = DfButtonKind.Danger, enabled = sel.isNotEmpty())
    }
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.fillMaxWidth().padding(Space.l).clip(RoundedCornerShape(Radius.card))
        .background(Df.colors.surf).border(1.dp, Df.colors.line, RoundedCornerShape(Radius.card)).padding(Space.m)) {
        // on a narrow phone or with large text the label gets its own line, so it doesn't break a word per line (TC-RUN-047)
        val narrow = maxWidth / androidx.compose.ui.platform.LocalDensity.current.fontScale < 300.dp
        if (narrow) Column(verticalArrangement = Arrangement.spacedBy(Space.s)) {
            Text(label, style = Df.type.bodyStrong, color = Df.colors.ink)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Space.s, Alignment.End)) { buttons() }
        } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            Text(label, style = Df.type.bodyStrong, color = Df.colors.ink, modifier = Modifier.weight(1f))
            buttons()
        }
    }
}


@Composable
private fun dayName(d: LocalDate, today: LocalDate) = when (d) {
    today -> stringResource(R.string.task_today); today.plusDays(1) -> stringResource(R.string.plan_tomorrow); else -> fmtShortDate(d) }

/** One day in the week strip: weekday, date, a dot for open tasks (red when overdue), and a kind mark if changed by hand. */
@Composable
private fun RowScope.DayCell(vm: Vm, d: LocalDate, today: LocalDate, selected: Boolean, all: List<Task>, onClick: () -> Unit) {
    val c = Df.colors
    val open = all.filter { taskOnDay(it, d, today) && !(it.done && !(it.repeat != Repeat.None && d.isAfter(today))) }
    val late = d == today && open.any { it.date != null && it.date < today.toString() }
    val mark = if (vm.prefs.value.dayTypesOn && com.dinam.app.rules.changedByHand(d, vm.kindSetup())) vm.kind(vm.kindOn(d))?.icon else null
    val desc = stringResource(R.string.plan_day_desc, fmtLongDate(d), open.size) + (mark?.let { ", ${vm.kind(vm.kindOn(d))?.name}" } ?: "")
    // the whole column is the tap target; the highlight is a snug pill round the weekday and date only, with the
    // open-tasks dot and the kind mark below it
    Column(Modifier.weight(1f).selectable(selected, role = Role.Tab, onClick = onClick).semantics { contentDescription = desc }
        .alpha(if (d.isBefore(today) && !selected) .6f else 1f).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Column(Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (selected) c.acc else androidx.compose.ui.graphics.Color.Transparent)
            .then(if (d == today && !selected) Modifier.border(2.dp, c.acc, RoundedCornerShape(14.dp)) else Modifier)
            .padding(horizontal = 4.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            // seven cells share the width: at large font sizes on a narrow phone the labels grow at most 1.3×, and
            // never wrap a letter at a time (TC-RUN-047)
            val fs = androidx.compose.ui.platform.LocalDensity.current.fontScale; val k = if (fs > 1.3f) 1.3f / fs else 1f
            Text(d.format(DateTimeFormatter.ofPattern("EEE", locale())), style = Df.type.caption.copy(fontSize = 12.sp * k),
                color = if (selected) c.accInk else c.mut, maxLines = 1, softWrap = false)
            Text("${d.dayOfMonth}", style = Df.type.bodyStrong.copy(fontSize = Df.type.bodyStrong.fontSize * k),
                color = if (selected) c.accInk else c.ink, maxLines = 1, softWrap = false)
        }
        Box(Modifier.padding(top = 4.dp).size(6.dp).clip(CircleShape).background(when { open.isEmpty() -> androidx.compose.ui.graphics.Color.Transparent
            late -> c.alert; else -> c.acc }))
        if (mark != null) Text(mark, fontSize = 11.sp)
    }
}

/**
 * The task editor's checklist, laid out like a routine's (Routines.kt StepsEditor): drag a handle to reorder (or
 * TalkBack's Move up / Move down), type, remove; no tick boxes here, items are ticked in the task's view (Dec 2026).
 * A new item gets the focus.
 */
@Composable
private fun ChecklistEditor(items: List<ItemDraft>, set: (List<ItemDraft>) -> Unit) {
    var newItem by remember { mutableStateOf<String?>(null) }   // the item just added: it gets the focus
    val density = androidx.compose.ui.platform.LocalDensity.current
    val widthDp = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }
    val narrow = widthDp.value / density.fontScale < 300
    if (narrow) Column(Modifier.padding(top = Space.l, bottom = Space.s)) {
        Text(stringResource(R.string.routine_checklist), style = Df.type.titleSmall, color = Df.colors.ink)
        Text(stringResource(R.string.routine_drag_hint), style = Df.type.caption, color = Df.colors.mut)
    } else Row(Modifier.padding(top = Space.l, bottom = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.routine_checklist), style = Df.type.titleSmall, color = Df.colors.ink, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.routine_drag_hint), style = Df.type.caption, color = Df.colors.mut)
    }
    DfCard(padding = PaddingValues(horizontal = Space.xs, vertical = 2.dp)) {
        sh.calvin.reorderable.ReorderableColumn(items, onSettle = { from, to -> set(items.toMutableList().apply { add(to, removeAt(from)) }) }) { i, d, dragging ->
            androidx.compose.runtime.key(d.id) {
                ReorderableItem {
                    val moveUp = stringResource(R.string.routine_move_up); val moveDown = stringResource(R.string.routine_move_down)
                    Row(Modifier.fillMaxWidth().background(if (dragging) Df.colors.surf2 else Df.colors.surf).semantics {
                        customActions = listOfNotNull(
                            if (i > 0) CustomAccessibilityAction(moveUp) { set(items.toMutableList().apply { add(i - 1, removeAt(i)) }); true } else null,
                            if (i < items.lastIndex) CustomAccessibilityAction(moveDown) { set(items.toMutableList().apply { add(i + 1, removeAt(i)) }); true } else null)
                    }, verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(Icons.Filled.DragHandle, stringResource(R.string.routine_drag_desc, d.text),
                            tint = Df.colors.mut, modifier = Modifier.draggableHandle().size(Size.touch).padding(12.dp))
                        Box(Modifier.weight(1f)) {
                            PlainField(d.text, { v -> set(items.map { if (it.id == d.id) it.copy(text = v.replace('\n', ' ')) else it }) },
                                stringResource(R.string.routine_item_n, i + 1), Modifier.focusWhenNew(d.id == newItem) { newItem = null }, wrap = narrow)
                        }
                        DfIconButton(Icons.Filled.Close, stringResource(R.string.routine_remove_item, d.text),
                            { set(items.filter { it.id != d.id }) }, tint = Df.colors.mut)
                    }
                }
            }
        }
    }
    DfTextButton("+ " + stringResource(R.string.routine_add_item), { val n = ItemDraft(uid(), "", false); newItem = n.id; set(items + n) })
}

/** An editable checklist item. */
private data class ItemDraft(val id: String, val text: String, val done: Boolean)
private val ItemDraftsSaver = rowsSaver<ItemDraft>({ listOf(it.id, it.text, it.done.toString()) }, { ItemDraft(it[0], it[1], it[2].toBoolean()) })

/** New or Edit task (RELEASE_1.1.0 §6). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskEditor(vm: Vm, id: String?, presetDate: String?) {
    // a task outside the loaded window (finished long ago, opened from Done) is read from the database, so the editor
    // still says "Edit task" and offers Delete (TC-PLN-059)
    var stored by remember(id) { mutableStateOf<Task?>(null) }
    LaunchedEffect(id) { if (id != null && vm.tasks.value.none { it.id == id }) stored = com.dinam.app.data.Repo.dao.task(id) }
    val opened = remember(id) { vm.tasks.value.find { it.id == id } }   // found when the editor opened (it may leave the loaded list)
    val existing = vm.tasks.value.find { it.id == id } ?: opened ?: stored
    val today = vm.appDate()
    // saveable: the draft survives Android stopping the app in the background (A5)
    var t by rememberSaveable(id, stateSaver = TaskDraftSaver) { mutableStateOf(existing ?: Task(uid(), "", TaskKind.Note, presetDate, null,
        null, Repeat.None, false, false, null, nowMs(),
        (vm.tasks.value.maxOfOrNull { it.sortOrder } ?: 0) + 1)) }
    var items by rememberSaveable(id, stateSaver = ItemDraftsSaver) { mutableStateOf(vm.itemsOf(t.id).map { ItemDraft(it.id, it.text, it.done) }) }
    // read from the database after the draft began as a new task: edit that task instead
    LaunchedEffect(stored) { val st = stored ?: return@LaunchedEffect
        if (t.id != st.id) { t = st; items = com.dinam.app.data.Repo.dao.itemsOf(st.id).map { ItemDraft(it.id, it.text, it.done) } } }
    var pickDate by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val needTitle = stringResource(R.string.task_title_needed); val saved = stringResource(R.string.task_saved)
    val deleted = stringResource(R.string.undo_deleted, t.title)
    fun save() {
        if (t.title.isBlank()) { vm.say(needTitle); return }
        val its = if (t.kind == TaskKind.Checklist) items.filter { it.text.isNotBlank() }.mapIndexed { i, d -> TaskItem(d.id, t.id,
            d.text.trim(), d.done, i) } else emptyList()
        vm.act { TaskRepo.save(t.copy(title = t.title.trim(), notify = t.notify && t.time != null), its) }; vm.say(saved); vm.nav.back()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(Space.xs), verticalAlignment = Alignment.CenterVertically) {
            DfIconButton(Icons.Filled.Close, stringResource(R.string.close), { vm.nav.back() })
            Text(stringResource(if (existing == null) R.string.task_new else R.string.task_edit), style = Df.type.headline.copy(fontSize = 22.sp),
                color = Df.colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
            DfButton(stringResource(R.string.save), ::save, Modifier.padding(end = Space.m))
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xxl)) {
            DfTextField(stringResource(R.string.task_title), t.title, { t = t.copy(title = it) }, placeholder = stringResource(R.string.task_title_hint))
            Spacer(Modifier.height(Space.m))
            DfSegmented(listOf(TaskKind.Note to stringResource(R.string.task_note), TaskKind.Checklist to stringResource(R.string.task_checklist)), t.kind, {
                t = t.copy(kind = it); if (it == TaskKind.Checklist && items.isEmpty()) items = listOf(ItemDraft(uid(), "", false)) })
            if (t.kind == TaskKind.Checklist) ChecklistEditor(items) { items = it }
            Label(stringResource(R.string.task_date))
            FlowRowCompat {
                val tm = today.plusDays(1).toString()
                DfPill(stringResource(R.string.task_today), selected = t.date == today.toString(), onClick = { t = t.copy(date = today.toString()) })
                DfPill(stringResource(R.string.plan_tomorrow), selected = t.date == tm, onClick = { t = t.copy(date = tm) })
                DfPill(stringResource(R.string.task_no_date), selected = t.date == null, onClick = { t = t.copy(date = null) })
                val other = t.date != null && t.date != today.toString() && t.date != tm
                DfPill(if (other) fmtShortDate(LocalDate.parse(t.date)) else stringResource(R.string.task_pick_date), selected = other,
                    icon = Icons.Filled.DateRange,
                    onClick = { pickDate = true })
            }
            Spacer(Modifier.height(Space.m))
            Row(verticalAlignment = Alignment.CenterVertically) {
                DfTimeField(stringResource(R.string.task_time), t.time, { t = t.copy(time = it) }, Modifier.weight(1f))
                if (t.time != null) DfIconButton(Icons.Filled.Close, stringResource(R.string.clear_time), { t = t.copy(time = null,
                    notify = false) }, tint = Df.colors.mut)
            }
            Label(stringResource(R.string.task_place))
            FlowRowCompat {
                DfPill(stringResource(R.string.task_place_none), selected = t.placeId == null, onClick = { t = t.copy(placeId = null) })
                vm.routines.value.sortedBy { it.usualTime ?: NO_TIME }.forEach { m ->
                    DfPill("${m.icon} ${m.name}", selected = t.placeId == m.id, onClick = { t = t.copy(placeId = m.id) })
                }
            }
            Label(stringResource(R.string.task_repeat))
            DfSegmented(listOf(Repeat.None to stringResource(R.string.task_never), Repeat.Daily to stringResource(R.string.task_daily),
                Repeat.Weekdays to stringResource(R.string.task_weekdays)), t.repeat, { t = t.copy(repeat = it) })
            DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                DfSwitchRow(stringResource(R.string.task_remind), t.notify && t.time != null, { if (t.time != null) t = t.copy(notify = it) },
                    subtitle = if (t.time == null) stringResource(R.string.task_set_time_first) else null, divider = false)
            }
            if (existing != null) {
                Spacer(Modifier.height(Space.l))
                DfButton(stringResource(R.string.task_delete), { confirmDelete = true }, Modifier.fillMaxWidth(), kind = DfButtonKind.Danger)
            }
        }
    }
    if (pickDate) {
        val start = (t.date?.let { LocalDate.parse(it) } ?: today).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(initialSelectedDateMillis = start)
        DatePickerDialog(onDismissRequest = { pickDate = false },
            confirmButton = { DfTextButton(stringResource(R.string.ds_ok), {
                // the picker's millis are midnight UTC of the chosen day
                state.selectedDateMillis?.let { ms ->
                    t = t.copy(date = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString())
                }
                pickDate = false }) },
            dismissButton = { DfTextButton(stringResource(R.string.cancel), { pickDate = false }, color = Df.colors.ink) },
            colors = DatePickerDefaults.colors(containerColor = Df.colors.surf)) {
            DatePicker(state, colors = DatePickerDefaults.colors(containerColor = Df.colors.surf, selectedDayContainerColor = Df.colors.acc,
                selectedDayContentColor = Df.colors.accInk, todayDateBorderColor = Df.colors.acc, todayContentColor = Df.colors.accText))
        }
    }
    if (confirmDelete) DfDialog(stringResource(R.string.task_delete_q), confirm = stringResource(R.string.delete) to {
        confirmDelete = false; vm.nav.back(); vm.undoable(deleted) { TaskRepo.delete(listOf(t.id)) } },
        onDismissRequest = { confirmDelete = false }, text = stringResource(R.string.task_delete_body),
        dismiss = stringResource(R.string.cancel) to { confirmDelete = false }, destructive = true)
}
