package com.dinam.app.ui.screens

import com.dinam.app.ui.nav.Route

import kotlinx.coroutines.launch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*

/**
 * The evening wrap-up (RELEASE_1.1.0 §9): today's score and water; still open (habits to tick, tasks with Tomorrow
 * and Done, routines not run); tomorrow (kind, first routine, tasks); top 3 for tomorrow; Done for today.
 */
@Composable
fun WrapUpScreen(vm: Vm) {
    val today = vm.appDate(); val tomorrow = today.plusDays(1)
    val sc = vm.scoreOn(today); val w = vm.water(); val ml = vm.habitValue(WATER_ID, today)
    val hs = vm.habitsOn(today).filter { !vm.habitDone(it, today) }
    val (o, t) = vm.tasksToday(); val ts = o + t
    val rs = vm.routinesOn(today).filter { !vm.routineDone(it.id, today) && it.mkey != "sleep" }
    val n = hs.size + ts.size + rs.size
    var plan by remember { mutableStateOf(listOf("", "", "")) }
    val moved = stringResource(R.string.wrap_moved); val doneMsg = stringResource(R.string.task_done_toast); val wrapped = stringResource(R.string.wrap_wrapped)
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = Space.gutter, end = Space.gutter, bottom = 110.dp)) {
            item { DfTopBar(stringResource(R.string.wrap_title), Modifier.padding(start = 0.dp), onBack = { vm.nav.back() }) }
            item {
                DfCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(sc.pct?.let { "$it%" } ?: "—", style = Df.type.display, color = Df.colors.ink); Spacer(Modifier.width(Space.s))
                        Text(stringResource(R.string.wrap_x_of_y, sc.full, sc.items), style = Df.type.caption, color = Df.colors.mut,
                            modifier = Modifier.weight(1f))
                        vm.kind(vm.kindOn(today))?.let { DfPill("${it.icon} ${it.name}") }
                    }
                    if (w != null) Text("💧 " + stringResource(R.string.pr_water_of, fmtMl(ml), fmtMl(w.goal)), style = Df.type.caption, color = Df.colors.mut,
                        modifier = Modifier.padding(top = Space.xs))
                }
            }
            item { SecHead(stringResource(R.string.wrap_still_open), trailing = "$n") }
            item {
                if (n == 0) DfCard { Text("🎉 " + stringResource(R.string.wrap_nothing_left), style = Df.type.bodyStrong, color = Df.colors.ink) }
                else ListCard {
                    hs.forEachIndexed { i, h -> HabitRow(vm, h, today, divider = i < hs.lastIndex || ts.isNotEmpty() || rs.isNotEmpty()) }
                    ts.forEachIndexed { i, x ->
                        val its = vm.itemsOf(x.id); val list = x.kind == TaskKind.Checklist && its.isNotEmpty()
                        DfListRow(x.title,
                            subtitle = when {
                                x in o -> stringResource(R.string.task_overdue)
                                x.repeat != Repeat.None -> stringResource(R.string.wrap_repeats)
                                else -> null
                            },
                            leading = { Emoji("📝") }, divider = i < ts.lastIndex || rs.isNotEmpty(), trailing = {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.xs)) {
                                    if (x.repeat == Repeat.None) DfButton(stringResource(R.string.plan_tomorrow),
                                        { vm.undoable(moved) { TaskRepo.moveToTomorrow(x.id) } }, kind = DfButtonKind.Secondary)
                                    if (list) ChecklistRing(its.count { it.done }, its.size, stringResource(R.string.task_ring_desc,
                                        x.title, its.count { it.done }, its.size)) {
                                        vm.uiSheet = com.dinam.app.ui.nav.UiSheet.TaskView(x.id, false) }
                                    else DfButton(stringResource(R.string.run_done), { vm.undoable(doneMsg) { TaskRepo.complete(listOf(x.id)) } })
                                }
                            })
                    }
                    rs.forEachIndexed { i, r -> DfListRow(r.name, subtitle = stringResource(R.string.wrap_not_run),
                        leading = { Emoji(r.icon) }, divider = i < rs.lastIndex) }
                }
            }
            item { SecHead(stringResource(R.string.wrap_tomorrow, fmtLongDate(tomorrow))) }
            item { TomorrowCard(vm, tomorrow, kindPicker = true) }
            item {
                DfCard(Modifier.padding(top = Space.m)) {
                    Text(stringResource(R.string.wrap_top3), style = Df.type.bodyStrong, color = Df.colors.ink)
                    plan.forEachIndexed { i, s -> DfTextField(stringResource(R.string.run_priority_n, i + 1), s,
                        { v -> plan = plan.toMutableList().also { it[i] = v } }, Modifier.padding(top = Space.s)) }
                    Text(stringResource(R.string.wrap_top3_note), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
                }
            }
        }
        // once: a quick second tap saved tomorrow's top 3 twice and closed a second page (TC-WRP-013)
        var finished by remember { mutableStateOf(false) }
        val scope = androidx.compose.runtime.rememberCoroutineScope()
        DfButton(stringResource(R.string.wrap_done_today), {
            if (finished) return@DfButton
            finished = true
            val lines = plan
            vm.act { TaskRepo.saveTomorrowPlan(lines); DayRepo.wrapUp(today.toString()) }; vm.say(wrapped)
            // the page stays a moment, so a quick second tap lands on this button (ignored), not on what's under it
            // (the runner's Good night, the tab bar)
            scope.launch { kotlinx.coroutines.delay(350); vm.nav.close(Route.WrapUp) }
        }, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Df.colors.bg).padding(Space.l))
    }
}
