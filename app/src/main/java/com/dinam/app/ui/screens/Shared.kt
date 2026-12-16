package com.dinam.app.ui.screens

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.drawWithContent
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size as GSize
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*
import com.dinam.app.ui.nav.Route
import com.dinam.app.ui.nav.UiSheet
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

// ───────────────────────────── formatting ─────────────────────────────

/** Minutes since midnight as the phone shows time (12 or 24 hour, ISS-31). */
@Composable
fun fmtMinute(min: Int?): String = if (min == null) "" else fmtClock(LocalContext.current, min)
/** "3 routines and places, 1 habit, …": what the phone or a backup file holds (Backup and data, the welcome restore). */
fun backupCounts(res: android.content.res.Resources, routines: Int, habits: Int, tasks: Int, meds: Int, days: Int): String =
    listOf(R.plurals.bk_n_routines to routines, R.plurals.bk_n_habits to habits, R.plurals.bk_n_tasks to tasks,
        R.plurals.bk_n_meds to meds, R.plurals.bk_n_days to days).joinToString(", ") { (id, n) -> res.getQuantityString(id, n, n) }

/** "Monday 30 November" in the phone's language. */
fun fmtLongDate(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.getDefault()))
/** "Mon 30 Nov". */
fun fmtShortDate(d: LocalDate): String = d.format(DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()))
/** The phone's language, observed so text updates when it changes. */
@Composable
fun locale(): Locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]

/** "7 h 34 m". */
fun fmtHm(min: Int?): String = if (min == null) "—" else "${min / 60} h ${pad(min % 60)} m"
fun Set<Int>.daysText(long: List<String>): String = listOf(1, 2, 3, 4, 5, 6, 0).filter { it in this }.joinToString(", ") { long[it].take(3) }

fun parseDays(days: String): Set<Int> = uncsv(days).mapNotNull { it.toIntOrNull() }.toSet()
fun storeDays(days: Set<Int>): String = csv(days.sorted().map { it.toString() })

// ───────────────────────────── small pieces ─────────────────────────────

/** A section header like the prototype's `.sec-h`: title, optional count or action. */
@Composable
fun SecHead(title: String, action: String? = null, onAction: (() -> Unit)? = null, trailing: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = Space.l, bottom = Space.xs).semantics { heading() }, verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = Df.type.titleSmall, color = Df.colors.ink, modifier = Modifier.weight(1f))
        if (trailing != null) Text(trailing, style = Df.type.caption, color = Df.colors.mut)
        if (action != null && onAction != null) DfTextButton(action, onAction)
    }
}

/** A card holding list rows (dividers between them). */
@Composable
fun ListCard(content: @Composable ColumnScope.() -> Unit) =
    DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp), content = content)

/**
 * One row of a card in a lazy list (P4): the rows of [ListCard] as separate lazy items, so only the visible ones are
 * composed. The first has the card's rounded top, the last its rounded bottom; between them only the side borders.
 */
@Composable
fun Modifier.cardSegment(first: Boolean, last: Boolean): Modifier {
    val r = Radius.card; val line = Df.colors.line; val zero = 0.dp
    val shape = RoundedCornerShape(if (first) r else zero, if (first) r else zero, if (last) r else zero, if (last) r else zero)
    return fillMaxWidth().clip(shape).background(Df.colors.surf).drawWithContent {
        drawContent()
        // the outline, run past the clipped edges where this row continues the card, so those edges show no line
        val extraTop = if (first) 0f else 4.dp.toPx(); val extraBottom = if (last) 0f else 4.dp.toPx()
        val outline = shape.createOutline(androidx.compose.ui.geometry.Size(size.width, size.height + extraTop + extraBottom), layoutDirection, this)
        translate(top = -extraTop) { drawOutline(outline, line, style = Stroke(2.dp.toPx())) }   // half inside the clip: 1 dp
    }.padding(start = Space.l, end = Space.l, top = if (first) 2.dp else zero, bottom = if (last) 2.dp else zero)
}

