package com.dayflow.app.widget

import androidx.core.graphics.toColorInt
import kotlinx.coroutines.flow.update
import com.dayflow.app.NO_TIME
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.CheckBox
import androidx.glance.appwidget.CheckboxDefaults
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.dayflow.app.MainActivity
import com.dayflow.app.R
import com.dayflow.app.data.*
import com.dayflow.app.fmtMin
import com.dayflow.app.fmtMl
import com.dayflow.app.nowMin
import com.dayflow.app.notify.Open
import com.dayflow.app.rules.dowOf
import com.dayflow.app.rules.habitPlanned
import com.dayflow.app.rules.kindOf
import com.dayflow.app.rules.routinePlanned
import com.dayflow.app.rules.todayPlan
import com.dayflow.app.tmin
import java.time.LocalDate
import kotlinx.coroutines.launch

/*
 * Home-screen widgets (RELEASE_1.1.0 §12): Today, Water and Routines. Each is set up when it's added
 * (WidgetSetupActivity) and again from touch and hold. The background follows Settings › Look and widgets;
 * below 50% every row sits on its own tile, so text stays readable on any wallpaper (ISS-38).
 * All use SizeMode.Exact; RemoteViews containers render at most 10 children, so rows are capped.
 */

private fun cp(c: Long) = ColorProvider(Color(c))
private val INK = cp(0xFFF3EFE4); private val MUT = cp(0xFFAEB3D6); private val ACC = cp(0xFFFFB347); private val ON_ACC = cp(0xFF2A1600)
private val WATER = cp(0xFF4FD6DE); private val DONE = cp(0xFF5BE38E); private val SURF2 = cp(0xFF2A2F5C)
private const val SURF = 0xFF181B36

private val ID = ActionParameters.Key<String>("id")
private val AMOUNT = ActionParameters.Key<Int>("ml")
private val DELTA = ActionParameters.Key<Int>("delta")
/** Delivered as intent extras, which MainActivity.handleIntent reads. */
private val MOMENT = ActionParameters.Key<String>("moment")
private val OPEN = ActionParameters.Key<String>("open")
private val ARG = ActionParameters.Key<String>("arg")

/**
 * Bumped once per (coalesced) background refresh: running widget sessions reload on it, once each (P5). Not
 * Repo.changes, which moves on every write, so a burst of taps would reload every widget once per tap.
 */
private val widgetTick = kotlinx.coroutines.flow.MutableStateFlow(0L)

suspend fun refreshAll(ctx: Context) {
    widgetTick.update { it + 1 }   // running sessions reload; updateAll starts sessions for widgets that have none
    try { WaterWidget().updateAll(ctx); RoutinesWidget().updateAll(ctx); TodayWidget().updateAll(ctx) }
    catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; com.dayflow.app.logError("widget update", e) }
}

class WaterAdd : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.init(context); val ml = parameters[AMOUNT] ?: 0
        if (ml > 0) WaterRepo.addMl(ml) else WaterRepo.addGlasses(1)
        Repo.settle()
    }
}
class HabitTick : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.init(context); HabitRepo.tickHabit(parameters[ID] ?: return); Repo.settle()
    }
}
class HabitBump : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.init(context); HabitRepo.bumpHabit(parameters[ID] ?: return, parameters[DELTA] ?: 1); Repo.settle()
    }
}
class TaskToggle : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        Repo.init(context); TaskRepo.toggleTask(parameters[ID] ?: return); Repo.settle()
    }
}

/** Everything a widget shows, loaded together: its background, its setup, and its data. */
private data class Loaded<T>(val alpha: Int, val setup: WidgetSetup, val data: T)

/**
 * provideGlance runs once per session, so values captured there go stale when updateAll() recomposes a live
 * session. [start] loads once when the session starts; the composition reloads (once) on each later refresh.
 */
private class Live<T>(val first: Loaded<T>, val firstTick: Long, val load: suspend () -> Loaded<T>)

