package com.dinam.app.ui.screens

import androidx.compose.ui.focus.focusRequester

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*
import com.dinam.app.ui.icons.DragHandle
import com.dinam.app.ui.nav.Route
import sh.calvin.reorderable.ReorderableColumn

/** Routines (RELEASE_1.1.0 §4): Daily in time order, Any time, then Places by most used; search. */
@Composable
fun RoutinesScreen(vm: Vm) {
    var q by rememberSaveable { mutableStateOf("") }
    val date = vm.appDate(); val next = vm.upNext()
    fun match(m: Routine) = q.isBlank() || m.name.contains(q.trim(), ignoreCase = true)
    val routines = vm.routines.value.filter { it.type == RoutineType.Routine && match(it) }
    val timed = routines.filter { it.usualTime != null }.sortedBy { it.usualTime }
    val any = routines.filter { it.usualTime == null }.sortedBy { it.name.lowercase() }
    val places = vm.routines.value.filter { it.type == RoutineType.Place && match(it) }.sortedByDescending { it.runs }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 96.dp)) {
            item { Text(stringResource(R.string.tab_routines), style = Df.type.headline, color = Df.colors.ink,
                modifier = Modifier.padding(top = Space.m, bottom = Space.s).semantics { heading() }) }
            item { SearchField(q, { q = it }, stringResource(R.string.routines_search)) }
            item { SecHead(stringResource(R.string.routines_daily), trailing = stringResource(R.string.routines_in_time_order)) }
            if (timed.isEmpty()) item { DfCard { Text(stringResource(R.string.routines_none_match), style = Df.type.body, color = Df.colors.mut) } }
            items(timed, key = { it.id }) { RoutineCard(vm, it, date, it.id == next?.id) }
            if (any.isNotEmpty()) {
                item { SecHead(stringResource(R.string.routines_any_time)) }
                items(any, key = { it.id }) { RoutineCard(vm, it, date, false) }
            }
            item { SecHead(stringResource(R.string.routines_places), trailing = stringResource(R.string.routines_most_used)) }
            if (places.isEmpty()) item { DfCard { Text(stringResource(R.string.routines_no_places), style = Df.type.body, color = Df.colors.mut) } }
            items(places, key = { it.id }) { RoutineCard(vm, it, date, false) }
        }
        DfFab(stringResource(R.string.routines_new), Modifier.align(Alignment.BottomEnd)) { vm.nav.open(Route.RoutineEdit(null)) }
    }
}

@Composable
fun SearchField(q: String, onChange: (String) -> Unit, hint: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.pill)).background(Df.colors.surf)
        .border(1.dp, Df.colors.line, RoundedCornerShape(Radius.pill)).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Search, null, tint = Df.colors.mut); Spacer(Modifier.width(Space.s))
        Box(Modifier.weight(1f)) { PlainField(q, onChange, hint) }
        if (q.isNotEmpty()) DfIconButton(Icons.Filled.Close, stringResource(R.string.close), { onChange("") }, tint = Df.colors.mut)
    }
}

/** A borderless text input (search, checklist items). */
@Composable
fun PlainField(value: String, onChange: (String) -> Unit, hint: String, modifier: Modifier = Modifier, number: Boolean = false, padH: Dp = 0.dp,
               wrap: Boolean = false) {
    val c = Df.colors
    val state = androidx.compose.foundation.text.input.rememberTextFieldState(value)
    val change by rememberUpdatedState(onChange)
    LaunchedEffect(value) { if (state.text.toString() != value) state.edit { replace(0, length, value) } }
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.collect { change(it) } }
    com.dinam.app.ui.design.ShowWhatWasKept(state, value) { v -> state.edit { replace(0, length, v) } }
    androidx.compose.foundation.text.BasicTextField(state, modifier.fillMaxWidth().padding(vertical = 12.dp).semantics { contentDescription = hint },
        // [wrap]: up to 3 lines, so a long step name stays readable on a narrow phone or with large text (TC-RUN-047)
        lineLimits = if (wrap) androidx.compose.foundation.text.input.TextFieldLineLimits.MultiLine(1, 3)
            else androidx.compose.foundation.text.input.TextFieldLineLimits.SingleLine,
        textStyle = Df.type.body.copy(color = c.ink), cursorBrush = androidx.compose.ui.graphics.SolidColor(c.acc),
        keyboardOptions = if (number) androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number)
            else androidx.compose.foundation.text.KeyboardOptions(capitalization = androidx.compose.ui.text.input.KeyboardCapitalization.Sentences),
        decorator = { inner -> Box(Modifier.padding(horizontal = padH)) { if (state.text.isEmpty()) Text(hint, style = Df.type.body,
            color = c.mut); inner() } })
}