/** [list] as the rows of one card, each its own lazy item keyed by [key]. */
fun <T> androidx.compose.foundation.lazy.LazyListScope.cardItems(list: List<T>, key: (T) -> Any, row: @Composable (Int, T) -> Unit) =
    itemsIndexed(list, key = { _, t -> key(t) }) { i, t ->
        Column(Modifier.cardSegment(first = i == 0, last = i == list.lastIndex)) { row(i, t) }
    }

@Composable
fun Emoji(e: String, size: Int = 22) = Text(e, fontSize = size.sp, modifier = Modifier.clearAndSetSemantics { })

/** A routine's icon on a tile tinted with its colour (RELEASE_1.1.0 §4). */
@Composable
fun RoutineTile(icon: String, color: String, size: Int = 44, onClick: (() -> Unit)? = null, label: String? = null) {
    val col = runCatching { col(color) }.getOrDefault(Df.colors.acc)
    Box(Modifier.size(size.dp).clip(RoundedCornerShape(Radius.tile)).background(col.copy(alpha = if (Df.colors.isDark) .28f else .2f))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClickLabel = label, onClick = onClick) else Modifier)
        .then(if (label != null) Modifier.semantics { contentDescription = label } else Modifier),
        contentAlignment = Alignment.Center) { Text(icon, fontSize = (size * 0.5).sp, modifier = Modifier.clearAndSetSemantics { }) }
}

/** A progress bar (water, runner). */
@Composable
fun DfBar(fraction: Float, color: Color, modifier: Modifier = Modifier, height: Int = 10) {
    Box(modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(Radius.pill)).background(Df.colors.surf2)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(Radius.pill)).background(color))
    }
}

/** The "1/4" ring of a checklist task; opens its tick-only view. */
@Composable
fun ChecklistRing(done: Int, total: Int, label: String, onClick: () -> Unit) {
    val c = Df.colors
    Box(Modifier.size(Size.touch).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(38.dp)) {
            val sw = 3.dp.toPx(); val d = size.minDimension - sw
            drawArc(c.surf2, 0f, 360f, false, Offset(sw / 2, sw / 2), GSize(d, d), style = Stroke(sw))
            if (total > 0) drawArc(c.done, -90f, 360f * done / total, false, Offset(sw / 2, sw / 2), GSize(d, d), style = Stroke(sw, cap = StrokeCap.Round))
        }
        Text("$done/$total", style = Df.type.caption.copy(fontSize = 12.sp), color = c.ink, modifier = Modifier.clearAndSetSemantics { })
    }
}

// ───────────────────────────── rows ─────────────────────────────

/** A habit on Today, the runner or the wrap-up: tick habits have a check box, count habits − and +. */
@Composable
fun HabitRow(vm: Vm, h: Habit, date: LocalDate, divider: Boolean = true) {
    val v = vm.habitValue(h.id, date); val done = vm.habitDone(h, date)
    val streak = vm.streakOf(h)
    val sub = if (h.type == HabitType.Count) stringResource(R.string.habit_count_streak, v, h.goal, h.unit, streak)
        else stringResource(R.string.habit_streak, streak)
    val open = { vm.nav.open(Route.HabitPage(h.id)) }
    if (h.type == HabitType.Tick) {
        DfListRow(h.name, subtitle = sub, divider = divider,
            leading = { DfCheck(done, { vm.act { HabitRepo.tickHabit(h.id) } },
                stringResource(R.string.habit_tick_desc, h.name, stringResource(if (done) R.string.done_state else R.string.not_done_state))) },
            trailing = { Emoji(h.icon) }, onClick = open)
    } else {
        DfListRow(h.name, subtitle = sub, divider = divider, leading = { Emoji(h.icon) }, onClick = open, trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (done) DfPill(stringResource(R.string.habit_done))
                DfIconButton(minusIcon(), stringResource(R.string.habit_one_less), { vm.act { HabitRepo.bumpHabit(h.id, -1) } }, tint = Df.colors.mut)
                DfIconButton(Icons.Filled.Add, stringResource(R.string.habit_one_more), { vm.act { HabitRepo.bumpHabit(h.id, 1) } }, filled = true)
            }
        })
    }
}

