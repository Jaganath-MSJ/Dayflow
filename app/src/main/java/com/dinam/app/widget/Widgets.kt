package com.dinam.app.widget

import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import kotlinx.coroutines.flow.update
import com.dinam.app.NO_TIME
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
import androidx.glance.ColorFilter
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.runComposition
import kotlinx.coroutines.flow.first
import androidx.glance.background
import androidx.glance.layout.*
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.dinam.app.MainActivity
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.fmtMin
import com.dinam.app.fmtMl
import com.dinam.app.nowMin
import com.dinam.app.notify.Open
import com.dinam.app.rules.dowOf
import com.dinam.app.rules.habitPlanned
import com.dinam.app.rules.kindOf
import com.dinam.app.rules.routinePlanned
import com.dinam.app.rules.todayPlan
import com.dinam.app.tmin
import java.time.LocalDate
import kotlinx.coroutines.launch

/*
 * Home-screen widgets (RELEASE_1.1.0 §12): Today, Water and Routines (Water is plain RemoteViews: WaterWidget.kt). Each is set up when it's added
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
    widgetTick.update { it + 1 }   // sessions that happen to be running reload too
    try { WaterWidget.drawAll(ctx) } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; com.dinam.app.logError("water widget", e) }
    drawNow(ctx, TodayWidget(), TodayReceiver::class.java)
    drawNow(ctx, RoutinesWidget(), MomentsReceiver::class.java)
}

/**
 * Draws every placed [widget] now, in this process, and hands the result to the home screen (Dec 2026). Not
 * updateAll(): with no session running, Glance draws through a WorkManager job, and battery savers (seen on a
 * OnePlus, which freezes and kills apps in the background) can hold that job back for minutes, so a widget tap
 * seemed to do nothing or the widget kept old numbers. Every button here is a broadcast or an activity, which work
 * without a session.
 */
@OptIn(androidx.glance.ExperimentalGlanceApi::class)   // runComposition (Glance 1.2.0, pinned)
private suspend fun drawNow(ctx: Context, widget: GlanceAppWidget, receiver: Class<*>) {
    val mgr = android.appwidget.AppWidgetManager.getInstance(ctx); val glance = GlanceAppWidgetManager(ctx)
    mgr.getAppWidgetIds(android.content.ComponentName(ctx, receiver)).forEach { appWidgetId ->
        try {
            val options = mgr.getAppWidgetOptions(appWidgetId)
            val id = glance.getGlanceIdBy(appWidgetId)
            // every size the launcher reported, in one RemoteViews the way Glance's own session builds it. Not a map of
            // compose() results: each of those is already sized, and Android refuses nested sized views ("Expected
            // RemoteViews to have ideal size", seen on Android 14 and 17 when the launcher reports 2 sizes)
            val views = widget.runComposition(ctx, id, options, widgetSizes(options)).first()
            mgr.updateAppWidget(appWidgetId, views)
        } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; com.dinam.app.logError("widget draw", e) }
    }
}