private suspend fun <T> start(ctx: Context, id: GlanceId, data: suspend (WidgetSetup) -> T): Live<T> {
    val tick = widgetTick.value
    val load = suspend { val setup = setupOf(ctx, id); Loaded(SettingsRepo.current().widgetAlpha, setup, data(setup)) }
    return Live(load(), tick, load)
}

@Composable private fun <T> live(l: Live<T>): Loaded<T> {
    val tick by widgetTick.collectAsState()
    var v by remember { mutableStateOf(l.first) }
    LaunchedEffect(tick) { if (tick != l.firstTick) v = l.load() }   // the session's first load already has this tick
    return v
}

private fun bg(alphaPct: Int) = ColorProvider(Color(SURF).copy(alpha = alphaPct / 100f))

@Composable private fun Shell(alpha: Int, pad: androidx.compose.ui.unit.Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) =
    Column(GlanceModifier.fillMaxSize().background(bg(alpha)).cornerRadius(22.dp).padding(pad), content = content)

/** A row. No background of its own: at Clear the whole widget is see-through (the user's choice, over ISS-38's tiles). */
@Suppress("UNUSED_PARAMETER")
@Composable private fun RowTile(alpha: Int, content: @Composable RowScope.() -> Unit) =
    Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, content = content)

@Suppress("UNUSED_PARAMETER")
@Composable private fun Title(t: String, color: ColorProvider, alpha: Int, modifier: GlanceModifier = GlanceModifier) =
    Text(t, modifier = modifier, maxLines = 1, style = TextStyle(color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold))

@Composable private fun Pill(label: String, action: Action, color: ColorProvider = ACC, textColor: ColorProvider = ON_ACC, desc: String? = null) =
    Box(GlanceModifier.background(color).cornerRadius(14.dp).padding(horizontal = 12.dp, vertical = 6.dp).clickable(action)
        .let { m -> if (desc != null) m.semantics { contentDescription = desc } else m }, contentAlignment = Alignment.Center) {
        Text(label, maxLines = 1, style = TextStyle(color = textColor, fontSize = 13.sp, fontWeight = FontWeight.Bold)) }

private suspend fun setupOf(ctx: Context, id: GlanceId): WidgetSetup =
    runCatching { SettingsRepo.store.widgetSetup(GlanceAppWidgetManager(ctx).getAppWidgetId(id)) }
        .onFailure { com.dayflow.app.logError("widget setup", it) }.getOrDefault(WidgetSetup())

/** Forgets a widget's setup when it's removed from the home screen. */
abstract class SetupReceiver : GlanceAppWidgetReceiver() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        // Glance's onDeleted already holds the broadcast open with goAsync(); a second goAsync() would return null
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { Repo.init(context.applicationContext); appWidgetIds.forEach { SettingsRepo.store.removeWidget(it) } }
                .onFailure { com.dayflow.app.logError("widget removed", it) }
        }
    }
}

/** Opens the app at a page (see notify.Open), or starts a routine. */
private fun openApp(open: String = Open.TODAY, routine: String = "", arg: String = "") =
    actionStartActivity<MainActivity>(actionParametersOf(OPEN to open, MOMENT to routine, ARG to arg))

/** What + adds: the setup's choice, or your glass. */
private fun addAmount(setup: WidgetSetup, glass: Int) = setup.waterAdd.toIntOrNull()?.takeIf { it > 0 } ?: glass

// ───────────────────────────── Today ─────────────────────────────

private data class TodayData(
    val pct: Int?, val full: Int, val items: Int, val next: Routine?, val running: Boolean,
    val tasks: List<Pair<Task, Pair<Int, Int>?>>, val habits: List<Triple<Habit, Int, Boolean>>,
    val ml: Int, val goal: Int, val glass: Int,
)