/**
 * Gives this field the focus (and the keyboard) when it has just been added with "+ Add item", so typing goes into the
 * new item, not the one typed in before (Dec 2026). [done] clears the "new" mark once it has the focus.
 */
@Composable
fun Modifier.focusWhenNew(isNew: Boolean, done: () -> Unit): Modifier {
    if (!isNew) return this
    val fr = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(50); runCatching { fr.requestFocus() }; done() }
    return this.focusRequester(fr)
}

/** The prototype's floating "+ New …" button. */
@Composable
fun DfFab(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(modifier.padding(Space.l).heightIn(min = 56.dp).clip(RoundedCornerShape(Radius.fab)).background(Df.colors.acc)
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.Add, null, tint = Df.colors.accInk); Spacer(Modifier.width(Space.s))
        Text(label, style = Df.type.label.copy(fontSize = 15.sp), color = Df.colors.accInk)
    }
}

@Composable
private fun RoutineCard(vm: Vm, m: Routine, date: LocalDate, isNext: Boolean) {
    val its = vm.stepsOf(m.id); val mins = totalMinutes(its.map { Step(it.id, it.minutes) })
    val days = parseDays(m.days); val dow = dowOf(date)
    val short = stringArrayResource(R.array.dow_short)
    val paused = m.type == RoutineType.Routine && !m.showOnHome
    val done = vm.routineDone(m.id, date)
    val skipped = vm.skipsByDay[date.toString()].orEmpty().any { it.momentId == m.id }
    val sub = buildList {
        add(pluralStringResource(R.plurals.routine_things, its.size, its.size))
        if (mins != null) add(stringResource(R.string.routine_about_min, mins))
        if (m.usualTime != null) add(fmtMinute(m.usualTime))
        if (m.type == RoutineType.Place) add(pluralStringResource(R.plurals.routine_used, m.runs, m.runs))
    }.joinToString(", ")
    val edit = { vm.nav.open(Route.RoutineEdit(m.id)) }
    Box(Modifier.padding(bottom = Space.s)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Df.colors.surf)
            .border(if (isNext) 2.dp else 1.dp, if (isNext) Df.colors.acc else Df.colors.line, RoundedCornerShape(Radius.card)).padding(Space.m)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoutineTile(m.icon, m.color, onClick = edit, label = stringResource(R.string.routine_edit_desc, m.name))
                Spacer(Modifier.width(Space.m))
                Column(Modifier.weight(1f).clickable(onClick = edit)) {
                    Text(m.name, style = Df.type.bodyStrong, color = Df.colors.ink)
                    Text(sub, style = Df.type.caption, color = Df.colors.mut)
                }
                when {
                    paused -> DfPill(stringResource(R.string.routine_paused))
                    done && m.type == RoutineType.Routine -> DfPill(stringResource(R.string.habit_done))
                    else -> Row(verticalAlignment = Alignment.CenterVertically) {
                        if (skipped) { DfPill(stringResource(R.string.routine_skipped_today)); Spacer(Modifier.width(Space.xs)) }
                        DfButton(stringResource(R.string.up_start), { vm.startRoutine(m.id) },
                            kind = if (isNext) DfButtonKind.Primary else DfButtonKind.Secondary)
                    }
                }
            }
            if (m.type == RoutineType.Routine && days.size < 7) Row(Modifier.padding(start = 56.dp, top = Space.s),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf(1, 2, 3, 4, 5, 6, 0).forEach { d -> DfPill(short[d], selected = d in days) }
            }
            if (m.type == RoutineType.Routine && !paused) {
                val note = when {
                    dow !in days -> stringResource(R.string.routine_not_today)
                    !onKind(parseKinds(m.kinds), vm.kindOn(date)) -> stringResource(R.string.routine_paused_kind, vm.kind(vm.kindOn(date))?.name ?: "")
                    else -> null
                }
                if (note != null) Text(note, style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(start = 56.dp, top = Space.xs))
            }
        }
    }
}

