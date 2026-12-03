package com.dayflow.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayflow.app.*
import com.dayflow.app.R
import com.dayflow.app.data.*
import com.dayflow.app.rules.*
import com.dayflow.app.ui.*
import com.dayflow.app.ui.design.*
import com.dayflow.app.ui.nav.Route
import com.dayflow.app.ui.nav.UiSheet
import java.time.LocalDate

/** Today (RELEASE_1.1.0 §3), top to bottom as in prototype 6. */
@Composable
fun TodayScreen(vm: Vm) {
    val date = vm.appDate(); val p = vm.prefs.value
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.xl)) {
        item { Header(vm, date) }
        item { KindLine(vm, date) }
        item { WrapCard(vm, date) }
        item { UpNext(vm, date) }
        item { WaterCard(vm) }
        if (p.sleeping) item { SleepingLine(vm) }
        item { MedicineDue(vm) }
        item { Habits(vm, date) }
        item { TasksToday(vm) }
    }
}

@Composable
private fun Header(vm: Vm, date: LocalDate) {
    val p = vm.prefs.value; val m = vm.minute
    val greet = stringResource(when { m < NOON && m >= 240 -> R.string.today_morning; m in NOON..1019 -> R.string.today_afternoon
        m in 1020..1259 -> R.string.today_evening; else -> R.string.today_night })
    Column(Modifier.fillMaxWidth().padding(top = Space.s)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(fmtLongDate(date), style = Df.type.label, color = Df.colors.mut, modifier = Modifier.weight(1f))
            if (p.dayTypesOn) vm.kind(vm.kindOn(date))?.let { k -> KindChip(k, onClick = { vm.uiSheet = UiSheet.Kind(date.toString()) }) }
            DfIconButton(Icons.Filled.Settings, stringResource(R.string.settings_open), { vm.nav.open(Route.Settings) }, tint = Df.colors.mut)
        }
        Text(if (p.name.isBlank()) greet else stringResource(R.string.today_greeting_name, greet, p.name), style = Df.type.headline,
            color = Df.colors.ink, modifier = Modifier.semantics { heading() })
        DayArc(vm, date)
    }
}