private suspend fun loadToday(): TodayData {
    val dao = Repo.dao; val d = routineDay()
    val plan = DayRepo.todayPlan()   // the same model as the Today screen and the reminders (A4)
    val score = plan.score; val next = plan.next
    val hs = dao.habitsOnce(); val logs = hs.associate { it.id to HabitRepo.logVal(d, it.id) }
    val items = dao.itemsOf(plan.tasks.filter { it.kind == TaskKind.Checklist }.map { it.id })
    val tasks = plan.tasks
        .map { t ->
            // a checklist shows "done of all" ticked steps
            val steps = items.filter { it.taskId == t.id }.takeIf { t.kind == TaskKind.Checklist && it.isNotEmpty() }
            t to steps?.let { l -> l.count { it.done } to l.size }
        }
    val habits = plan.habits.map { Triple(it, logs[it.id] ?: 0, HabitRepo.doneHabit(it, d)) }
    val water = hs.find { it.id == WATER_ID }
    return TodayData(score.pct, score.full, score.items, next, plan.nextRunning, tasks, habits,
        logs[WATER_ID] ?: 0, water?.goal ?: DEFAULT_WATER_GOAL_ML, SettingsRepo.current().glassMl)
}

/** The routine the "Start next routine" shortcut starts (same rule as Today's Up next). */
suspend fun nextRoutine(): Routine? = loadToday().next

class TodayWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Repo.init(context)
        val session = start(context, id) { loadToday() }
        provideContent {
            val (alpha, setup, t) = live(session)
            val ctx = LocalContext.current; val size = LocalSize.current
            Shell(alpha) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Title(ctx.getString(R.string.w_today), ACC, alpha, GlanceModifier.clickable(openApp()))
                    Spacer(GlanceModifier.defaultWeight())
                    Title((t.pct?.let { "$it% · " } ?: "") + ctx.getString(R.string.w_score, t.full, t.items), DONE, alpha)
                }
                val showNext = "next" in setup.show && size.height >= 90.dp
                if (showNext) Box(GlanceModifier.padding(top = 6.dp)) {
                    RowTile(alpha) {
                        val nx = t.next
                        Text(if (nx == null) ctx.getString(R.string.w_all_done)
                            else ctx.getString(R.string.w_next, "${nx.icon} ${nx.name}", nx.usualTime?.let { fmtMin(it % 1440) } ?: ""),
                            modifier = GlanceModifier.defaultWeight(), maxLines = 1, style = TextStyle(color = INK, fontSize = 13.sp))
                        if (nx != null) Pill(ctx.getString(if (t.running) R.string.up_continue else R.string.w_start), openApp(routine = nx.id))
                    }
                }
                // rows: tasks, then habits, then water; the setup's count, or fewer if they don't fit
                val rows = mutableListOf<@Composable () -> Unit>()
                if ("tasks" in setup.show) t.tasks.forEach { (x, list) -> rows += { TaskLine(x, list, alpha) } }
                if ("habits" in setup.show) t.habits.forEach { h -> rows += { HabitLine(h, alpha) } }
                if ("water" in setup.show) rows += { WaterLine(ctx, t.ml, t.goal, addAmount(setup, t.glass), alpha) }
                // measured: 24 padding + 18 header + 40 for Up next + 16 for "+n more"; a row is about 34dp
                val fits = ((size.height.value - 42f - (if (showNext) 40f else 0f) - 16f) / 34f).toInt().coerceIn(0, 6)
                val n = minOf(setup.rows, fits, rows.size)
                Column(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    if (rows.isEmpty() && size.height >= 90.dp) Box(GlanceModifier.padding(top = 6.dp)) {
                        RowTile(alpha) { Text(ctx.getString(R.string.w_nothing), style = TextStyle(color = MUT, fontSize = 13.sp)) } }
                    rows.take(n).forEach { Box(GlanceModifier.padding(top = 4.dp)) { it() } }
                }
                if (rows.size > n && size.height >= 90.dp) Title(ctx.getString(R.string.w_more, rows.size - n), MUT, alpha, GlanceModifier.clickable(openApp()))
            }
        }
    }
}

