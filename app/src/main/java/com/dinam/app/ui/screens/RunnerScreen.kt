package com.dinam.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*
import com.dinam.app.ui.nav.Route

/**
 * The routine runner (RELEASE_1.1.0 §4): steps with minutes, time left and "On time" / "x min late" against
 * Ready by, skipped steps, "Did you forget?", today's plan for I woke up, and the bedtime extras for Going to sleep.
 */
@Composable
fun RunnerScreen(vm: Vm) {
    val a = vm.active.value
    val m = vm.routines.value.find { it.id == a?.momentId }
    if (a == null || m == null) {
        // the runner opens as soon as a routine is started; the running-routine row arrives a routine later.
        // Close only if nothing is running after that (finished elsewhere, e.g. from a notification).
        LaunchedEffect(Unit) { kotlinx.coroutines.delay(1500); if (vm.active.value == null) vm.runner = false }
        return
    }
    val its = vm.stepsOf(m.id); val ck = uncsv(a.checked).toSet(); val sk = uncsv(a.skipped).toSet()
    val steps = its.map { Step(it.id, it.minutes, it.id in ck, it.id in sk) }
    val total = totalMinutes(steps); val now = vm.minute
    val late = lateBy(steps, now, m.readyBy); val cur = currentStep(steps)
    val started = ck.isNotEmpty() || sk.isNotEmpty()
    val col = runCatching { col(m.color) }.getOrDefault(Df.colors.acc)
    var forgot by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    LaunchedEffect(m.id) { forgot = RoutineRepo.forgotten(m.id) }
    var confirm by remember { mutableStateOf(false) }
    val doneMsg = stringResource(R.string.run_finished, m.name)
    val finish = { vm.act { RoutineRepo.finishRoutine() }; vm.runner = false; vm.say(doneMsg) }
    val unticked = its.size - ck.size
    Box(Modifier.fillMaxSize().background(Df.colors.bg)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(col.copy(alpha = .22f), Df.colors.bg)))
                    .padding(start = Space.gutter, end = Space.gutter, bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DfIconButton(Icons.Filled.Close, stringResource(R.string.run_finish_later), { vm.runner = false })
                        Spacer(Modifier.weight(1f))
                        Text(stringResource(R.string.run_n_of_m, ck.size, its.size),
                            style = Df.type.label, color = Df.colors.mut)
                    }
                    Text(m.icon, fontSize = 40.sp, modifier = Modifier.clearAndSetSemantics { })
                    Text(m.name, style = Df.type.display, color = Df.colors.ink, modifier = Modifier.semantics { heading() })
                    if (m.optionalChecklist) Text(stringResource(R.string.routine_optional), style = Df.type.caption, color = Df.colors.mut)
                    if (total != null) Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
                        Text("⏱ " + (if (started) stringResource(R.string.run_min_left,
                            minutesLeft(steps)) else stringResource(R.string.run_about_min, total)) +
                            (m.readyBy?.let { stringResource(R.string.run_ready_by, fmtMinute(it)) } ?: ""), style = Df.type.body, color = Df.colors.ink)
                        Spacer(Modifier.width(Space.s))
                        if (late != null && cur != null) {
                            if (late > 0) StatusPill(stringResource(R.string.run_late, late),
                                Df.colors.alert) else StatusPill(stringResource(R.string.run_on_time), Df.colors.done)
                        }
                    }
                    DfBar(if (its.isEmpty()) 1f else ck.size.toFloat() / its.size, col, Modifier.padding(top = Space.m))
                }
            }
            forgot.firstOrNull { (t, n) -> n >= 2 && its.any { it.text == t && it.id !in ck } }?.let { (t, n) ->
                item {
                    DfCard(Modifier.padding(horizontal = Space.gutter, vertical = Space.xs)) {
                        Text(stringResource(R.string.run_forget_title), style = Df.type.bodyStrong, color = Df.colors.ink)
                        Text(pluralStringResource(R.plurals.run_forget_body, n, t, n), style = Df.type.body, color = Df.colors.ink)
                    }
                }
            }
            if (m.mkey == "wake") item { TodaysPlan(vm) }
            if (m.mkey == "sleep") item { HabitsLeft(vm) }
            itemsIndexed(its, key = { _, it -> it.id }) { i, it ->
                val on = it.id in ck; val skipped = !on && it.id in sk; val isNow = total != null && cur?.id == it.id
                StepRow(it, on, skipped, isNow, { vm.act { RoutineRepo.toggleStep(it.id) } }, { vm.act { RoutineRepo.skipStep(it.id) } })
            }
            val saved = vm.tasks.value.filter { it.placeId == m.id && !it.done }
            if (saved.isNotEmpty()) item {
                Column(Modifier.padding(horizontal = Space.gutter, vertical = Space.s)) {
                    saved.forEach { t -> Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(stringResource(R.string.run_saved_for, m.name), col); Spacer(Modifier.width(Space.s))
                        Text(t.title, style = Df.type.body, color = Df.colors.ink) } }
                }
            }
            if (m.mkey == "sleep") item { Bedtime(vm) }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Df.colors.bg).padding(Space.l),
            horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            DfButton(stringResource(R.string.run_finish_later), { vm.runner = false }, Modifier.weight(1f), kind = DfButtonKind.Secondary)
            DfButton(stringResource(when (m.mkey) { "office" -> R.string.run_leaving; "sleep" -> R.string.run_good_night; else -> R.string.run_done }),
                { if (unticked > 0 && !m.optionalChecklist) confirm = true else finish() }, Modifier.weight(1.3f))
        }
    }
    if (confirm) DfDialog(pluralStringResource(R.plurals.run_unticked_title, unticked, unticked),
        confirm = stringResource(R.string.run_finish_anyway) to { confirm = false; finish() },
        onDismissRequest = { confirm = false }, text = stringResource(R.string.run_unticked_body),
        dismiss = stringResource(R.string.run_keep_going) to { confirm = false })
}