/** An editable checklist step. */
private data class StepDraft(val id: String, val text: String, val minutes: String)
private val StepDraftsSaver = rowsSaver<StepDraft>({ listOf(it.id, it.text, it.minutes) }, { StepDraft(it[0], it[1], it[2]) })

/** New or Edit routine / place (RELEASE_1.1.0 §4). */
@Composable
fun RoutineEditor(vm: Vm, id: String?) {
    val existing = vm.routines.value.find { it.id == id }
    val ks = vm.kindSetup()
    // saveable: the draft survives Android stopping the app in the background (A5)
    var m by rememberSaveable(id, stateSaver = RoutineDraftSaver) { mutableStateOf(existing ?: Routine(uid(), null, RoutineType.Routine, "",
        "✨", PALETTE[vm.routines.value.size % PALETTE.size], 0, null, (vm.routines.value.maxOfOrNull { it.sortOrder } ?: 0) + 1,
        showOnHome = true, usualTime = com.dinam.app.rules.DEFAULT_OFFICE, kinds = storeKinds(newItemKinds(ks)))) }
    var steps by rememberSaveable(id, stateSaver = StepDraftsSaver) { mutableStateOf(vm.stepsOf(m.id).map { StepDraft(it.id, it.text,
        it.minutes?.toString() ?: "") }.ifEmpty { listOf(StepDraft(uid(), "", "")) }) }
    var pickIcon by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val short = stringArrayResource(R.array.dow_short).toList(); val long = stringArrayResource(R.array.dow_long).toList()
    val needName = stringResource(R.string.routine_name_needed); val saved = stringResource(R.string.routine_saved)
    val deleted = stringResource(R.string.undo_deleted, m.name)
    val total = totalMinutes(steps.map { Step(it.id, it.minutes.toIntOrNull()) })
    fun save() {
        if (m.name.isBlank()) { vm.say(needName); return }
        val items = steps.filter { it.text.isNotBlank() }.mapIndexed { i, s -> RoutineStep(s.id, m.id, s.text.trim(), i,
            s.minutes.toIntOrNull()?.coerceIn(0, 240)) }
        val out = if (m.type == RoutineType.Place) m.copy(usualTime = null, readyBy = null, showOnHome = false) else m.copy(name = m.name.trim())
        vm.act { RoutineRepo.save(out.copy(name = out.name.trim()), items) }; vm.say(saved); vm.nav.back()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = Space.xs, vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            DfIconButton(Icons.Filled.Close, stringResource(R.string.close), { vm.nav.back() })
            Text(stringResource(if (existing == null) R.string.routine_new else R.string.routine_edit), style = Df.type.headline.copy(fontSize = 22.sp),
                color = Df.colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
            DfButton(stringResource(R.string.save), ::save, Modifier.padding(end = Space.m))
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xxl)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoutineTile(m.icon, m.color, size = 56, onClick = { pickIcon = !pickIcon }, label = stringResource(R.string.icon_choose))
                Spacer(Modifier.width(Space.m))
                DfTextField(stringResource(R.string.habit_name), m.name, { m = m.copy(name = it) }, Modifier.weight(1f),
                    stringResource(R.string.routine_name_hint))
            }
            if (pickIcon) EmojiGrid(m.icon) { m = m.copy(icon = it); pickIcon = false }
            Spacer(Modifier.height(Space.m))
            DfSegmented(listOf(RoutineType.Routine to stringResource(R.string.routine_kind_routine),
                RoutineType.Place to stringResource(R.string.routine_kind_place)),
                m.type, { t -> m = m.copy(type = t, showOnHome = t == RoutineType.Routine,
                    usualTime = if (t == RoutineType.Routine) m.usualTime ?: com.dinam.app.rules.DEFAULT_OFFICE else null) })
            if (m.type == RoutineType.Routine) RoutineSchedule(vm, m, short, long) { m = it }
            ColourPicker(m.color) { m = m.copy(color = it) }
            Spacer(Modifier.height(Space.m))
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                DfSwitchRow(stringResource(R.string.routine_optional), m.optionalChecklist, { m = m.copy(optionalChecklist = it) },
                    subtitle = stringResource(R.string.routine_optional_sub), divider = false)
            }
            StepsEditor(steps, total) { steps = it }
            if (existing != null && m.type == RoutineType.Routine) {
                Spacer(Modifier.height(Space.l))
                val paused = !m.showOnHome
                DfButton(stringResource(if (paused) R.string.routine_resume else R.string.routine_pause), {
                    m = m.copy(showOnHome = paused); vm.act { RoutineRepo.setPaused(m.id, !paused) } }, Modifier.fillMaxWidth(), kind = DfButtonKind.Secondary)
                Text(stringResource(if (paused) R.string.routine_paused_sub else R.string.routine_pause_sub), style = Df.type.caption, color = Df.colors.mut,
                    modifier = Modifier.padding(top = Space.xs))
            }
            if (existing != null) {
                Spacer(Modifier.height(Space.m))
                DfButton(stringResource(R.string.routine_delete), { confirmDelete = true }, Modifier.fillMaxWidth(), kind = DfButtonKind.Danger)
            }
        }
    }
    if (confirmDelete) DfDialog(stringResource(R.string.routine_delete_q), confirm = stringResource(R.string.delete) to {
        confirmDelete = false; vm.nav.back(); vm.undoable(deleted) { RoutineRepo.delete(m.id) } },
        onDismissRequest = { confirmDelete = false }, text = stringResource(R.string.routine_delete_body),
        dismiss = stringResource(R.string.cancel) to { confirmDelete = false }, destructive = true)
}