@Composable private fun TaskLine(x: Task, list: Pair<Int, Int>?, alpha: Int) = RowTile(alpha) {
    if (list != null) {
        // a checklist shows "1/4" and opens its tick-only view in the app
        val open = openApp(Open.TASK, arg = x.id)
        Text("${list.first}/${list.second}", modifier = GlanceModifier.padding(horizontal = 6.dp, vertical = 8.dp).clickable(open),
            style = TextStyle(color = DONE, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        Text(x.title, modifier = GlanceModifier.defaultWeight().padding(start = 4.dp).clickable(open), maxLines = 1,
            style = TextStyle(color = INK, fontSize = 14.sp))
    } else CheckBox(x.done, actionRunCallback<TaskToggle>(actionParametersOf(ID to x.id)), GlanceModifier.defaultWeight(), text = x.title,
        style = TextStyle(color = INK, fontSize = 14.sp), colors = CheckboxDefaults.colors(checkedColor = DONE, uncheckedColor = MUT), maxLines = 1)
}

@Composable private fun HabitLine(h: Triple<Habit, Int, Boolean>, alpha: Int) = RowTile(alpha) {
    val (habit, v, done) = h
    if (habit.type == HabitType.Tick) CheckBox(done, actionRunCallback<HabitTick>(actionParametersOf(ID to habit.id)), GlanceModifier.defaultWeight(),
        text = "${habit.icon} ${habit.name}", style = TextStyle(color = INK, fontSize = 14.sp),
        colors = CheckboxDefaults.colors(checkedColor = DONE, uncheckedColor = MUT), maxLines = 1)
    else {
        Text("${habit.icon} ${habit.name}", modifier = GlanceModifier.defaultWeight().padding(vertical = 8.dp), maxLines = 1,
            style = TextStyle(color = if (done) MUT else INK, fontSize = 14.sp))
        Text("$v/${habit.goal}", modifier = GlanceModifier.padding(horizontal = 8.dp), style = TextStyle(color = if (done) DONE else MUT, fontSize = 12.sp))
        Pill("+", actionRunCallback<HabitBump>(actionParametersOf(ID to habit.id, DELTA to 1)), SURF2, INK, desc = "+1 ${habit.name}")
    }
}

@Composable private fun WaterLine(ctx: Context, ml: Int, goal: Int, add: Int, alpha: Int) = RowTile(alpha) {
    Text("💧 ${fmtMl(ml)} " + ctx.getString(R.string.w_of, fmtMl(goal)), modifier = GlanceModifier.defaultWeight().padding(vertical = 8.dp), maxLines = 1,
        style = TextStyle(color = INK, fontSize = 14.sp))
    Pill(ctx.getString(R.string.w_add, fmtMl(add)), actionRunCallback<WaterAdd>(actionParametersOf(AMOUNT to add)), WATER, ON_ACC,
        desc = ctx.getString(R.string.water_add, fmtMl(add)))
}

class TodayReceiver : SetupReceiver() { override val glanceAppWidget = TodayWidget() }

// ───────────────────────────── Water ─────────────────────────────

class WaterWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Repo.init(context)
        val session = start(context, id) {
            Triple(WaterRepo.ml(routineDay()), WaterRepo.water()?.goal ?: DEFAULT_WATER_GOAL_ML, SettingsRepo.current().glassMl)
        }
        provideContent {
            val (alpha, setup, water) = live(session); val (ml, goal, glass) = water
            val ctx = LocalContext.current; val size = LocalSize.current
            val add = addAmount(setup, glass)
            val addAction = actionRunCallback<WaterAdd>(actionParametersOf(AMOUNT to add))
            Shell(alpha) {
                if (size.height < 110.dp) {
                    // short: one line, and the + button
                    val label = if (size.width < 150.dp) "+$add" else ctx.getString(R.string.w_add, fmtMl(add))
                    val desc = ctx.getString(R.string.water_add, fmtMl(add))
                    if (size.width < 150.dp) Column(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        Title("💧 ${fmtMl(ml)}", WATER, alpha, GlanceModifier.clickable(openApp()))
                        Box(GlanceModifier.padding(top = 6.dp)) { Pill(label, addAction, WATER, ON_ACC, desc = desc) }
                    } else Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                        Box(GlanceModifier.defaultWeight()) { Title("💧 ${fmtMl(ml)}", WATER, alpha, GlanceModifier.clickable(openApp())) }
                        Pill(label, addAction, WATER, ON_ACC, desc = desc)
                    }
                    return@Shell
                }
                Title(ctx.getString(R.string.w_water), WATER, alpha, GlanceModifier.clickable(openApp()))
                Column(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(fmtMl(ml), maxLines = 1, style = TextStyle(color = INK, fontSize = if (size.width < 140.dp) 22.sp else 28.sp,
                        fontWeight = FontWeight.Bold))
                    Text(ctx.getString(R.string.w_of, fmtMl(goal)), maxLines = 1, style = TextStyle(color = MUT, fontSize = 12.sp))
                    LinearProgressIndicator((ml.toFloat() / maxOf(1, goal)).coerceIn(0f, 1f), GlanceModifier.fillMaxWidth().height(8.dp).padding(top = 4.dp),
                        color = WATER, backgroundColor = SURF2)
                }
                Box(GlanceModifier.fillMaxWidth().padding(top = 8.dp)) {
                    Box(GlanceModifier.fillMaxWidth().background(WATER).cornerRadius(14.dp).padding(vertical = 8.dp).clickable(addAction)
                        .semantics { contentDescription = ctx.getString(R.string.water_add, fmtMl(add)) }, contentAlignment = Alignment.Center) {
                        Text(ctx.getString(R.string.w_add, fmtMl(add)), maxLines = 1, style = TextStyle(color = ON_ACC, fontSize = 14.sp,
                            fontWeight = FontWeight.Bold))
                    }
                }
            }
        }
    }
}
class WaterReceiver : SetupReceiver() { override val glanceAppWidget = WaterWidget() }