/** The sizes the launcher shows a widget at (portrait and landscape), as Glance's SizeMode.Exact uses them. */
internal fun widgetSizes(options: android.os.Bundle): List<androidx.compose.ui.unit.DpSize> {
    @Suppress("DEPRECATION") val listed = options.getParcelableArrayList<android.util.SizeF>(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_SIZES)
    if (!listed.isNullOrEmpty()) return listed.map { androidx.compose.ui.unit.DpSize(it.width.dp, it.height.dp) }.distinct().take(16)
    val w = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
    val h = options.getInt(android.appwidget.AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
    return listOf(if (w > 0 && h > 0) androidx.compose.ui.unit.DpSize(w.dp, h.dp) else androidx.compose.ui.unit.DpSize(250.dp, 150.dp))
}

/** A widget button's work; when the data can't be opened it's logged, not a crash (TC-SYS-005). */
private suspend inline fun safely(block: () -> Unit) {
    try { block() } catch (e: Exception) { if (e is kotlinx.coroutines.CancellationException) throw e; com.dinam.app.logError("widget button", e) }
}
class WaterAdd : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) { safely {
        Repo.init(context); val ml = parameters[AMOUNT] ?: 0
        if (ml > 0) WaterRepo.addMl(ml) else WaterRepo.addGlasses(1)
        Repo.settle() }
    }
}
class HabitTick : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) { safely {
        Repo.init(context); HabitRepo.tickHabit(parameters[ID] ?: return); Repo.settle() }
    }
}
class HabitBump : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) { safely {
        Repo.init(context); HabitRepo.bumpHabit(parameters[ID] ?: return, parameters[DELTA] ?: 1); Repo.settle() }
    }
}
class TaskToggle : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) { safely {
        Repo.init(context); TaskRepo.toggleTask(parameters[ID] ?: return); Repo.settle() }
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
/** The widget background as an ARGB int, for the plain RemoteViews widgets (WaterWidget). */
internal fun widgetBackground(alphaPct: Int): Int = ((alphaPct.coerceIn(0, 100) * 255 / 100) shl 24) or (SURF.toInt() and 0xFFFFFF)

/**
 * The widget's background. [setup] set: its settings button sits in the top-right corner, over the content (for
 * layouts without a header row to hold it, see [SetupButton]).
 */
@Composable private fun Shell(alpha: Int, pad: androidx.compose.ui.unit.Dp = 12.dp, setup: Action? = null, content: @Composable ColumnScope.() -> Unit) =
    Box(GlanceModifier.fillMaxSize().background(bg(alpha)).cornerRadius(22.dp)) {
        Column(GlanceModifier.fillMaxSize().padding(pad), content = content)
        if (setup != null) Box(GlanceModifier.fillMaxSize().padding(2.dp), contentAlignment = Alignment.TopEnd) { SetupButton(setup) }
    }

/**
 * The widget's own settings button. Many launchers (OnePlus, Xiaomi, Oppo, Vivo…) offer no settings or edit option
 * when a widget is touched and held, so each widget carries this small gear; it opens [WidgetSetupActivity].
 */
@Composable private fun SetupButton(action: Action) {
    val ctx = LocalContext.current
    Box(GlanceModifier.size(28.dp).cornerRadius(14.dp).clickable(action).semantics { contentDescription = ctx.getString(R.string.w_settings_desc) },
        contentAlignment = Alignment.Center) {
        Image(ImageProvider(R.drawable.w_settings), contentDescription = null, modifier = GlanceModifier.size(16.dp), colorFilter = ColorFilter.tint(MUT))
    }
}

/** Opens this widget's setup. The data makes each widget's PendingIntent its own. */
private fun setupAction(ctx: Context, appWidgetId: Int) = androidx.glance.appwidget.action.actionStartActivity(
    android.content.Intent(ctx, WidgetSetupActivity::class.java)
        .setData("dinam://widget-setup/$appWidgetId".toUri())
        .putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId))

private suspend fun appWidgetIdOf(ctx: Context, id: GlanceId) = runCatching { GlanceAppWidgetManager(ctx).getAppWidgetId(id) }.getOrDefault(0)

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
        .onFailure { com.dinam.app.logError("widget setup", it) }.getOrDefault(WidgetSetup())

/** Forgets a widget's setup when it's removed from the home screen. */
abstract class SetupReceiver : GlanceAppWidgetReceiver() {
    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        super.onDeleted(context, appWidgetIds)
        // Glance's onDeleted already holds the broadcast open with goAsync(); a second goAsync() would return null
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            runCatching { Repo.init(context.applicationContext); appWidgetIds.forEach { SettingsRepo.store.removeWidget(it) } }
                .onFailure { com.dinam.app.logError("widget removed", it) }
        }
    }
}

