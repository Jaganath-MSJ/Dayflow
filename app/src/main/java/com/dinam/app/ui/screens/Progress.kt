package com.dinam.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*
import com.dinam.app.ui.icons.ChevronLeft
import com.dinam.app.ui.icons.ChevronRight
import com.dinam.app.ui.nav.Route
import com.dinam.app.ui.nav.UiSheet
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private enum class View { Day, Week, Month }

/** The first day there is anything recorded (Progress › Day goes back to it). */
/** The earliest day to show: the first with any history, and always at least yesterday so Fix yesterday is reachable
 *  even when nothing was logged yesterday. */
private fun Vm.firstDay(today: LocalDate): LocalDate =
    (firstDay.value?.let { LocalDate.parse(it) } ?: today)   // from the database, not the loaded window
        .coerceAtMost(today.minusDays(1))

/** Progress (RELEASE_1.1.0 §7): Day (today and every past day, Fix yesterday), Week, Month, sleep and work, habits. */
@Composable
fun ProgressScreen(vm: Vm) {
    val today = vm.appDate()
    var view by rememberSaveable { mutableStateOf(View.Day) }
    var back by rememberSaveable { mutableIntStateOf(0) }   // Day: days back from today
    var wkBack by rememberSaveable { mutableIntStateOf(0) }
    var moBack by rememberSaveable { mutableIntStateOf(0) }
    val first = vm.firstDay(today)
    val openDay = { d: LocalDate -> back = (today.toEpochDay() - d.toEpochDay()).toInt(); view = View.Day }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = Space.xl)) {
        item {
            Text(stringResource(R.string.tab_progress), style = Df.type.headline, color = Df.colors.ink,
                modifier = Modifier.padding(top = Space.m, bottom = Space.s).semantics { heading() })
            DfSegmented(listOf(View.Day to stringResource(R.string.pr_day), View.Week to stringResource(R.string.pr_week),
                View.Month to stringResource(R.string.pr_month)),
                view, { view = it })
        }
        when (view) {
            View.Day -> item { DayView(vm, today.minusDays(back.toLong()), today, first,
                { back = (back + 1).coerceAtMost((today.toEpochDay() - first.toEpochDay()).toInt()) }, { back = (back - 1).coerceAtLeast(0) }) }
            View.Week -> item { WeekView(vm, today, wkBack, { wkBack++ }, { wkBack = (wkBack - 1).coerceAtLeast(0) }, openDay) }
            View.Month -> item { MonthView(vm, today, moBack, { moBack++ }, { moBack = (moBack - 1).coerceAtLeast(0) }, openDay) }
        }
        item { HabitsList(vm) }
    }
}

@Composable
private fun NavRow(title: String, canBack: Boolean, canForward: Boolean, onBack: () -> Unit, onForward: () -> Unit) {
    Row(Modifier.padding(top = Space.m, bottom = Space.xs), verticalAlignment = Alignment.CenterVertically) {
        DfIconButton(androidx.compose.material.icons.Icons.Filled.ChevronLeft, stringResource(R.string.pr_earlier),
            { if (canBack) onBack() }, tint = if (canBack) Df.colors.ink else Df.colors.line)
        Text(title, style = Df.type.bodyStrong, color = Df.colors.ink, modifier = Modifier.weight(1f), textAlign = TextAlign.Center)
        DfIconButton(androidx.compose.material.icons.Icons.Filled.ChevronRight, stringResource(R.string.pr_later),
            { if (canForward) onForward() }, tint = if (canForward) Df.colors.ink else Df.colors.line)
    }
}