// ───────────────────────────── Routines ─────────────────────────────

/** A routine on the widget, and whether it's finished today. */
private data class RoutineTile(val m: Routine, val done: Boolean)

/**
 * The routines to show: the ones picked in setup (none = all of them), only those planned today (weekdays, kind of
 * day, not skipped), in time order. Finished ones are left out, or kept and shown as done, as the setup says.
 */
private suspend fun loadRoutines(setup: WidgetSetup): List<RoutineTile> {
    val dao = Repo.dao; val d = routineDay(); val day = LocalDate.parse(d); val dw = dowOf(day)
    val kind = kindOf(day, DayRepo.kindSetup())
    val skipped = dao.skipsOn(d).map { it.momentId }.toSet()
    val done = dao.runsOn(d).map { it.momentId }.toSet()
    val all = dao.routinesOnce().filter { it.type == RoutineType.Routine }
    val pool = if (setup.routines.isEmpty()) all else all.filter { it.id in setup.routines }
    return pool.filter { routinePlanned(it, dw, kind, it.id in skipped) }.sortedBy { it.usualTime ?: NO_TIME }
        .map { RoutineTile(it, it.id in done) }
        .filter { setup.doneRoutines == "dim" || !it.done }
}

class RoutinesWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Exact
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        Repo.init(context)
        val session = start(context, id) { setup -> loadRoutines(setup) }
        provideContent {
            val (alpha, _, list) = live(session)
            val ctx = LocalContext.current; val size = LocalSize.current
            // as many as fit the widget's width and height (RoutineGrid); the rest stay in the app. 8 dp padding, and the
            // title only when it doesn't cost a routine
            val w = size.width.value - 16f; val h = size.height.value - 16f
            val withTitle = routineGrid(list.size, w, h - 26f); val without = routineGrid(list.size, w, h)
            val showTitle = size.height >= 110.dp && withTitle.shown >= without.shown
            val grid = if (showTitle) withTitle else without
            val label = commonLabel(list.take(grid.shown).map { it.m.name }, grid.tileW, grid.tileH)
            Shell(alpha, pad = 8.dp) {
                if (showTitle) Title(ctx.getString(R.string.w_routines), ACC, alpha, GlanceModifier.clickable(openApp()))
                if (list.isEmpty()) {
                    Text(ctx.getString(R.string.w_routines_all_done), modifier = GlanceModifier.clickable(openApp()),
                        style = TextStyle(color = MUT, fontSize = 13.sp))
                    return@Shell
                }
                val lines = list.take(grid.shown).chunked(grid.cols)
                // tiles keep their size (at most 96 dp); the group sits in the middle of the space left
                Box(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = if (showTitle) 6.dp else 0.dp), contentAlignment = Alignment.Center) {
                    Column {
                        lines.forEachIndexed { r, line ->
                            Row(GlanceModifier.padding(top = if (r > 0) TILE_GAP_DP.dp else 0.dp)) {
                                line.forEachIndexed { i, it ->
                                    Box(GlanceModifier.padding(start = if (i > 0) TILE_GAP_DP.dp else 0.dp)) {
                                        Box(GlanceModifier.width(grid.tileW.dp).height(grid.tileH.dp)) { RoutineTile(it, label, grid.tileW, grid.tileH) }
                                    }
                                }
                                // keep a short last row lined up with the grid
                                repeat(grid.cols - line.size) {
                                    Box(GlanceModifier.padding(start = TILE_GAP_DP.dp).width(grid.tileW.dp).height(grid.tileH.dp)) {}
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tinted with the routine's colour (ISS-29). The name shows only when it fits whole; otherwise just the icon (no
 * "…"). A routine finished today (when the setup keeps them) is grey with a tick and opens the app instead.
 */
@Composable private fun RoutineTile(item: RoutineTile, label: TileLabel, w: Float, h: Float) {
    val m = item.m
    val tint = runCatching { Color(m.color.toColorInt()) }.getOrDefault(Color(0xFFFFB347))
    val base = Color(SURF); val mix = Color(base.red * 0.62f + tint.red * 0.38f, base.green * 0.62f + tint.green * 0.38f, base.blue * 0.62f + tint.blue * 0.38f)
    val ctx = LocalContext.current
    val desc = if (item.done) ctx.getString(R.string.w_routine_done_desc, m.name) else m.name
    val mod = GlanceModifier.fillMaxSize().background(if (item.done) SURF2 else ColorProvider(mix)).cornerRadius(14.dp)
        .padding(horizontal = 6.dp, vertical = 2.dp).clickable(if (item.done) openApp() else openApp(routine = m.id)).semantics { contentDescription = desc }
    val icon = if (item.done) "✓" else m.icon
    val name = TextStyle(color = if (item.done) MUT else INK, fontSize = 12.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
    when (label) {
        TileLabel.Below -> Column(mod, horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Text(icon, style = TextStyle(fontSize = 22.sp, color = DONE, fontWeight = FontWeight.Bold))
            Text(m.name, maxLines = 2, style = name)
        }
        TileLabel.Beside -> Row(mod, horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Text(icon, modifier = GlanceModifier.padding(end = 4.dp), style = TextStyle(fontSize = 14.sp, color = DONE, fontWeight = FontWeight.Bold))
            Text(m.name, maxLines = 1, style = name.copy(textAlign = TextAlign.Start))
        }
        TileLabel.IconOnly -> Box(mod, contentAlignment = Alignment.Center) {
            Text(icon, style = TextStyle(fontSize = 22.sp, color = DONE, fontWeight = FontWeight.Bold))
        }
    }
}

/** The Routines widget (kept under its 1.0 class name so widgets people already placed keep working). */
class MomentsReceiver : SetupReceiver() { override val glanceAppWidget = RoutinesWidget() }