/** A plain "−" icon (the core icon set has none). */
@Composable
fun minusIcon() = remember {
    androidx.compose.ui.graphics.vector.ImageVector.Builder("Remove", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(androidx.compose.ui.graphics.vector.PathParser().parsePathString("M19,13H5v-2h14v2z").toNodes(),
            fill = androidx.compose.ui.graphics.SolidColor(Color.Black))
    }.build()
}

/**
 * A task row. A note has a tick box; a checklist shows its "1/4" ring, which opens the tick-only view.
 * From Plan ([fromPlan]), tapping the title opens the read-only view with Edit; elsewhere a note's title does nothing.
 */
@Composable
fun TaskRow(vm: Vm, t: Task, fromPlan: Boolean, divider: Boolean = true, selecting: Boolean = false, selected: Boolean = false,
            onSelect: (() -> Unit)? = null) {
    val its = vm.itemsOf(t.id); val list = t.kind == TaskKind.Checklist && its.isNotEmpty()
    val today = vm.appDate().toString()
    val overdue = !t.done && t.date != null && t.date < today
    val place = vm.routines.value.find { it.id == t.placeId }
    val sub = buildList {
        if (overdue) add(stringResource(if (t.date == LocalDate.parse(today).minusDays(1).toString()) R.string.task_due_yesterday else R.string.task_overdue))
        if (t.time != null) add(fmtMinute(tmin(t.time)))
        if (list) add(stringResource(R.string.task_checklist_of, its.count { it.done }, its.size))
        if (t.repeat == Repeat.Daily) add(stringResource(R.string.task_every_day))
        if (t.repeat == Repeat.Weekdays) add(stringResource(R.string.task_weekdays))
        if (place != null) add(stringResource(R.string.task_when_at, place.name))
        if (fromPlan && !overdue && t.date != null && t.date != today) add(fmtShortDate(LocalDate.parse(t.date)))
    }.joinToString(", ")
    val open = { vm.uiSheet = UiSheet.TaskView(t.id, canEdit = fromPlan) }
    val doneMsg = stringResource(R.string.task_done_toast)
    val c = Df.colors
    Column {
        Row(Modifier.fillMaxWidth().heightIn(min = Size.rowMin).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            when {
                selecting -> DfCheck(selected, { onSelect?.invoke() }, t.title)
                list -> ChecklistRing(its.count { it.done }, its.size, stringResource(R.string.task_ring_desc, t.title, its.count { it.done }, its.size), open)
                else -> DfCheck(t.done, { vm.act { val wasDone = t.done; TaskRepo.toggleTask(t.id)
                    if (!wasDone) vm.say(doneMsg) { vm.act { TaskRepo.toggleTask(t.id) } } } },
                    stringResource(R.string.habit_tick_desc, t.title, stringResource(if (t.done) R.string.done_state else R.string.not_done_state)))
            }
            Spacer(Modifier.width(Space.m))
            val tap = when { selecting -> onSelect; fromPlan || list -> open; else -> null }
            Column(Modifier.weight(1f).then(if (tap != null) Modifier.clickable(onClick = tap) else Modifier).padding(vertical = 4.dp)) {
                Text(t.title, style = Df.type.bodyStrong, color = if (t.done) c.mut else c.ink,
                    textDecoration = if (t.done) TextDecoration.LineThrough else null)
                if (sub.isNotEmpty()) Text(sub, style = Df.type.caption, color = if (overdue) c.alert else c.mut)
            }
        }
        if (divider) androidx.compose.material3.HorizontalDivider(thickness = 1.dp, color = c.line)
    }
}

// ───────────────────────────── sheets ─────────────────────────────