/** A routine's usual time, ready-by time, weekdays and kinds of day (the routine editor). */
@Composable
private fun RoutineSchedule(vm: Vm, m: Routine, short: List<String>, long: List<String>, change: (Routine) -> Unit) {
    val ks = vm.kindSetup()
    Spacer(Modifier.height(Space.m))
    Row(verticalAlignment = Alignment.CenterVertically) {
        DfTimeField(stringResource(R.string.routine_usual_time), m.usualTime?.let { hhmm(it) },
            { change(m.copy(usualTime = tmin(it))) }, Modifier.weight(1f))
        if (m.usualTime != null) DfIconButton(Icons.Filled.Close, stringResource(R.string.clear_time),
            { change(m.copy(usualTime = null)) }, tint = Df.colors.mut)
    }
    Text(stringResource(R.string.routine_usual_time_hint), style = Df.type.caption, color = Df.colors.mut,
        modifier = Modifier.padding(top = Space.xs))
    Spacer(Modifier.height(Space.m))
    Row(verticalAlignment = Alignment.CenterVertically) {
        DfTimeField(stringResource(R.string.routine_ready_by), m.readyBy?.let { hhmm(it) }, { change(m.copy(readyBy = tmin(it))) }, Modifier.weight(1f))
        if (m.readyBy != null) DfIconButton(Icons.Filled.Close, stringResource(R.string.clear_time),
            { change(m.copy(readyBy = null)) }, tint = Df.colors.mut)
    }
    Label(stringResource(R.string.days))
    DfDayPills(parseDays(m.days),
        { d -> val s = parseDays(m.days); change(m.copy(days = storeDays(if (d in s && s.size > 1) s - d else s + d))) }, short, long)
    if (ks.on) KindPills(vm, parseKinds(m.kinds)) { change(m.copy(kinds = storeKinds(it))) }
}

/** The eight routine colours, as large round targets. */
@Composable
private fun ColourPicker(current: String, pick: (String) -> Unit) {
    Label(stringResource(R.string.routine_colour))
    // wraps: eight 48 dp targets don't fit one line on a typical phone (the last ones were cut off)
    FlowRowCompat {
        PALETTE.forEachIndexed { i, hex ->
            val on = current == hex; val name = stringResource(R.string.routine_colour_n, i + 1, PALETTE.size)
            Box(Modifier.size(Size.touch).clip(CircleShape).clickable(role = Role.RadioButton) { pick(hex) }
                .semantics { contentDescription = name; selected = on }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).clip(CircleShape).background(col(hex))
                    .border(if (on) 3.dp else 0.dp, Df.colors.ink, CircleShape))
            }
        }
    }
}