@Composable
private fun DayView(vm: Vm, d: LocalDate, today: LocalDate, first: LocalDate, earlier: () -> Unit, later: () -> Unit) {
    LaunchedEffect(d) { vm.needHistoryFrom(d) }   // older than the loaded window: load it
    val isToday = d == today
    val label = when (d) { today -> stringResource(R.string.pr_today_x,
        fmtLongDate(d)); today.minusDays(1) -> stringResource(R.string.pr_yesterday_x, fmtLongDate(d)); else -> fmtLongDate(d) }
    NavRow(label, d.isAfter(first), !isToday, earlier, later)
    if (d == first && !isToday) Text(stringResource(R.string.pr_started), style = Df.type.caption, color = Df.colors.mut,
        modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
    val sc = vm.scoreOn(d); val hs = vm.habitsOn(d); val rs = vm.routinesOn(d); val w = vm.habitsAt(d).find { it.id == WATER_ID }   // that day's goal
    val ml = vm.habitValue(WATER_ID, d)
    val hd = hs.count { vm.habitDone(it, d) }; val rd = rs.count { vm.routineDone(it.id, d) }
    val tasksTotal = sc.items - (if (w != null) 1 else 0) - hs.size - rs.size
    val td = vm.doneByDay[d.toString()].orEmpty().size
    val k = vm.kind(vm.kindOn(d)); val edited = vm.edits.value.any { it.date == d.toString() }
    val canEdit = canEditDay(d, com.dinam.app.nowLocal())
    DfCard {
        val extras: @Composable () -> Unit = {
            if (k != null) DfPill("${k.icon} ${k.name}")
            if (edited) DfPill(stringResource(R.string.pr_edited))
            if (canEdit) DfButton(stringResource(R.string.edit), { vm.uiSheet = UiSheet.FixYesterday }, kind = DfButtonKind.Secondary, icon = Icons.Filled.Edit)
        }
        // at large font sizes the score keeps its own line and the pills and Edit wrap below it: in one row "5 of 5
        // done" was squeezed to a letter per line and Edit cut to "E d" (TC-A11Y-007)
        val big = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        Row(verticalAlignment = Alignment.CenterVertically) {
            // a day with nothing planned shows "—"; TalkBack says what it means (TC-A11Y-012)
            val noScore = stringResource(R.string.pr_no_score)
            Text(sc.pct?.let { "$it%" } ?: "—", style = Df.type.display, color = Df.colors.ink,
                modifier = if (sc.pct == null) Modifier.semantics { contentDescription = noScore } else Modifier)
            Spacer(Modifier.width(Space.s))
            Text(stringResource(R.string.pr_x_of_y_done, sc.full, sc.items), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.weight(1f))
            if (!big) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) { extras() }
        }
        if (big) androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(top = Space.s),
            horizontalArrangement = Arrangement.spacedBy(Space.xs), verticalArrangement = Arrangement.spacedBy(Space.xs)) { extras() }
        val goal = w?.goal ?: DEFAULT_WATER_GOAL_ML
        BarChart(listOf(
            Bar(ml.toFloat() / goal, stringResource(R.string.water), "${litres(ml)}/${litres(goal)} L",
                desc = stringResource(R.string.pr_bar_water, fmtMl(ml), fmtMl(goal))),
            Bar(if (hs.isEmpty()) 0f else hd.toFloat() / hs.size, stringResource(R.string.habits), if (hs.isEmpty()) "—" else "$hd/${hs.size}"),
            Bar(if (rs.isEmpty()) 0f else rd.toFloat() / rs.size, stringResource(R.string.tab_routines), if (rs.isEmpty()) "—" else "$rd/${rs.size}"),
            Bar(if (tasksTotal <= 0) 0f else td.toFloat() / tasksTotal, stringResource(R.string.tasks), if (tasksTotal <= 0) "—" else "$td/$tasksTotal"),
        ), 1f, Df.colors.acc, Modifier.padding(top = Space.m), height = 120)
        Text(when { isToday -> ""; canEdit -> stringResource(R.string.pr_can_fix); else -> stringResource(R.string.pr_view_only) },
            style = Df.type.caption, color = Df.colors.mut)
    }
    SleepWorkDay(vm, d)
    MedicineDay(vm, d, isToday)
    if (isToday) {
        val (o, t) = vm.tasksToday()
        val left = rs.filter { !vm.routineDone(it.id, d) }.map { it.icon to it.name to fmtMinute(it.usualTime) } +
            (o + t).map { "📝" to it.title to "" }
        SecHead(stringResource(R.string.pr_still_to_do))
        ListCard {
            if (left.isEmpty()) DfListRow(stringResource(R.string.pr_everything_done), divider = false)
            left.forEachIndexed { i, (a, time) -> DfListRow(a.second, leading = { Emoji(a.first) }, divider = i < left.lastIndex,
                trailing = { Text(time, style = Df.type.caption, color = Df.colors.mut) }) }
        }
        Text(stringResource(R.string.pr_tap_earlier), style = Df.type.caption, color = Df.colors.mut,
            modifier = Modifier.fillMaxWidth().padding(top = Space.m), textAlign = TextAlign.Center)
    } else {
        val missed = buildList {
            if (w != null && ml < w.goal) add(Triple("💧", stringResource(R.string.water), stringResource(R.string.pr_water_of, fmtMl(ml), fmtMl(w.goal))))
            hs.filter { !vm.habitDone(it, d) }.forEach { add(Triple(it.icon, it.name, stringResource(R.string.pr_habit))) }
            rs.filter { !vm.routineDone(it.id, d) }.forEach { add(Triple(it.icon, it.name, fmtMinute(it.usualTime))) }
        }
        SecHead(stringResource(R.string.pr_missed), trailing = "${missed.size}")
        ListCard {
            if (missed.isEmpty()) DfListRow(stringResource(R.string.pr_nothing_missed), leading = { Emoji("🎉") }, divider = false)
            missed.forEachIndexed { i, (e, n, s) -> DfListRow(n, subtitle = s, leading = { Emoji(e) }, divider = i < missed.lastIndex) }
        }
        val pz = vm.pausedOn(d)
        if (pz.isNotEmpty() && k != null) Text(stringResource(R.string.pr_paused_on, k.name.lowercase(), pz.joinToString(", ")), style = Df.type.caption,
            color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
    }
}