/** Shows whichever 1.1.0 sheet is open ([Vm.uiSheet]). */
@Composable
fun UiSheets(vm: Vm) {
    val current = vm.uiSheet
    // one closer per sheet: it slides the sheet down, then clears it only if it's still the sheet on screen
    val closer = remember(current) { SheetCloser { if (vm.uiSheet == current) vm.uiSheet = null } }
    val close = { closer.request() }
    CompositionLocalProvider(LocalSheetCloser provides closer) { when (val s = current) {
        null -> {}
        UiSheet.WaterAmount -> WaterAmountSheet(vm, close)
        is UiSheet.Kind -> KindSheet(vm, LocalDate.parse(s.date), close)
        is UiSheet.Habit -> HabitSheet(vm, s.id, close)
        is UiSheet.TaskView -> TaskViewSheet(vm, s.id, s.canEdit, close)
        UiSheet.FixYesterday -> FixYesterdaySheet(vm, close)
        is UiSheet.KindEdit -> KindEditSheet(vm, s.id, close)
        UiSheet.KindPresets -> KindPresetsSheet(vm, close)
    } }
}

/** The sheet's subject is gone (e.g. the task was finished elsewhere): nothing is drawn, so clear it straight away. */
@Composable
private fun SheetGone(vm: Vm) { LaunchedEffect(Unit) { vm.uiSheet = null } }

@Composable
private fun WaterAmountSheet(vm: Vm, close: () -> Unit) {
    val w = vm.water() ?: return SheetGone(vm)
    val ml = vm.habitValue(WATER_ID, vm.appDate())
    DfBottomSheet(close, title = stringResource(R.string.water_sheet_title)) {
        Text(stringResource(R.string.water_sheet_now, fmtMl(ml), fmtMl(w.goal)), style = Df.type.body, color = Df.colors.mut)
        Spacer(Modifier.height(Space.m))
        listOf(100, 150, 200, 250, 300, 500, 750, 1000).chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                row.forEach { v -> DfPill(fmtMl(v), Modifier.weight(1f), onClick = { vm.act { WaterRepo.addMl(v) }; close() }) }
            }
        }
        Text(stringResource(R.string.water_sheet_hint), style = Df.type.caption, color = Df.colors.mut)
    }
}

@Composable
private fun KindSheet(vm: Vm, date: LocalDate, close: () -> Unit) {
    val today = vm.appDate()
    val current = vm.kindOn(date); val usual = vm.usualKind(date)
    var pick by remember { mutableStateOf(current) }
    var len by remember { mutableIntStateOf(1) }
    val title = when (date) { today -> stringResource(R.string.kind_sheet_title_today); today.plusDays(1) -> stringResource(R.string.kind_sheet_title_tomorrow)
        else -> stringResource(R.string.kind_sheet_title_day, fmtShortDate(date)) }
    DfBottomSheet(close, title = title) {
        Text(stringResource(R.string.kind_sheet_sub), style = Df.type.body, color = Df.colors.mut)
        Spacer(Modifier.height(Space.m))
        Column(Modifier.semantics { selectableGroup() }) {
            vm.kinds.value.forEach { k ->
                val pz = pausedBy(k.id, dowOf(date), vm.routines.value, vm.habits.value)
                val on = pick == k.id
                Row(Modifier.fillMaxWidth().padding(bottom = Space.s).clip(RoundedCornerShape(Radius.field))
                    .border(if (on) 2.dp else 1.dp, if (on) Df.colors.acc else Df.colors.line, RoundedCornerShape(Radius.field))
                    .selectable(on, role = Role.RadioButton) { pick = k.id }.padding(Space.m), verticalAlignment = Alignment.CenterVertically) {
                    Emoji(k.icon); Spacer(Modifier.width(Space.m))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(k.name, style = Df.type.bodyStrong, color = Df.colors.ink)
                            if (k.id == usual) { Spacer(Modifier.width(Space.s)); DfPill(stringResource(R.string.kind_usual)) }
                        }
                        Text(if (pz.isEmpty()) stringResource(R.string.kind_everything_on) else stringResource(R.string.kind_pauses, pz.joinToString(", ")),
                            style = Df.type.caption, color = Df.colors.mut)
                    }
                }
            }
        }
        if (pick != usual) {
            Text(stringResource(R.string.kind_how_long), style = Df.type.label, color = Df.colors.mut,
                modifier = Modifier.padding(top = Space.s, bottom = Space.s))
            DfSegmented(listOf(1 to stringResource(R.string.kind_len_1), 2 to stringResource(R.string.kind_len_2),
                3 to stringResource(R.string.kind_len_3), 7 to stringResource(R.string.kind_len_7)), len, { len = it })
            Text((if (len > 1) stringResource(R.string.kind_until, fmtShortDate(date.plusDays(len - 1L))) + " " else "") + stringResource(R.string.kind_after),
                style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.xs))
        }
        Spacer(Modifier.height(Space.l))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            DfButton(stringResource(R.string.cancel), close, Modifier.weight(1f), kind = DfButtonKind.Secondary)
            DfButton(stringResource(R.string.save), { pick?.let { k -> vm.act { DayRepo.setKind(date, if (k == usual) 1 else len,
                k) } }; close() }, Modifier.weight(1f))
        }
    }
}

