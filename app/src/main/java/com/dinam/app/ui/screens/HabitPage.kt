package com.dinam.app.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*
import com.dinam.app.ui.*
import com.dinam.app.ui.design.*
import com.dinam.app.ui.nav.Route
import com.dinam.app.ui.nav.UiSheet
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

/** A habit's page (RELEASE_1.1.0 §5): streak tiles, a per-week chart for 8 weeks, and the last 14 days (view only). */
@Composable
fun HabitPage(vm: Vm, id: String) {
    // closes only once the habits have loaded and this one is gone (deleted). Right after Android restarts the app the
    // list is still empty for a moment, and the page used to close itself (TC-HAB-032)
    val h = vm.habits.value.find { it.id == id } ?: run { if (vm.habitsLoaded) LaunchedEffect(id) { vm.nav.back() }; return }
    val water = h.id == WATER_ID
    val today = vm.appDate(); val stats = vm.habitStats(h); val ks = vm.kindSetup()
    val planned = { d: LocalDate -> vm.habitPlannedOn(h, d, ks) }
    val done = { d: LocalDate -> vm.habitDone(h, d) }
    val days14 = (13 downTo 0).map { today.minusDays(it.toLong()) }
    val long = stringArrayResource(R.array.dow_long).toList()
    Column(Modifier.fillMaxSize()) {
        DfTopBar(if (water) stringResource(R.string.water) else h.name, onBack = { vm.nav.back() }) {
            if (water) DfIconButton(Icons.Filled.Settings, stringResource(R.string.settings_water),
                { vm.nav.open(Route.SettingsPage(com.dinam.app.ui.nav.SettingsSection.Water)) })
            else DfIconButton(Icons.Filled.Edit, stringResource(R.string.edit), { vm.uiSheet = UiSheet.Habit(h.id) })
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xxl)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(Radius.tile)).background(Df.colors.surf2),
                    contentAlignment = Alignment.Center) { Emoji(h.icon, 28) }
                Spacer(Modifier.width(Space.m))
                Column {
                    Text(when { water -> stringResource(R.string.hp_water_goal,
                        fmtMl(h.goal)); h.type == HabitType.Count -> stringResource(R.string.hp_count_goal, h.goal, h.unit)
                        else -> stringResource(R.string.hp_once) }, style = Df.type.bodyStrong, color = Df.colors.ink)
                    Text(parseDays(h.days).let { if (it.size == 7) stringResource(R.string.hp_every_day) else it.daysText(long) } +
                        (h.time?.let { stringResource(R.string.hp_reminder, fmtMinute(tmin(it))) } ?: ""), style = Df.type.caption, color = Df.colors.mut)
                }
            }
            Row(Modifier.padding(top = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                Tile("${stats.streak}", stringResource(R.string.hp_day_streak), Modifier.weight(1f))
                Tile("${stats.best}", stringResource(R.string.hp_best_streak), Modifier.weight(1f))
                Tile("${stats.pct14}%", stringResource(R.string.hp_14_days), Modifier.weight(1f))
            }
            // per week, Monday to Sunday, 8 weeks ending this week
            val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val weeks = (7 downTo 0).map { monday.minusWeeks(it.toLong()) }
            val perWeek = weeks.map { w -> (0..6).map { w.plusDays(it.toLong()) }.filter { !it.isAfter(today) }.sumOf { d ->
                val v = vm.habitValue(h.id, d); if (h.type == HabitType.Count) v else if (v > 0) 1 else 0 } }
            val weekGoal = (0..6).count { planned(monday.plusDays(it.toLong())) } * (if (h.type == HabitType.Count) h.goal else 1)
            fun show(v: Int) = if (water) litres(v) else "$v"
            DfCard(Modifier.padding(top = Space.m)) {
                Text(stringResource(when {
                        water -> R.string.hp_litres_week
                        h.type == HabitType.Count && h.unit.isNotBlank() -> R.string.hp_units_week
                        else -> R.string.hp_days_week
                    },
                    h.unit.replaceFirstChar { it.uppercase() }), style = Df.type.bodyStrong, color = Df.colors.ink)
                BarChart(weeks.mapIndexed { i, w -> Bar(perWeek[i].toFloat(), fmtShortDate(w).substringAfter(' '), show(perWeek[i]),
                    desc = stringResource(R.string.hp_week_desc, fmtShortDate(w), show(perWeek[i]))) },
                    maxOf(weekGoal, perWeek.maxOrNull() ?: 1).toFloat(), Df.colors.acc, Modifier.padding(top = Space.s), dimLast = true,
                    line = weekGoal.toFloat(), lineLabel = stringResource(R.string.hp_goal, show(weekGoal)))
            }
            DfCard(Modifier.padding(top = Space.m)) {
                Row { Text(stringResource(R.string.hp_last_14), style = Df.type.bodyStrong, color = Df.colors.ink, modifier = Modifier.weight(1f))
                    Text(stringResource(R.string.hp_oldest_first), style = Df.type.caption, color = Df.colors.mut) }
                Row(Modifier.fillMaxWidth().padding(top = Space.m), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    days14.forEach { d ->
                        val pz = !planned(d); val ok = done(d); val c = Df.colors
                        val state = stringResource(when { pz -> R.string.hp_paused; ok -> R.string.done_state; else -> R.string.not_done_state })
                        val desc = "${fmtShortDate(d)}, $state"
                        Canvas(Modifier.weight(1f).aspectRatio(1f).semantics { contentDescription = desc }) {
                            val r = CornerRadius(5.dp.toPx())
                            if (pz) drawRoundRect(c.mut, cornerRadius = r, style = Stroke(1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 3.dp.toPx()))))
                            else drawRoundRect(if (ok) c.done else c.surf2, cornerRadius = r)
                            // a tick too, so done days don't rely on colour alone
                            if (ok) { val w = size.width; drawPath(androidx.compose.ui.graphics.Path().apply { moveTo(w * .26f,
                                w * .52f); lineTo(w * .43f, w * .68f); lineTo(w * .74f, w * .34f) },
                                if (c.isDark) c.bg else androidx.compose.ui.graphics.Color.White, style = Stroke(w * .1f,
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round)) }
                        }
                    }
                }
                Text(stringResource(R.string.hp_grid_note), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.m))
            }
        }
    }
}

@Composable
private fun Tile(big: String, small: String, modifier: Modifier) {
    DfCard(modifier, padding = PaddingValues(Space.m)) {
        Text(big, style = Df.type.title, color = Df.colors.ink)
        Text(small, style = Df.type.caption, color = Df.colors.mut)
    }
}