/** A step of the runner: the whole row ticks it; [onSkip] (none once finished) skips the step now or a skipped one. */
@Composable
private fun StepRow(it: RoutineStep, on: Boolean, skipped: Boolean, isNow: Boolean, onToggle: () -> Unit, onSkip: (() -> Unit)?) {
    Row(Modifier.padding(horizontal = Space.gutter).fillMaxWidth().clip(RoundedCornerShape(Radius.tile))
        .background(if (isNow) Df.colors.acc.copy(alpha = .14f) else Df.colors.bg)
        .toggleable(on, role = Role.Checkbox) { _ -> onToggle() }
        .heightIn(min = Size.rowMin).padding(horizontal = Space.s), verticalAlignment = Alignment.CenterVertically) {
        DfCheckMark(on)
        Spacer(Modifier.width(Space.m))
        Column(Modifier.weight(1f).padding(vertical = Space.s)) {
            Text(it.text, style = if (on) Df.type.body else Df.type.bodyStrong, color = if (on) Df.colors.mut else Df.colors.ink,
                textDecoration = if (on) TextDecoration.LineThrough else null)
            if (skipped) Text(stringResource(R.string.run_skipped), style = Df.type.caption, color = Df.colors.mut)
        }
        if (it.minutes != null) Text(if (isNow) stringResource(R.string.run_now_min, it.minutes) else stringResource(R.string.run_min, it.minutes),
            style = if (isNow) Df.type.label else Df.type.caption, color = if (isNow) Df.colors.ink else Df.colors.mut)
        if (onSkip != null && !on && (isNow || skipped)) DfTextButton(stringResource(if (skipped) R.string.run_unskip else R.string.run_skip), onSkip)
    }
}

/**
 * A routine finished today, opened again from the Today arc: the runner's page and steps, as it was finished, with
 * "Done at" in place of the time left. Ticking a step corrects the saved run straight away; nothing starts again.
 */