/** Add or edit a habit (RELEASE_1.1.0 §5): icon, name, tick or count, goal and unit, days, kinds, reminder. */
@Composable
fun HabitSheet(vm: Vm, id: String?, close: () -> Unit) {
    val existing = vm.habits.value.find { it.id == id }
    val ks = vm.kindSetup()
    // saveable: the draft survives Android stopping the app in the background (A5)
    var h by rememberSaveable(id, stateSaver = HabitDraftSaver) { mutableStateOf(existing ?: Habit(uid(), "", "✨", PALETTE[0],
        HabitType.Tick, 1, "", ALL_DAYS, null, true,
        (vm.habits.value.maxOfOrNull { it.sortOrder } ?: 0) + 1, storeKinds(newItemKinds(ks)))) }
    var goalText by rememberSaveable(id) { mutableStateOf(h.goal.toString()) }
    var pickIcon by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val short = stringArrayResource(R.array.dow_short).toList(); val long = stringArrayResource(R.array.dow_long).toList()
    val needName = stringResource(R.string.habit_name_needed); val saved = stringResource(R.string.habit_saved)
    val deleted = stringResource(R.string.undo_deleted, h.name)
    val iconLabel = stringResource(R.string.habit_icon)
    DfBottomSheet(close, title = stringResource(if (existing == null) R.string.habit_new else R.string.habit_edit)) {
        Column {   // the sheet scrolls (DfBottomSheet)
            if (existing == null) {
                Text(stringResource(R.string.habit_templates), style = Df.type.label, color = Df.colors.mut)
                Row(Modifier.horizontalScrollCompat().padding(vertical = Space.s), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                    HABIT_TEMPLATES.values.filter { it.id != "water" && vm.habits.value.none { h2 -> h2.name == it.name } }.forEach { t ->
                        DfPill("${t.icon} ${t.name}", onClick = {
                            h = h.copy(name = t.name, icon = t.icon, type = if (t.count) HabitType.Count else HabitType.Tick, goal = t.goal, unit = t.unit,
                                days = storeDays(t.days), time = t.time?.let { m -> hhmm(m) }); goalText = t.goal.toString()
                        })
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(Radius.tile)).background(Df.colors.surf2)
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.icon_choose)) { pickIcon = !pickIcon }
                    .semantics { contentDescription = iconLabel }, contentAlignment = Alignment.Center) { Text(h.icon, fontSize = 28.sp) }
                Spacer(Modifier.width(Space.m))
                DfTextField(stringResource(R.string.habit_name), h.name, { h = h.copy(name = it) }, Modifier.weight(1f),
                    stringResource(R.string.habit_name_hint))
            }
            if (pickIcon) EmojiGrid(h.icon) { h = h.copy(icon = it); pickIcon = false }
            Spacer(Modifier.height(Space.m))
            DfSegmented(listOf(HabitType.Tick to stringResource(R.string.habit_tick), HabitType.Count to stringResource(R.string.habit_count)), h.type,
                { h = h.copy(type = it, goal = if (it == HabitType.Tick) 1 else h.goal.coerceAtLeast(1)); goalText = h.goal.toString() })
            if (h.type == HabitType.Count) Row(Modifier.padding(top = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                DfTextField(stringResource(R.string.habit_goal), goalText, { goalText = it.filter(Char::isDigit).take(4) }, Modifier.weight(1f), number = true)
                DfTextField(stringResource(R.string.habit_unit), h.unit, { h = h.copy(unit = it) }, Modifier.weight(1f),
                    stringResource(R.string.habit_unit_hint))
            }
            Label(stringResource(R.string.days))
            DfDayPills(parseDays(h.days),
                { d -> val s = parseDays(h.days); h = h.copy(days = storeDays(if (d in s && s.size > 1) s - d else s + d)) }, short, long)
            if (ks.on) KindPills(vm, parseKinds(h.kinds)) { h = h.copy(kinds = storeKinds(it)) }
            Spacer(Modifier.height(Space.m))
            Row(verticalAlignment = Alignment.CenterVertically) {
                DfTimeField(stringResource(R.string.habit_reminder), h.time, { h = h.copy(time = it, remind = true) }, Modifier.weight(1f))
                if (h.time != null) DfIconButton(Icons.Filled.Close, stringResource(R.string.clear_time), { h = h.copy(time = null) }, tint = Df.colors.mut)
            }
            Spacer(Modifier.height(Space.l))
            DfButton(stringResource(if (existing == null) R.string.habit_add else R.string.save), {
                val g = goalText.toIntOrNull()?.coerceAtLeast(1) ?: 1
                if (h.name.isBlank()) vm.say(needName)
                else { vm.act { HabitRepo.save(h.copy(name = h.name.trim(), goal = if (h.type == HabitType.Tick) 1 else g)) }; vm.say(saved); close() }
            }, Modifier.fillMaxWidth())
            if (existing != null) {
                Spacer(Modifier.height(Space.s))
                DfButton(stringResource(R.string.habit_delete), { confirmDelete = true }, Modifier.fillMaxWidth(), kind = DfButtonKind.Danger)
            }
        }
    }
    if (confirmDelete) DfDialog(stringResource(R.string.habit_delete_q), confirm = stringResource(R.string.delete) to {
        confirmDelete = false; close(); vm.nav.close(Route.HabitPage(h.id)); vm.undoable(deleted) { HabitRepo.delete(h.id) } },
        onDismissRequest = { confirmDelete = false }, text = stringResource(R.string.habit_delete_body),
        dismiss = stringResource(R.string.cancel) to { confirmDelete = false }, destructive = true)
}

