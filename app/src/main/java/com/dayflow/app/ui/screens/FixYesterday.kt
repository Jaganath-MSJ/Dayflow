package com.dayflow.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dayflow.app.R
import com.dayflow.app.data.*
import com.dayflow.app.fmtMl
import com.dayflow.app.rules.*
import com.dayflow.app.ui.*
import com.dayflow.app.ui.design.*

/**
 * Fix yesterday (RELEASE_1.1.0 §7): water, habit and routine ticks and the kind of day, with the score before →
 * after. Tasks, sleep and work aren't changed. Only yesterday, until today ends at 4 am (rules.canEditDay).
 */
@Composable
fun FixYesterdaySheet(vm: Vm, close: () -> Unit) {
    val day = vm.appDate().minusDays(1)
    // the live value until it's changed here, and keyed to the day: data that loads after the sheet opens (or a new
    // app day at 4 am) is shown, never a stale copy (B8)
    var kindEdit by remember(day) { mutableStateOf<Pair<String?, Boolean>>(null to false) }
    val kind = if (kindEdit.second) kindEdit.first else vm.kindOn(day)
    var waterEdit by remember(day) { mutableStateOf<Int?>(null) }
    val water = waterEdit ?: vm.habitValue(WATER_ID, day)
    val dw = dowOf(day)
    // yesterday's plan as it was then (a goal or schedule changed today doesn't apply to it)
    val plan = vm.habitsAt(day); val tasks = vm.tasksAt(day); val routines = vm.allRoutinesAt(day)
    val hs = plan.filter { it.id != WATER_ID && habitPlanned(it, dw, kind) }
    val skipped = vm.skipsByDay[day.toString()].orEmpty().map { it.momentId }.toSet()
    val rs = routines.filter { routinePlanned(it, dw, kind, it.id in skipped) }.sortedBy { it.usualTime }
    val habitOn = remember(day) { mutableStateMapOf<String, Boolean>() }
    val routineOn = remember(day) { mutableStateMapOf<String, Boolean>() }
    fun hOn(h: Habit) = habitOn[h.id] ?: vm.habitDone(h, day)
    fun rOn(id: String) = routineOn[id] ?: vm.routineDone(id, day)
    val d = day.toString()
    val tasksDone = vm.doneByDay[d].orEmpty().map { it.taskId }.toSet()
    val before = vm.scoreOn(day).pct
    val after = dayScore(d, dw, false, plan, { id ->
        when (id) {
            WATER_ID -> water
            else -> plan.find { it.id == id }?.let { h -> if (hOn(h)) (if (h.type == HabitType.Count) h.goal else 1) else 0 } ?: 0
        } },
        tasks, tasksDone, routines, rs.filter { rOn(it.id) }.map { it.id }.toSet(), kind = kind, skipped = skipped).pct
    val glass = vm.prefs.value.glassMl; val goal = plan.find { it.id == WATER_ID }?.goal ?: DEFAULT_WATER_GOAL_ML
    DfBottomSheet(close) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.fix_title), style = Df.type.title, color = Df.colors.ink, modifier = Modifier.weight(1f).semantics { heading() })
            Text((before?.let { "$it%" } ?: "—") + if (after != before) " → ${after ?: "—"}%" else "", style = Df.type.bodyStrong,
                color = if (after != before) Df.colors.done else Df.colors.ink)
        }
        Text(fmtLongDate(day), style = Df.type.body, color = Df.colors.mut, modifier = Modifier.padding(bottom = Space.s))
        if (vm.prefs.value.dayTypesOn && vm.kinds.value.isNotEmpty()) FlowRowCompat {
            vm.kinds.value.forEach { k -> DfPill("${k.icon} ${k.name}", selected = kind == k.id, onClick = { kindEdit = k.id to true }) }
        }
        Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()).padding(top = Space.s)) {
            ListCard {
                DfListRow(stringResource(R.string.water), subtitle = "${fmtMl(water)} " + stringResource(R.string.water_of, fmtMl(goal)),
                    leading = { Emoji("💧") }, trailing = {
                        Row {
                            DfIconButton(minusIcon(), stringResource(R.string.water_remove, fmtMl(glass)),
                                { waterEdit = (water - glass).coerceAtLeast(0) }, tint = Df.colors.mut)
                            DfIconButton(Icons.Filled.Add, stringResource(R.string.water_add, fmtMl(glass)),
                                { waterEdit = (water + glass).coerceAtMost(MAX_WATER_ML) }, filled = true)
                        }
                    }, divider = hs.isNotEmpty() || rs.isNotEmpty())
                hs.forEachIndexed { i, h ->
                    DfListRow(h.name, leading = { Emoji(h.icon) }, divider = i < hs.lastIndex || rs.isNotEmpty(),
                        trailing = { DfCheck(hOn(h), { habitOn[h.id] = it }, stringResource(R.string.fix_done_desc, h.name)) })
                }
                rs.forEachIndexed { i, r ->
                    DfListRow(r.name, subtitle = fmtMinute(r.usualTime), leading = { Emoji(r.icon) }, divider = i < rs.lastIndex,
                        trailing = { DfCheck(rOn(r.id), { routineOn[r.id] = it }, stringResource(R.string.fix_done_desc, r.name)) })
                }
            }
        }
        Text(stringResource(R.string.fix_not_changed), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
        Spacer(Modifier.height(Space.m))
        val saved = stringResource(R.string.fix_saved)
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            DfButton(stringResource(R.string.cancel), close, Modifier.weight(1f), kind = DfButtonKind.Secondary)
            DfButton(stringResource(R.string.save), {
                vm.act { DayRepo.fixDay(d, water, hs.associate { it.id to hOn(it) }, rs.associate { it.id to rOn(it.id) },
                    kind.takeIf { it != vm.kindOn(day) }) }
                vm.say(saved); close()
            }, Modifier.weight(1f))
        }
    }
}
