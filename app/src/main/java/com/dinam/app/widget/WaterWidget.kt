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
     * One layout per size; Android picks the largest that fits the widget's reported size (the same 110 / 150 dp
     * cut-offs the Glance widget used).
     */
    internal fun views(ctx: Context, ml: Int, goal: Int, glass: Int, alpha: Int): RemoteViews = RemoteViews(mapOf(
        SizeF(40f, 40f) to small(ctx, ml, glass, alpha),
        SizeF(150f, 40f) to short(ctx, ml, glass, alpha),
        SizeF(40f, 110f) to tall(ctx, ml, goal, glass, alpha, mlSp = 22f),
        SizeF(140f, 110f) to tall(ctx, ml, goal, glass, alpha, mlSp = 28f)))

    private fun tall(ctx: Context, ml: Int, goal: Int, glass: Int, alpha: Int, mlSp: Float) =
        RemoteViews(ctx.packageName, R.layout.w_water).apply {
            card(alpha)
            setTextViewText(R.id.w_ml, fmtMl(ml)); setTextViewTextSize(R.id.w_ml, TypedValue.COMPLEX_UNIT_SP, mlSp)
            setTextViewText(R.id.w_goal, ctx.getString(R.string.w_of, fmtMl(goal)))
            setProgressBar(R.id.w_bar, 1000, (ml * 1000L / maxOf(1, goal)).toInt().coerceIn(0, 1000), false)
            setOnClickPendingIntent(R.id.w_title, Notifier.open(ctx))
            add(ctx, glass, ctx.getString(R.string.w_add, fmtMl(glass)))
        }

    private fun short(ctx: Context, ml: Int, glass: Int, alpha: Int) = RemoteViews(ctx.packageName, R.layout.w_water_short).apply {
        card(alpha); amount(ctx, ml); add(ctx, glass, ctx.getString(R.string.w_add, fmtMl(glass)))
    }

    private fun small(ctx: Context, ml: Int, glass: Int, alpha: Int) = RemoteViews(ctx.packageName, R.layout.w_water_small).apply {
        card(alpha); amount(ctx, ml); add(ctx, glass, "+$glass")
    }

    private fun RemoteViews.card(alpha: Int) =
        setColorStateList(R.id.w_root, "setBackgroundTintList", ColorStateList.valueOf(widgetBackground(alpha)))
    private fun RemoteViews.amount(ctx: Context, ml: Int) {
        setTextViewText(R.id.w_title, "💧 ${fmtMl(ml)}"); setOnClickPendingIntent(R.id.w_title, Notifier.open(ctx))
    }
    private fun RemoteViews.add(ctx: Context, glass: Int, label: String) {
        setTextViewText(R.id.w_add, label)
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