@Composable
private fun SleepWorkDay(vm: Vm, d: LocalDate) {
    if (!vm.prefs.value.trackSleepWork) return
    val sleep = vm.sleepTracked(); val work = vm.workTracked(); if (!sleep && !work) return
    val n = vm.nightEnding(d); val w = vm.workOn(d)
    SecHead(stringResource(R.string.pr_sleep_work), trailing = stringResource(R.string.pr_from_routines))
    ListCard {
        if (sleep) DfListRow(stringResource(R.string.pr_sleep),
            subtitle = n?.let { "${fmtMinute(it.bed)} – ${fmtMinute(it.wake)}" } ?: stringResource(R.string.pr_not_tracked),
            leading = { Emoji("😴") }, divider = work, trailing = { Text(fmtHm(n?.minutes), style = Df.type.bodyStrong, color = Df.colors.night) })
        if (work) DfListRow(stringResource(R.string.pr_work),
            subtitle = w?.let { "${fmtMinute(it.start)} – ${fmtMinute(it.end)}" } ?: stringResource(R.string.pr_no_work),
            leading = { Emoji("💼") }, divider = false, trailing = { Text(fmtHm(w?.minutes), style = Df.type.bodyStrong, color = Df.colors.accText) })
    }
}

/** Medicine doses that day: Taken, Missed, Due or Later. View only; not in the score. */
@Composable
private fun MedicineDay(vm: Vm, d: LocalDate, isToday: Boolean) {
    val doses = vm.meds.value.filter { it.enabled }.flatMap { m -> vm.timesOf(m.id).map { m to it } }.sortedBy { tmin(it.second) }
    if (doses.isEmpty()) return
    SecHead(stringResource(R.string.medicine), trailing = stringResource(R.string.pr_not_counted))
    ListCard {
        doses.forEachIndexed { i, (m, t) ->
            val taken = vm.medLogIndex[d.toString() to MedicineRepo.doseKey(m.id, t)]?.takenAt != null
            val at = tmin(t) ?: 0
            val (s, c) = when {
                taken -> R.string.med_taken to Df.colors.done
                isToday && at > vm.minute -> R.string.pr_med_later to Df.colors.mut
                isToday && vm.minute - at <= 60 -> R.string.pr_due to Df.colors.mut
                else -> R.string.pr_missed_med to Df.colors.alert
            }
            DfListRow(m.name, subtitle = fmtMinute(at), leading = { Emoji("💊") }, divider = i < doses.lastIndex,
                trailing = { Text(stringResource(s), style = Df.type.label, color = c) })
        }
    }
}