@Composable
fun RunDoneScreen(vm: Vm, runId: String) {
    var run by remember(runId) { mutableStateOf<RoutineRun?>(null) }
    var ck by remember(runId) { mutableStateOf<Set<String>?>(null) }
    LaunchedEffect(runId) {
        val r = Repo.dao.run(runId)
        if (r == null) { vm.nav.close(Route.RunDone(runId)); return@LaunchedEffect }
        run = r; ck = RoutineRepo.runTicks(r)
    }
    val r = run; val ticked = ck; val m = vm.routine(r?.momentId)
    if (r == null || ticked == null || m == null) return
    val its = vm.stepsOf(m.id)
    val col = runCatching { col(m.color) }.getOrDefault(Df.colors.acc)
    val close = { vm.nav.close(Route.RunDone(runId)) }
    val done = its.count { it.id in ticked }
    Box(Modifier.fillMaxSize().background(Df.colors.bg)) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 110.dp)) {
            item {
                Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(col.copy(alpha = .22f), Df.colors.bg)))
                    .padding(start = Space.gutter, end = Space.gutter, bottom = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        DfIconButton(Icons.Filled.Close, stringResource(R.string.close), close)
                        Spacer(Modifier.weight(1f))
                        Text(stringResource(R.string.run_n_of_m, done, its.size), style = Df.type.label, color = Df.colors.mut)
                    }
                    Text(m.icon, fontSize = 40.sp, modifier = Modifier.clearAndSetSemantics { })
                    Text(m.name, style = Df.type.display, color = Df.colors.ink, modifier = Modifier.semantics { heading() })
                    Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(stringResource(R.string.run_done_at, fmtMinute(java.time.Instant.ofEpochMilli(r.ts)
                            .atZone(java.time.ZoneId.systemDefault()).toLocalTime().let { it.hour * 60 + it.minute })), Df.colors.done)
                    }
                    Text(stringResource(R.string.run_done_edit_note), style = Df.type.caption, color = Df.colors.mut,
                        modifier = Modifier.padding(top = Space.s))
                    DfBar(if (its.isEmpty()) 1f else done.toFloat() / its.size, col, Modifier.padding(top = Space.m))
                }
            }
            if (m.mkey == "wake") item { TodaysPlan(vm) }
            if (m.mkey == "sleep") item { HabitsLeft(vm) }
            itemsIndexed(its, key = { _, it -> it.id }) { _, it ->
                val on = it.id in ticked
                StepRow(it, on, skipped = false, isNow = false, onToggle = {
                    val next = if (on) ticked - it.id else ticked + it.id
                    ck = next; vm.act { RoutineRepo.editRun(runId, next) }
                }, onSkip = null)
            }
            if (m.mkey == "sleep") item { Bedtime(vm) }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Df.colors.bg).padding(Space.l)) {
            DfButton(stringResource(R.string.run_done), close, Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun StatusPill(text: String, color: androidx.compose.ui.graphics.Color) {
    Text(text, style = Df.type.label, color = androidx.compose.ui.graphics.lerp(color, Df.colors.ink, if (Df.colors.isDark) 0f else .25f),
        modifier = Modifier.clip(RoundedCornerShape(Radius.pill)).background(color.copy(alpha = .16f)).padding(horizontal = 9.dp, vertical = 3.dp))
}

/** The check mark of a runner step (the whole row is the toggle). */
@Composable
private fun DfCheckMark(on: Boolean) {
    val c = Df.colors
    Box(Modifier.size(30.dp).clip(RoundedCornerShape(Radius.check)).background(if (on) c.done else androidx.compose.ui.graphics.Color.Transparent)
        .then(if (on) Modifier else Modifier.background(androidx.compose.ui.graphics.Color.Transparent)), contentAlignment = Alignment.Center) {
        androidx.compose.foundation.Canvas(Modifier.matchParentSize()) {
            if (!on) drawRoundRect(c.mut, cornerRadius = androidx.compose.ui.geometry.CornerRadius(9.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
        }
        if (on) Text("✓", color = if (c.isDark) c.bg else androidx.compose.ui.graphics.Color.White, fontSize = 16.sp)
    }
}

/** I woke up: today's plan (timed tasks and habits still to do). */
@Composable
private fun TodaysPlan(vm: Vm) {
    val date = vm.appDate(); val (o, t) = vm.tasksToday()
    val k = vm.kind(vm.kindOn(date))
    DfCard(Modifier.padding(horizontal = Space.gutter, vertical = Space.xs)) {
        Text("☀️ " + stringResource(R.string.run_todays_plan) + (k?.let { ", ${it.icon} ${it.name}" } ?: ""), style = Df.type.bodyStrong, color = Df.colors.ink)
        val lines = (o + t).filter { it.time != null }.map { it.title to fmtMinute(tmin(it.time)) } +
            vm.habitsOn(date).filter { !vm.habitDone(it, date) }.map { "${it.icon} ${it.name}" to "" }
        if (lines.isEmpty()) Text(stringResource(R.string.run_nothing_planned), style = Df.type.body, color = Df.colors.mut)
        lines.forEach { (a, b) -> Row(Modifier.padding(top = 6.dp)) {
            Text(a, style = Df.type.body, color = Df.colors.ink, modifier = Modifier.weight(1f)); Text(b, style = Df.type.body, color = Df.colors.mut) } }
    }
}

/** Going to sleep: "Not done today" habits to tick. */
@Composable
private fun HabitsLeft(vm: Vm) {
    val date = vm.appDate(); val left = vm.habitsOn(date).filter { !vm.habitDone(it, date) }
    if (left.isEmpty()) return
    DfCard(Modifier.padding(horizontal = Space.gutter, vertical = Space.xs)) {
        Text("🔔 " + stringResource(R.string.run_not_done_today), style = Df.type.bodyStrong, color = Df.colors.ink)
        Text(stringResource(R.string.run_keep_streaks), style = Df.type.caption, color = Df.colors.mut)
        left.forEachIndexed { i, h -> HabitRow(vm, h, date, divider = i < left.lastIndex) }
    }
}

/** Going to sleep: review what's left, tomorrow, and plan tomorrow (top 3 saved as tasks). */
@Composable
private fun Bedtime(vm: Vm) {
    val tomorrow = vm.appDate().plusDays(1)
    var plan by remember { mutableStateOf(listOf("", "", "")) }
    val planned = stringResource(R.string.run_tomorrow_planned)
    Column(Modifier.padding(horizontal = Space.gutter)) {
        if (vm.prefs.value.wrapUpOn) DfButton(stringResource(R.string.run_review_left), { vm.nav.open(Route.WrapUp) },
            Modifier.fillMaxWidth().padding(top = Space.s), kind = DfButtonKind.Secondary)
        TomorrowCard(vm, tomorrow)
        DfCard(Modifier.padding(top = Space.s)) {
            Text("🗓️ " + stringResource(R.string.run_plan_tomorrow), style = Df.type.bodyStrong, color = Df.colors.ink)
            plan.forEachIndexed { i, s -> DfTextField(stringResource(R.string.run_priority_n, i + 1), s,
                { v -> plan = plan.toMutableList().also { it[i] = v } }, Modifier.padding(top = Space.s)) }
            DfButton(stringResource(R.string.run_save_tomorrow), { vm.act { TaskRepo.saveTomorrowPlan(plan) }; plan = listOf("", "", ""); vm.say(planned) },
                Modifier.fillMaxWidth().padding(top = Space.m), kind = DfButtonKind.Secondary, enabled = plan.any { it.isNotBlank() })
        }
    }
}

/** Tomorrow: its kind of day (when on), the first routine and its tasks. Shared with the wrap-up. */
@Composable
fun TomorrowCard(vm: Vm, tomorrow: java.time.LocalDate, kindPicker: Boolean = false) {
    val first = vm.routinesOn(tomorrow).firstOrNull { it.mkey != "wake" }
    val ts = vm.tasks.value.filter { !it.done && TaskRepo.dueOn(it, tomorrow.toString(), dowOf(tomorrow)) }
    DfCard(Modifier.padding(top = Space.s)) {
        Text("🌙 " + stringResource(R.string.run_tomorrow), style = Df.type.bodyStrong, color = Df.colors.ink)
        if (kindPicker && vm.prefs.value.dayTypesOn) vm.kind(vm.kindOn(tomorrow))?.let { k ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.wrap_what_kind), style = Df.type.body, color = Df.colors.ink, modifier = Modifier.weight(1f))
                KindChip(k) { vm.uiSheet = com.dinam.app.ui.nav.UiSheet.Kind(tomorrow.toString()) }
            }
        }
        if (first != null) Text("${first.icon} " + stringResource(R.string.wrap_first, first.name, fmtMinute(first.usualTime)),
            style = Df.type.body, color = Df.colors.ink,
            modifier = Modifier.padding(top = 6.dp))
        ts.forEach { Text("📝 ${it.title}", style = Df.type.body, color = Df.colors.ink, modifier = Modifier.padding(top = 6.dp)) }
        if (first == null && ts.isEmpty()) Text(stringResource(R.string.run_nothing_planned), style = Df.type.body, color = Df.colors.mut)
    }
}