@Composable
private fun Modifier.horizontalScrollCompat() = this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
fun Label(text: String) = Text(text, style = Df.type.label, color = Df.colors.mut, modifier = Modifier.padding(top = Space.l, bottom = Space.s))

/** Kind-of-day pills for an editor (only when day types are on). Null = every kind; at least one stays on. */
@Composable
fun KindPills(vm: Vm, kinds: Set<String>?, onChange: (Set<String>?) -> Unit) {
    val all = vm.kinds.value.map { it.id }
    val on = kinds ?: all.toSet()
    Label(stringResource(R.string.kinds_of_day))
    FlowRowCompat {
        vm.kinds.value.forEach { k ->
            DfPill("${k.icon} ${k.name}", selected = k.id in on, onClick = {
                val next = if (k.id in on) on - k.id else on + k.id
                if (next.isNotEmpty()) onChange(if (next.containsAll(all)) null else next)
            })
        }
    }
    Text(stringResource(R.string.kinds_hint), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.xs))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FlowRowCompat(content: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalArrangement = Arrangement.spacedBy(Space.s)) { content() }

/** The 32-emoji grid (routines and habits). */
@Composable
fun EmojiGrid(selected: String, onPick: (String) -> Unit) {
    LazyVerticalGrid(GridCells.Fixed(8), Modifier.fillMaxWidth().heightIn(max = 220.dp).padding(top = Space.s),
        horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items(EMOJIS) { e ->
            Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(Radius.check))
                .background(if (e == selected) Df.colors.acc.copy(alpha = .3f) else Df.colors.surf2)
                .selectable(e == selected, role = Role.RadioButton) { onPick(e) }
                .semantics { contentDescription = e }, contentAlignment = Alignment.Center) { Text(e, fontSize = 20.sp) }
        }
    }
}