@Composable
private fun WeekView(vm: Vm, today: LocalDate, wkBack: Int, earlier: () -> Unit, later: () -> Unit, openDay: (LocalDate) -> Unit) {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(wkBack.toLong())
    LaunchedEffect(monday) { vm.needHistoryFrom(monday) }
    val days = (0..6).map { monday.plusDays(it.toLong()) }; val past = days.filter { !it.isAfter(today) }
    val cur = days.map { if (it.isAfter(today)) null else vm.scoreOn(it).pct }
    val last = days.map { vm.scoreOn(it.minusWeeks(1)).pct }
    val avg = cur.filterNotNull().takeIf { it.isNotEmpty() }?.average()?.toInt()
    val loc = locale(); val dm = DateTimeFormatter.ofPattern("d MMM", loc); val ew = DateTimeFormatter.ofPattern("EEE", loc)
    NavRow("${monday.format(dm)} – ${days.last().format(dm)}", true, wkBack > 0, earlier, later)
    DfCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(avg?.let { "$it%" } ?: "—", style = Df.type.display, color = Df.colors.ink); Spacer(Modifier.width(Space.s))
            Text(stringResource(R.string.pr_week_done), style = Df.type.caption, color = Df.colors.mut)
        }
        BarChart(days.mapIndexed { i, d -> Bar((cur[i] ?: 0).toFloat(), d.format(ew), cur[i]?.toString(), back = (last[i] ?: 0).toFloat(),
            desc = stringResource(R.string.pr_open_day, fmtLongDate(d), cur[i]?.let { "$it%" } ?: "—")) },
            100f, Df.colors.acc, Modifier.padding(top = Space.m), onTap = { i -> if (!days[i].isAfter(today)) openDay(days[i]) })
        Text(stringResource(R.string.pr_tap_day), style = Df.type.caption, color = Df.colors.mut)
        Text(stringResource(R.string.pr_legend), style = Df.type.caption, color = Df.colors.mut)
    }
    // each day against the goal it had (plan history), not today's
    val goals = past.map { d -> vm.habitsAt(d).find { it.id == WATER_ID }?.goal ?: DEFAULT_WATER_GOAL_ML }
    val goal = vm.water()?.goal ?: DEFAULT_WATER_GOAL_ML   // the chart's goal line: today's goal
    val water = past.map { vm.habitValue(WATER_ID, it) }
    DfCard(Modifier.padding(top = Space.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji("💧"); Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.water), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(pluralStringResource(R.plurals.pr_goal_met, past.size, water.indices.count { water[it] >= goals[it] }, past.size),
                    style = Df.type.caption, color = Df.colors.mut)
            }
            Text((if (water.isEmpty()) "—" else litres(water.average().toInt()) + " L"), style = Df.type.title, color = Df.colors.water)
            Text(" " + stringResource(R.string.pr_a_day), style = Df.type.caption, color = Df.colors.mut)
        }
        BarChart(days.mapIndexed { i, d -> Bar(water.getOrNull(i)?.toFloat() ?: 0f, d.format(ew)) }, goal.toFloat(), Df.colors.water,
            Modifier.padding(top = Space.s), height = 80, line = goal.toFloat())
    }
    SleepWorkSummary(vm, days.map { if (it.isAfter(today)) null else vm.nightEnding(it) }, days.map { if (it.isAfter(today)) null else vm.workOn(it) },
        stringResource(R.string.pr_this_week))
}