@Composable
fun KindChip(k: DayKind, onClick: (() -> Unit)?) {
    val c = Df.colors; val label = stringResource(R.string.kind_day, k.name)
    Row(Modifier.heightIn(min = Size.touch).clip(RoundedCornerShape(Radius.pill))
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
        // TalkBack: "Office day" (an empty description here used to make the chip silent)
        .semantics(mergeDescendants = true) { contentDescription = label }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.clip(RoundedCornerShape(Radius.pill)).background(c.surf2).padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("${k.icon} ${k.name}", style = Df.type.label, color = c.ink, modifier = Modifier.clearAndSetSemantics { })
            if (onClick != null) Icon(Icons.Filled.KeyboardArrowDown, null, tint = c.mut, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * The day arc: a curve from the wake-up to the sleep time, the sun at now, today's routines as markers (✓ when
 * done; outlined in their colour, thicker for the next one) and "x of y done today" in the middle.
 */
@Composable
private fun DayArc(vm: Vm, date: LocalDate) {
    val p = vm.prefs.value; val c = Df.colors
    val wake = p.wakeMin; val sleep = p.sleepMin.let { if (it <= wake) it + 1440 else it }
    val now = vm.minute.let { if (it < ROUTINE_DAY_ENDS_AT_HOUR * 60) it + 1440 else it }
    val tOf = { m: Int -> ((m - wake).toFloat() / (sleep - wake)).coerceIn(0f, 1f) }
    val routines = vm.routinesOn(date); val next = vm.upNext(); val sc = vm.scoreOn(date)
    // the prototype's curve: P0 (20,100), P1 (160,-20), P2 (300,100) in a 320 × 92 box starting at y = 32
    fun bez(t: Float): Pair<Float, Float> {
        val u = 1 - t
        return (u * u * 20 + 2 * u * t * 160 + t * t * 300) to (u * u * 100 + 2 * u * t * -20 + t * t * 100)
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current
    val wakeS = fmtMinute(wake); val sleepS = fmtMinute(sleep); val nowS = fmtMinute(vm.minute)
    val desc = stringResource(R.string.arc_desc, wakeS, sleepS, nowS, sc.full, sc.items)
    Box(Modifier.fillMaxWidth().aspectRatio(320f / 100f).onSizeChanged { size = it }) {
        val sx = size.width / 320f; val sy = size.height / 100f
        fun pt(x: Float, y: Float) = Offset(x * sx, (y - 30) * sy)
        val t = tOf(now); val night = now >= sleep || now < wake
        Canvas(Modifier.matchParentSize().semantics { contentDescription = desc }) {
            val full = Path().apply { moveTo(pt(20f, 100f).x, pt(20f, 100f).y); quadraticTo(pt(160f, -20f).x, pt(160f, -20f).y, pt(300f,
                100f).x, pt(300f, 100f).y) }
            drawPath(full, c.arcFuture, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 7.dp.toPx()))))
            if (t > 0f) {
                val (ex, ey) = bez(t); val c1 = pt(20 + t * 140, 100 - t * 120)
                val done = Path().apply { moveTo(pt(20f, 100f).x, pt(20f, 100f).y); quadraticTo(c1.x, c1.y, pt(ex, ey).x, pt(ex, ey).y) }
                drawPath(done, c.acc, style = Stroke(5.dp.toPx(), cap = StrokeCap.Round))
            }
            if (!night) { val (x, y) = bez(t); drawCircle(c.acc.copy(alpha = .25f), 11.dp.toPx(), pt(x, y)); drawCircle(c.acc, 7.dp.toPx(), pt(x, y)) }
        }
        if (size.width > 0) {
            routines.forEach { r ->
                val (x, y) = bez(tOf(r.usualTime ?: wake)); val o = pt(x, y); val done = vm.routineDone(r.id, date)
                val col = runCatching { col(r.color) }.getOrDefault(c.acc)
                val label = if (done) stringResource(R.string.arc_marker_done, r.name) else stringResource(R.string.arc_marker_at, r.name,
                    fmtMinute(r.usualTime))
                // 48 dp to tap; the dot inside stays 28 dp
                val d = Size.touch; val half = with(density) { (d / 2).toPx() }
                Box(Modifier.offset(with(density) { (o.x - half).toDp() }, with(density) { (o.y - half).toDp() }).size(d)
                    .clip(CircleShape).clickable(role = Role.Button) { vm.startRoutine(r.id) }.semantics { contentDescription = label },
                    contentAlignment = Alignment.Center) {
                    Box(Modifier.size(28.dp).clip(CircleShape)
                        .background(if (done) c.done else androidx.compose.ui.graphics.lerp(c.surf, col, .22f))
                        .border(if (done) 0.dp else if (next?.id == r.id) 3.dp else 1.5.dp, col, CircleShape),
                        contentAlignment = Alignment.Center) {
                        // a fixed size: the circle doesn't grow with the text size (TalkBack reads the label instead)
                        val fs = with(density) { 13.dp.toSp() }
                        Text(if (done) "✓" else r.icon, style = androidx.compose.ui.text.TextStyle(fontSize = fs, lineHeight = fs),
                            color = if (done) androidx.compose.ui.graphics.Color.White else c.ink)
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(if (sc.items > 0) stringResource(R.string.arc_x_of_y, sc.full, sc.items) else "—",
                    style = Df.type.title.copy(fontSize = 22.sp), color = c.ink)
                Text(stringResource(R.string.arc_done_today), style = Df.type.caption, color = c.mut)
            }
        }
    }
    Row(Modifier.fillMaxWidth()) {
        Text(wakeS, style = Df.type.caption.copy(fontSize = 12.sp), color = c.mut, modifier = Modifier.weight(1f))
        Text(sleepS, style = Df.type.caption.copy(fontSize = 12.sp), color = c.mut)
    }
}

/** "Holiday day. Paused: Before office, Back home. Streaks are kept." — only when today isn't the usual kind. */
@Composable
private fun KindLine(vm: Vm, date: LocalDate) {
    val k = vm.kindOn(date) ?: return; val us = vm.usualKind(date)
    if (k == us) return
    val kd = vm.kind(k) ?: return; val pz = vm.pausedOn(date)
    DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji(kd.icon); Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.kind_day, kd.name), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(if (pz.isEmpty()) stringResource(R.string.kind_all_on) else stringResource(R.string.kind_paused_list, pz.joinToString(", ")),
                    style = Df.type.caption, color = Df.colors.mut)
            }
            vm.kind(us)?.let { u -> DfTextButton(stringResource(R.string.kind_back_to, u.name), { vm.act { DayRepo.setKind(date, 1, u.id) } }) }
        }
    }
}

