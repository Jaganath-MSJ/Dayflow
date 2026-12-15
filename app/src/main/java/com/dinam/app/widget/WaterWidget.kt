package com.dinam.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.util.SizeF
import android.util.TypedValue
import android.widget.RemoteViews
import com.dinam.app.R
import com.dinam.app.data.DEFAULT_WATER_GOAL_ML
import com.dinam.app.data.Repo
import com.dinam.app.data.SettingsRepo
import com.dinam.app.data.WaterRepo
import com.dinam.app.data.routineDay
import com.dinam.app.fmtMl
import com.dinam.app.logError
import com.dinam.app.notify.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/*
 * The Water widget, as plain RemoteViews (Dec 2026; it was a Glance widget). Glance redraws a widget through a
 * WorkManager job when no session is running, and battery savers (seen on a OnePlus: the app frozen or killed in
 * the background) can hold that job back for minutes: the + button seemed to do nothing, or the water was added
 * but the widget kept the old amount. Here the tap and every refresh call AppWidgetManager directly.
 */
object WaterWidget {
    /** Redraws every Water widget now. Called after the + tap, by refreshAll() after any write, and by onUpdate. */
    suspend fun drawAll(ctx: Context) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, WaterReceiver::class.java))
        if (ids.isEmpty()) return
        val p = SettingsRepo.current()
        val views = views(ctx, WaterRepo.ml(routineDay()), WaterRepo.water()?.goal ?: DEFAULT_WATER_GOAL_ML, p.glassMl, p.widgetAlpha)
        mgr.updateAppWidget(ids, views)
    }

    /**
     * One layout per size; Android picks the fitting layout closest to the widget's size. Small and short under 110 dp
     * tall; medium (amount and goal on one line) from 110 dp; the full layout from 160 dp, which it needs (TC-WID-010).
     * The wide entries let a wide, short-ish widget get the layout that fits its height, not the one-line one (TC-WID-009).
     */
    internal fun views(ctx: Context, ml: Int, goal: Int, glass: Int, alpha: Int): RemoteViews {
        val roomForTitle = ctx.resources.configuration.fontScale <= 1.1f   // the title fits at 110 dp only at normal text sizes
        return RemoteViews(mapOf(
        SizeF(40f, 40f) to small(ctx, ml, glass, alpha),
        SizeF(150f, 40f) to short(ctx, ml, glass, alpha, "+$glass"),
        SizeF(220f, 40f) to short(ctx, ml, glass, alpha, ctx.getString(R.string.w_add, fmtMl(glass))),
        // 110–129 dp: the title only at normal text sizes, so the + button always fits; from 130 dp always (14 Dec 2026)
        SizeF(40f, 110f) to medium(ctx, ml, goal, glass, alpha, title = roomForTitle),
        SizeF(140f, 110f) to medium(ctx, ml, goal, glass, alpha, title = roomForTitle),
        SizeF(300f, 110f) to medium(ctx, ml, goal, glass, alpha, title = roomForTitle),
        SizeF(40f, 130f) to medium(ctx, ml, goal, glass, alpha, title = true),
        SizeF(140f, 130f) to medium(ctx, ml, goal, glass, alpha, title = true),
        SizeF(300f, 130f) to medium(ctx, ml, goal, glass, alpha, title = true),
        SizeF(40f, 160f) to tall(ctx, ml, goal, glass, alpha, mlSp = 22f),
        SizeF(140f, 160f) to tall(ctx, ml, goal, glass, alpha, mlSp = 28f),
        SizeF(300f, 160f) to tall(ctx, ml, goal, glass, alpha, mlSp = 28f)))
    }

    /**
     * Text sizes follow the phone's font size up to 1.3×: a widget's size doesn't grow with it, and at 200 % the goal,
     * the bar or the amount were pushed out (TC-WID-022). Font size is drawn in sp, so this scales sp back down.
     */
    private fun RemoteViews.text(ctx: Context, id: Int, sp: Float) {
        val fs = ctx.resources.configuration.fontScale
        setTextViewTextSize(id, TypedValue.COMPLEX_UNIT_SP, if (fs > 1.3f) sp * 1.3f / fs else sp)
    }

    private fun tall(ctx: Context, ml: Int, goal: Int, glass: Int, alpha: Int, mlSp: Float) =
        RemoteViews(ctx.packageName, R.layout.w_water).apply {
            card(alpha)
            setTextViewText(R.id.w_ml, fmtMl(ml)); text(ctx, R.id.w_ml, mlSp)
            setTextViewText(R.id.w_goal, ctx.getString(R.string.w_of, fmtMl(goal))); text(ctx, R.id.w_goal, 12f)
            text(ctx, R.id.w_title, 13f)
            setProgressBar(R.id.w_bar, 1000, (ml * 1000L / maxOf(1, goal)).toInt().coerceIn(0, 1000), false)
            setOnClickPendingIntent(R.id.w_title, Notifier.open(ctx))
            add(ctx, glass, ctx.getString(R.string.w_add, fmtMl(glass)), 14f)
        }

    private fun medium(ctx: Context, ml: Int, goal: Int, glass: Int, alpha: Int, title: Boolean) =
        RemoteViews(ctx.packageName, R.layout.w_water_medium).apply {
            card(alpha)
            // no drop here: "1.25 L of 2 L" must fit one line at large font sizes (TC-WID-010)
            setTextViewText(R.id.w_ml, fmtMl(ml)); text(ctx, R.id.w_ml, 20f)
            setTextViewText(R.id.w_goal, ctx.getString(R.string.w_of, fmtMl(goal))); text(ctx, R.id.w_goal, 12f)
            setProgressBar(R.id.w_bar, 1000, (ml * 1000L / maxOf(1, goal)).toInt().coerceIn(0, 1000), false)
            text(ctx, R.id.w_name, 13f); setViewVisibility(R.id.w_name, if (title) android.view.View.VISIBLE else android.view.View.GONE)
            setOnClickPendingIntent(R.id.w_title, Notifier.open(ctx)); setOnClickPendingIntent(R.id.w_name, Notifier.open(ctx))
            add(ctx, glass, ctx.getString(R.string.w_add, fmtMl(glass)), 13f)
        }

    // a short widget under 220 dp wide gets "+250", so the button leaves the amount room (it hid the "L" at 200 %, TC-WID-022)
    private fun short(ctx: Context, ml: Int, glass: Int, alpha: Int, label: String) = RemoteViews(ctx.packageName, R.layout.w_water_short).apply {
        card(alpha); amount(ctx, ml); add(ctx, glass, label, 13f)
    }

    private fun small(ctx: Context, ml: Int, glass: Int, alpha: Int) = RemoteViews(ctx.packageName, R.layout.w_water_small).apply {
        card(alpha); amount(ctx, ml); add(ctx, glass, "+$glass", 13f)
    }

    private fun RemoteViews.card(alpha: Int) =
        setColorStateList(R.id.w_root, "setBackgroundTintList", ColorStateList.valueOf(widgetBackground(alpha)))
    private fun RemoteViews.amount(ctx: Context, ml: Int) {
        setTextViewText(R.id.w_title, "💧 ${fmtMl(ml)}"); text(ctx, R.id.w_title, 13f); setOnClickPendingIntent(R.id.w_title, Notifier.open(ctx))
    }
    private fun RemoteViews.add(ctx: Context, glass: Int, label: String, sp: Float) {
        setTextViewText(R.id.w_add, label); text(ctx, R.id.w_add, sp)
        setContentDescription(R.id.w_add, ctx.getString(R.string.water_add, fmtMl(glass)))
        setOnClickPendingIntent(R.id.w_add, addIntent(ctx, glass))
    }

    /** The + button: [WaterAddReceiver] (not exported, so other apps can't log water; C7). */
    private fun addIntent(ctx: Context, ml: Int): PendingIntent = PendingIntent.getBroadcast(ctx, REQ_ADD,
        Intent(ctx, WaterAddReceiver::class.java).setAction(ACTION_ADD).putExtra(EXTRA_ML, ml),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    internal const val ACTION_ADD = "com.dinam.app.widget.WATER_ADD"
    internal const val EXTRA_ML = "ml"
    private const val REQ_ADD = 4101
}

/** Runs [block] off the main thread, keeping the broadcast alive until it's done. */
internal fun BroadcastReceiver.work(what: String, block: suspend () -> Unit) {
    val pending = goAsync()
    widgetScope.launch {
        try { block() } catch (e: Exception) { logError(what, e) } finally { pending.finish() }
    }
}
private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** The Water widget's provider (kept under this class name so widgets already on home screens keep working). */
class WaterReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) =
        work("water widget update") { Repo.init(context.applicationContext); WaterWidget.drawAll(context.applicationContext) }
}

/** The Water widget's + button: adds a glass, redraws the widget at once, then waits for the rest to catch up. */
class WaterAddReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != WaterWidget.ACTION_ADD) return
        val app = context.applicationContext
        val ml = intent.getIntExtra(WaterWidget.EXTRA_ML, 0)
        work("water widget add") {
            Repo.init(app)
            if (ml > 0) WaterRepo.addMl(ml) else WaterRepo.addGlasses(1)
            WaterWidget.drawAll(app)   // the widget shows the new amount now, not after the background refresh
            Repo.settle()              // the other widgets and water reminders, before Android may stop the process
        }
    }
}