@Composable
private fun MonthView(vm: Vm, today: LocalDate, moBack: Int, earlier: () -> Unit, later: () -> Unit, openDay: (LocalDate) -> Unit) {
    val first = today.withDayOfMonth(1).minusMonths(moBack.toLong())
    LaunchedEffect(first) { vm.needHistoryFrom(first) }
    val days = (0 until first.lengthOfMonth()).map { first.plusDays(it.toLong()) }
    val past = days.filter { !it.isAfter(today) }
    // a day with nothing planned ("—", e.g. before you started) has no score: it's left out of the average, as in Week
    // (F-DAT-04, 15 Dec 2026)
    val scores = past.map { vm.scoreOn(it).pct }
    val pct = scores.map { it ?: 0 }
    val scored = scores.filterNotNull()
    val avg = if (scored.isEmpty()) null else scored.average().toInt()
    NavRow(first.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale())), true, moBack > 0, earlier, later)
    DfCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(avg?.let { "$it%" } ?: "—", style = Df.type.display, color = Df.colors.ink); Spacer(Modifier.width(Space.s))
            Text(pluralStringResource(R.plurals.pr_month_avg, scored.size, scored.size), style = Df.type.caption, color = Df.colors.mut)
        }
        BarChart(days.mapIndexed { i, d -> Bar(pct.getOrNull(i)?.toFloat() ?: 0f, if (d.dayOfMonth in setOf(1, 8, 15, 22, 29)) "${d.dayOfMonth}" else "",
            desc = stringResource(R.string.pr_open_day, fmtLongDate(d), scores.getOrNull(i)?.let { "$it%" } ?: "—")) },
            100f, Df.colors.acc, Modifier.padding(top = Space.m), height = 120, line = avg?.toFloat(),
            lineLabel = avg?.let { stringResource(R.string.pr_avg_line, it) }, onTap = { i -> if (!days[i].isAfter(today)) openDay(days[i]) })
        Text(stringResource(R.string.pr_tap_chart), style = Df.type.caption, color = Df.colors.mut)
    }
    if (scored.isNotEmpty()) {
        val best = past.indices.filter { scores[it] != null }.maxBy { pct[it] }
        DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfListRow(stringResource(R.string.pr_best_day), subtitle = fmtLongDate(past[best]), divider = false, onClick = { openDay(past[best]) },
                trailing = { Text("${pct[best]}%", style = Df.type.title, color = Df.colors.ink) })
        }
    }
    SleepWorkSummary(vm, past.map { vm.nightEnding(it) }, past.map { vm.workOn(it) }, stringResource(R.string.pr_this_month))
}

@Composable
private fun SleepWorkSummary(vm: Vm, nights: List<Night?>, work: List<WorkDay?>, scope: String) {
    if (!vm.prefs.value.trackSleepWork) return
    val sleepOn = vm.sleepTracked(); val workOn = vm.workTracked(); if (!sleepOn && !workOn) return
    val st = sleepWorkStats(nights.filterIndexed { i, _ -> i < nights.size }, work)
    SecHead(stringResource(R.string.pr_sleep_work), trailing = stringResource(R.string.pr_from_routines))
    if (sleepOn) DfCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji("😴"); Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.pr_sleep), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(pluralStringResource(R.plurals.pr_nights_tracked, st.ofNights, st.nights, st.ofNights), style = Df.type.caption, color = Df.colors.mut)
            }
            Text(fmtHm(st.sleepAvg), style = Df.type.title, color = Df.colors.night)
        }
        if (st.sleepAvg != null) Text(stringResource(R.string.pr_bed_up, fmtMinute(st.bedAvg), fmtMinute(st.wakeAvg), fmtHm(st.shortest), fmtHm(st.longest)),
            style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.xs))
    }
    if (workOn) DfCard(Modifier.padding(top = if (sleepOn) Space.s else 0.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Emoji("💼"); Spacer(Modifier.width(Space.s))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.pr_work), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(pluralStringResource(R.plurals.pr_workdays, st.workDays, st.workDays), style = Df.type.caption, color = Df.colors.mut)
            }
            Text(fmtHm(st.workAvg), style = Df.type.title, color = Df.colors.accText)
        }
        if (st.workAvg != null) Text(stringResource(R.string.pr_in_out, fmtMinute(st.startAvg), fmtMinute(st.endAvg), st.workTotal / 60, scope),
            style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.xs))
    }
}

@Composable
private fun HabitsList(vm: Vm) {
    // its own section, apart from Day / Week / Month: every habit with its streak now, whatever is chosen above
    androidx.compose.material3.HorizontalDivider(Modifier.padding(top = Space.xl, bottom = Space.s), color = Df.colors.line)
    SecHead(stringResource(R.string.pr_all_habits), stringResource(R.string.add_habit), { vm.uiSheet = UiSheet.Habit(null) })
    Text(stringResource(R.string.pr_all_habits_note), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(bottom = Space.s))
    val hs = vm.habits.value.sortedWith(compareBy({ it.id != WATER_ID }, { it.sortOrder }))
    ListCard {
        hs.forEachIndexed { i, h ->
            DfListRow(if (h.id == WATER_ID) stringResource(R.string.water) else h.name, subtitle = stringResource(R.string.habit_streak, vm.streakOf(h)),
                leading = { Emoji(h.icon) }, divider = i < hs.lastIndex, onClick = { vm.nav.open(Route.HabitPage(h.id)) },
                trailing = { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.ChevronRight, null, tint = Df.colors.mut) })
        }
    }
}