/** From the wrap-up time (1 h before sleep unless set) until wrapped up. */
@Composable
private fun WrapCard(vm: Vm, date: LocalDate) {
    val p = vm.prefs.value
    val at = p.wrapUpMin
    val now = vm.minute.let { if (it < ROUTINE_DAY_ENDS_AT_HOUR * 60) it + 1440 else it }
    if (!p.wrapUpOn || p.wrappedOn == date.toString() || now < at) return
    val left = vm.leftToday(date)
    DfCard(Modifier.padding(top = Space.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji("🌙"); Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.wrap_title), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(if (left > 0) pluralStringResource(R.plurals.wrap_left, left, left) else stringResource(R.string.wrap_all_done),
                    style = Df.type.caption, color = Df.colors.mut)
            }
            DfButton(stringResource(R.string.wrap_button), { vm.nav.open(Route.WrapUp) }, kind = DfButtonKind.Secondary)
        }
    }
}

/** Habits, tasks and routines still open today (the wrap-up's count). */
fun Vm.leftToday(date: LocalDate): Int {
    val (o, t) = tasksToday()
    return habitsOn(date).count { !habitDone(it, date) } + o.size + t.size +
        routinesOn(date).count { !routineDone(it.id, date) && it.mkey != "sleep" }
}

@Composable
private fun UpNext(vm: Vm, date: LocalDate) {
    val nx = vm.upNext()
    if (nx == null) {
        if (vm.routinesOn(date).isNotEmpty()) DfCard(Modifier.padding(top = Space.m)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Emoji("✨", 28); Text(stringResource(R.string.up_all_done), style = Df.type.bodyStrong, color = Df.colors.ink)
            }
        }
        return
    }
    val a = vm.active.value; val running = a?.momentId == nx.id
    val its = vm.stepsOf(nx.id); val ck = if (running) uncsv(a.checked) else emptyList(); val sk = if (running) uncsv(a.skipped) else emptyList()
    val steps = its.map { Step(it.id, it.minutes, it.id in ck, it.id in sk) }
    val total = totalMinutes(steps)
    val line = if (running) stringResource(R.string.up_progress, ck.size,
        its.size) + (if (total != null) stringResource(R.string.up_left_min, minutesLeft(steps)) else "")
        else pluralStringResource(R.plurals.up_things, its.size, its.size) + (if (total != null) stringResource(R.string.up_about_min, total) else "")
    val ready = nx.readyBy?.let { stringResource(R.string.up_ready_by, fmtMinute(it)) } ?: ""
    DfCard(Modifier.padding(top = Space.m)) {
        Text(if (running) stringResource(R.string.up_running) else stringResource(R.string.up_next_at, fmtMinute(nx.usualTime)),
            style = Df.type.label, color = Df.colors.accText)
        Row(Modifier.padding(top = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            Emoji(nx.icon, 24); Spacer(Modifier.width(Space.s))
            Text(nx.name, style = Df.type.title, color = Df.colors.ink, modifier = Modifier.weight(1f))
            DfButton(stringResource(if (running) R.string.up_continue else R.string.up_start), { vm.startRoutine(nx.id) })
        }
        Text(line + ready, style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun WaterCard(vm: Vm) {
    val w = vm.water() ?: return
    val ml = vm.habitValue(WATER_ID, vm.appDate()); val glass = vm.prefs.value.glassMl
    DfCard(Modifier.padding(top = Space.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji("💧"); Spacer(Modifier.width(Space.s))
            Text(stringResource(R.string.water), style = Df.type.bodyStrong, color = Df.colors.ink, modifier = Modifier.weight(1f))
            Text(fmtMl(ml), style = Df.type.title, color = Df.colors.water); Spacer(Modifier.width(Space.xs))
            Text(stringResource(R.string.water_of, fmtMl(w.goal)), style = Df.type.caption, color = Df.colors.mut)
        }
        Row(Modifier.padding(top = Space.s), verticalAlignment = Alignment.CenterVertically) {
            DfBar(ml.toFloat() / maxOf(1, w.goal), Df.colors.water, Modifier.weight(1f))
            DfIconButton(minusIcon(), stringResource(R.string.water_remove, fmtMl(glass)), { vm.act { WaterRepo.addGlasses(-1) } }, tint = Df.colors.mut)
            val addLabel = stringResource(R.string.water_add, fmtMl(glass))
            DfButton(fmtMl(glass), { vm.act { WaterRepo.addGlasses(1) } }, icon = Icons.Filled.Add,
                modifier = Modifier.clearAndSetSemantics { contentDescription = addLabel; role = Role.Button
                    onClick(addLabel) { vm.act { WaterRepo.addGlasses(1) }; true } })
        }
        DfTextButton(stringResource(R.string.water_other), { vm.uiSheet = UiSheet.WaterAmount }, color = Df.colors.accText)
    }
}

@Composable
private fun SleepingLine(vm: Vm) {
    val p = vm.prefs.value
    DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji("🌙"); Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.sleeping_since, fmtMinute(minuteOfDay(p.sleepStart))), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(stringResource(R.string.sleeping_quiet), style = Df.type.caption, color = Df.colors.mut)
            }
            vm.routines.value.find { it.mkey == "wake" }?.let { w ->
                DfButton(stringResource(R.string.i_woke_up), { vm.startRoutine(w.id) }, kind = DfButtonKind.Secondary)
            }
        }
    }
}