/** A routine's checklist: drag to reorder (or the accessibility actions), text, minutes, remove, add. */
@Composable
private fun StepsEditor(steps: List<StepDraft>, total: Int?, set: (List<StepDraft>) -> Unit) {
    var newStep by remember { mutableStateOf<String?>(null) }   // the step just added: it gets the focus
    // a narrow phone or large text: the drag hint goes under the heading and each step's minutes under its name, so
    // nothing wraps a letter at a time ("Checklis / t", "mi / n") or cuts the step name (TC-RUN-047)
    val density = androidx.compose.ui.platform.LocalDensity.current
    val widthDp = with(density) { androidx.compose.ui.platform.LocalWindowInfo.current.containerSize.width.toDp() }
    val narrow = widthDp.value / density.fontScale < 300
    val heading = stringResource(R.string.routine_checklist) + (total?.let { stringResource(R.string.up_about_min, it) } ?: "")
    if (narrow) Column(Modifier.padding(top = Space.l, bottom = Space.s)) {
        Text(heading, style = Df.type.titleSmall, color = Df.colors.ink)
        Text(stringResource(R.string.routine_drag_hint), style = Df.type.caption, color = Df.colors.mut)
    } else Row(Modifier.padding(top = Space.l, bottom = Space.s), verticalAlignment = Alignment.CenterVertically) {
        Text(heading, style = Df.type.titleSmall, color = Df.colors.ink, modifier = Modifier.weight(1f))
        Text(stringResource(R.string.routine_drag_hint), style = Df.type.caption, color = Df.colors.mut)
    }
    DfCard(padding = PaddingValues(horizontal = Space.xs, vertical = 2.dp)) {
        ReorderableColumn(steps, onSettle = { from, to -> set(steps.toMutableList().apply { add(to, removeAt(from)) }) }) { i, s, dragging ->
            key(s.id) {
                ReorderableItem {
                    val moveUp = stringResource(R.string.routine_move_up); val moveDown = stringResource(R.string.routine_move_down)
                    Row(Modifier.fillMaxWidth().background(if (dragging) Df.colors.surf2 else Df.colors.surf).semantics {
                        customActions = listOfNotNull(
                            if (i > 0) CustomAccessibilityAction(moveUp) { set(steps.toMutableList().apply { add(i - 1,
                                removeAt(i)) }); true } else null,
                            if (i < steps.lastIndex) CustomAccessibilityAction(moveDown) { set(steps.toMutableList().apply { add(i + 1,
                                removeAt(i)) }); true } else null)
                    }, verticalAlignment = Alignment.CenterVertically) {
                        Icon(androidx.compose.material.icons.Icons.Filled.DragHandle, stringResource(R.string.routine_drag_desc, s.text),
                            tint = Df.colors.mut, modifier = Modifier.draggableHandle().size(Size.touch).padding(12.dp))
                        val minutes: @Composable () -> Unit = {
                            Box(Modifier.width(56.dp * density.fontScale.coerceIn(1f, 2f)).padding(horizontal = 4.dp)
                                .clip(RoundedCornerShape(Radius.check)).background(Df.colors.surf2)) {
                                PlainField(s.minutes,
                                    { t -> set(steps.map { if (it.id == s.id) it.copy(minutes = t.filter(Char::isDigit).take(3)) else it }) },
                                    stringResource(R.string.routine_min), number = true, padH = 6.dp)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            PlainField(s.text, { t -> set(steps.map { if (it.id == s.id) it.copy(text = t.replace('\n', ' ')) else it }) },
                                stringResource(R.string.routine_item_n, i + 1), Modifier.focusWhenNew(s.id == newStep) { newStep = null }, wrap = narrow)
                            if (narrow) Box(Modifier.padding(bottom = Space.xs)) { minutes() }
                        }
                        if (!narrow) minutes()
                        DfIconButton(Icons.Filled.Close, stringResource(R.string.routine_remove_item, s.text),
                            { set(steps.filter { it.id != s.id }) }, tint = Df.colors.mut)
                    }
                }
            }
        }
    }
    DfTextButton("+ " + stringResource(R.string.routine_add_item), { val n = StepDraft(uid(), "", ""); newStep = n.id; set(steps + n) })
    Text(stringResource(R.string.routine_minutes_hint), style = Df.type.caption, color = Df.colors.mut)
}

private typealias LocalDate = java.time.LocalDate