/** Opens the app at a page (see notify.Open), or starts a routine. */
private fun openApp(open: String = Open.TODAY, routine: String = "", arg: String = "") =
    actionStartActivity<OpenShortcutActivity>(actionParametersOf(OPEN to open, MOMENT to routine, ARG to arg))   // vouches for it (TC-SEC-004)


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
        val setupOpen = setupAction(context, appWidgetIdOf(context, id))
        provideContent {
            val (alpha, setup, t) = live(session)
            val ctx = LocalContext.current; val size = LocalSize.current
            Shell(alpha) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    // the settings button always keeps its place and the score takes what's left; a narrow (or
                    // landscape) widget shows the percentage instead of the title (TC-WID-042, TC-WID-043)
                    val narrow = size.width < 150.dp
                    if (!narrow) Title(ctx.getString(R.string.w_today), ACC, alpha, GlanceModifier.clickable(openApp()))
                    val score = if (size.width < 200.dp) t.pct?.let { "$it%" } ?: ctx.getString(R.string.w_score, t.full, t.items)
                        else (t.pct?.let { "$it% · " } ?: "") + ctx.getString(R.string.w_score, t.full, t.items)
                    Text(score, modifier = GlanceModifier.defaultWeight().padding(start = if (narrow) 0.dp else 6.dp)
                        .let { if (narrow) it.clickable(openApp()) else it }, maxLines = 1,
                        style = TextStyle(color = if (narrow) ACC else DONE, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            textAlign = if (narrow) androidx.glance.text.TextAlign.Start else androidx.glance.text.TextAlign.End))
                    SetupButton(setupOpen)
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
                // rows: tasks, then habits, then water; as many as fit the widget's height
                val rows = mutableListOf<@Composable () -> Unit>()
                if ("tasks" in setup.show) t.tasks.forEach { (x, list) -> rows += { TaskLine(x, list, alpha) } }
                if ("habits" in setup.show) t.habits.forEach { h -> rows += { HabitLine(h, alpha) } }
                if ("water" in setup.show) rows += { WaterLine(ctx, t.ml, t.goal, t.glass, alpha) }
                val n = todayRowsThatFit(size.height.value, showNext, rows.size)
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

/*
 * Measured on a device (dp): 24 padding, 28 the header (its settings button), 35 Up next, 37 a row (with its 4 gap), 18 "+n more".
 * A RemoteViews container renders at most 10 children, so 10 rows at most.
 */
internal const val W_ROW_DP = 37f
internal const val W_MAX_ROWS = 10

/** How many of [count] rows the Today widget shows at [heightDp]: all if they fit, else as many as fit beside "+n more". */
internal fun todayRowsThatFit(heightDp: Float, showNext: Boolean, count: Int): Int {
    val room = heightDp - 24f - 28f - (if (showNext) 35f else 0f)
    if (count <= W_MAX_ROWS && count * W_ROW_DP <= room) return count
    return ((room - 18f) / W_ROW_DP).toInt().coerceIn(0, minOf(count, W_MAX_ROWS))
}

@Composable private fun TaskLine(x: Task, list: Pair<Int, Int>?, alpha: Int) = RowTile(alpha) {
    if (list != null) {
        // a checklist shows "1/4" and opens its tick-only view in the app
        val open = openApp(Open.TASK, arg = x.id)
        Text("${list.first}/${list.second}", modifier = GlanceModifier.padding(horizontal = 6.dp, vertical = 8.dp).clickable(open),
            style = TextStyle(color = DONE, fontSize = 13.sp, fontWeight = FontWeight.Bold))
        Text(x.title, modifier = GlanceModifier.defaultWeight().padding(start = 4.dp).clickable(open), maxLines = 1,
            style = TextStyle(color = INK, fontSize = 14.sp))
    } else CheckLine(x.done, actionRunCallback<TaskToggle>(actionParametersOf(ID to x.id)), x.title)
}

/**
 * A tick box and its text, the whole row one button. Drawn from an image and a text, not Glance's CheckBox: on some
 * launchers (OnePlus OxygenOS 16) the CheckBox view lost its text and tick, leaving empty boxes.
 */
@Composable private fun RowScope.CheckLine(checked: Boolean, action: Action, text: String) {
    val ctx = LocalContext.current
    val desc = ctx.getString(if (checked) R.string.w_done_desc else R.string.w_not_done_desc, text)
    Row(GlanceModifier.defaultWeight().padding(vertical = 6.dp).clickable(action).semantics { contentDescription = desc },
        verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(if (checked) R.drawable.w_check_on else R.drawable.w_check_off), contentDescription = null,
            modifier = GlanceModifier.size(20.dp))
        Text(text, modifier = GlanceModifier.padding(start = 10.dp), maxLines = 1,
            style = TextStyle(color = if (checked) MUT else INK, fontSize = 14.sp))
    }
}

@Composable private fun HabitLine(h: Triple<Habit, Int, Boolean>, alpha: Int) = RowTile(alpha) {
    val (habit, v, done) = h
    if (habit.type == HabitType.Tick) CheckLine(done, actionRunCallback<HabitTick>(actionParametersOf(ID to habit.id)), "${habit.icon} ${habit.name}")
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

// The Water widget is plain RemoteViews, in WaterWidget.kt.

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
        val setupOpen = setupAction(context, appWidgetIdOf(context, id))
        provideContent {
            val (alpha, _, list) = live(session)
            val ctx = LocalContext.current; val size = LocalSize.current
            // as many as fit the widget's width and height (RoutineGrid); the rest stay in the app. 8 dp padding, and the
            // title only when it doesn't cost a routine. The settings button sits in the title row, or without a title
            // in a column of its own on the right
            val w = size.width.value - 16f; val h = size.height.value - 16f
            val withTitle = routineGrid(list.size, w, h - 26f); val without = routineGrid(list.size, w - 26f, h)
            val showTitle = size.height >= 110.dp && withTitle.shown >= without.shown
            val grid = if (showTitle) withTitle else without
            val label = commonLabel(list.take(grid.shown).map { it.m.name }, grid.tileW, grid.tileH)
            Shell(alpha, pad = 8.dp, setup = setupOpen) {
                if (showTitle) Title(ctx.getString(R.string.w_routines), ACC, alpha, GlanceModifier.clickable(openApp()))
                if (list.isEmpty()) {
                    Text(ctx.getString(R.string.w_routines_all_done), modifier = GlanceModifier.clickable(openApp()),
                        style = TextStyle(color = MUT, fontSize = 13.sp))
                    return@Shell
                }
                val lines = list.take(grid.shown).chunked(grid.cols)
                // tiles keep their size (at most 96 dp); the group sits in the middle of the space left
                Box(GlanceModifier.fillMaxWidth().defaultWeight().padding(top = if (showTitle) 6.dp else 0.dp, end = if (showTitle) 0.dp else 26.dp),
                    contentAlignment = Alignment.Center) {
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