/** A task, read-only (RELEASE_1.1.0 §6): a checklist ticks here; a note has Mark done. Edit only from Plan. */
@Composable
private fun TaskViewSheet(vm: Vm, id: String, canEdit: Boolean, close: () -> Unit) {
    // closes only once the tasks have loaded and this one isn't there: opened from a widget with Dinam swiped away, the
    // list is still empty for a moment and the sheet used to close before the steps showed (TC-WID-033)
    val t = vm.tasks.value.find { it.id == id } ?: return if (vm.tasksLoaded) SheetGone(vm) else Unit
    val its = vm.itemsOf(t.id); val list = t.kind == TaskKind.Checklist && its.isNotEmpty()
    val place = vm.routines.value.find { it.id == t.placeId }
    val listDone = stringResource(R.string.checklist_done_toast)
    val meta = buildList {
        add(when { t.date == null -> stringResource(R.string.task_no_date); t.date == vm.appDate().toString() -> stringResource(R.string.task_today)
            else -> fmtShortDate(LocalDate.parse(t.date)) })
        if (t.time != null) add(fmtMinute(tmin(t.time)))
        if (t.repeat == Repeat.Daily) add(stringResource(R.string.task_every_day))
        if (t.repeat == Repeat.Weekdays) add(stringResource(R.string.task_weekdays))
        if (place != null) add(stringResource(R.string.task_when_at, place.name))
    }.joinToString(" · ")
    DfBottomSheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(t.title, style = Df.type.title, color = Df.colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
            if (canEdit) DfButton(stringResource(R.string.edit), { close(); vm.nav.open(Route.TaskEdit(t.id)) },
                kind = DfButtonKind.Secondary, icon = Icons.Filled.Edit)
        }
        Text(meta, style = Df.type.body, color = Df.colors.mut, modifier = Modifier.padding(top = 2.dp, bottom = Space.m))
        if (list) {
            Row { Text(stringResource(R.string.task_ticked, its.count { it.done }, its.size), style = Df.type.caption,
                color = Df.colors.mut, modifier = Modifier.weight(1f))
                if (t.done) DfPill(stringResource(R.string.habit_done)) }
            Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {   // capped first: the sheet itself scrolls
                its.forEachIndexed { i, it ->
                    DfListRow(it.text, divider = i < its.lastIndex, leading = { DfCheck(it.done,
                        { _ -> vm.act { if (TaskRepo.toggleItem(it.id)) vm.say(listDone) } }, it.text) },
                        onClick = { vm.act { if (TaskRepo.toggleItem(it.id)) vm.say(listDone) } })
                }
            }
            Text(stringResource(R.string.task_done_when) + if (t.repeat != Repeat.None) " " + stringResource(R.string.task_ticks_clear) else "",
                style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
        } else {
            DfButton(stringResource(if (t.done) R.string.task_mark_not_done else R.string.task_mark_done),
                { vm.act { TaskRepo.toggleTask(t.id) }; close() }, Modifier.fillMaxWidth(), kind = if (t.done) DfButtonKind.Secondary else DfButtonKind.Primary)
        }
    }
}