@Composable
private fun MedicineDue(vm: Vm) {
    if (vm.meds.value.none { it.enabled }) return
    val due = vm.medsDueSoon()
    SecHead(stringResource(R.string.medicine), stringResource(R.string.manage),
        { vm.nav.open(Route.SettingsPage(com.dayflow.app.ui.nav.SettingsSection.Medicine)) })
    val takenMsg = stringResource(R.string.med_taken_toast, "%s")
    ListCard {
        if (due.isEmpty()) Text(stringResource(R.string.med_none_due), style = Df.type.body, color = Df.colors.mut,
            modifier = Modifier.padding(vertical = Space.m))
        due.forEachIndexed { i, (m, t) ->
            DfListRow(m.name, subtitle = listOf(m.dose, fmtMinute(tmin(t))).filter { it.isNotBlank() }.joinToString(", "), divider = i < due.lastIndex,
                leading = { Emoji("💊") }, trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                        DfButton(stringResource(R.string.med_snooze), { vm.act { MedicineRepo.snooze(MedicineRepo.medNotifKey(m.id, today(),
                            t), m.snoozeMin) } },
                            kind = DfButtonKind.Secondary)
                        DfButton(stringResource(R.string.med_taken), { vm.act { MedicineRepo.markTaken(m.id, t) }; vm.say(takenMsg.format(m.name)) })
                    }
                })
        }
    }
}

@Composable
private fun Habits(vm: Vm, date: LocalDate) {
    val hs = vm.habitsOn(date)
    val paused = vm.habits.value.filter { it.id != WATER_ID && it !in hs && onDays(it.days, dowOf(date)) }
    SecHead(stringResource(R.string.habits), stringResource(R.string.add_habit), { vm.uiSheet = UiSheet.Habit(null) })
    if (hs.isEmpty()) DfCard { Text(stringResource(if (paused.isEmpty()) R.string.habits_none else R.string.habits_none_paused),
        style = Df.type.body, color = Df.colors.mut) }
    else ListCard { hs.forEachIndexed { i, h -> HabitRow(vm, h, date, divider = i < hs.lastIndex) } }
    if (paused.isNotEmpty()) Text(stringResource(R.string.habits_paused_today, paused.joinToString(", ") { it.name }),
        style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s, start = 2.dp))
}

@Composable
private fun TasksToday(vm: Vm) {
    val (overdue, today) = vm.tasksToday(); val list = (overdue + today).take(6)
    SecHead(stringResource(R.string.tasks), stringResource(R.string.see_all), { vm.nav.selectTab(Route.Tab.Plan) })
    if (list.isEmpty()) DfCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.tasks_none), style = Df.type.bodyStrong, color = Df.colors.ink)
            Text(stringResource(R.string.tasks_none_sub), style = Df.type.caption, color = Df.colors.mut, textAlign = TextAlign.Center)
        }
    } else ListCard { list.forEachIndexed { i, t -> TaskRow(vm, t, fromPlan = false, divider = i < list.lastIndex) } }
}
