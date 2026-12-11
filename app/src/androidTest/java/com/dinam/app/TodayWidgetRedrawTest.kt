package com.dinam.app

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dinam.app.data.*
import com.dinam.app.widget.TodayReceiver
import com.dinam.app.widget.refreshAll
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Today widget is drawn in the app's own process on every refresh, not through Glance's WorkManager session,
 * so changes show at once and its buttons still work (Dec 2026, OnePlus battery saver).
 */
@RunWith(AndroidJUnit4::class)
class TodayWidgetRedrawTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: AppWidgetHost
    private lateinit var view: AppWidgetHostView
    private var id = 0
    private val px get() = (300 * ctx.resources.displayMetrics.density).toInt() to (250 * ctx.resources.displayMetrics.density).toInt()

    @Before fun place() = runBlocking {
        Repo.init(ctx); Repo.resetAll(); Repo.settle()
        ins.uiAutomation.executeShellCommand("appwidget grantbind --package ${ctx.packageName}").close()
        Thread.sleep(300)
        ins.runOnMainSync {
            host = AppWidgetHost(ctx, 7302).also { it.startListening() }
            id = host.allocateAppWidgetId()
            val mgr = AppWidgetManager.getInstance(ctx)
            assertTrue("bind allowed", mgr.bindAppWidgetIdIfAllowed(id, ComponentName(ctx, TodayReceiver::class.java)))
            view = host.createView(ctx, id, mgr.getAppWidgetInfo(id))
            // two sizes (portrait and landscape), as home screens report them: one size hid the Dec 2026 bug where
            // Android refused the in-app redraw ("Expected RemoteViews to have ideal size")
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(300f, 250f), SizeF(500f, 200f)))
        }
    }
    @After fun remove() = ins.runOnMainSync { host.deleteAppWidgetId(id); host.stopListening() }

    private fun laidOut(block: (View) -> Unit) = ins.runOnMainSync {
        val (w, h) = px
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h); block(view)
    }
    private fun texts(): List<String> {
        val out = mutableListOf<String>()
        fun walk(v: View) { if (v is TextView) out += v.text.toString(); if (v is ViewGroup) (0 until v.childCount).forEach { walk(v.getChildAt(it)) } }
        laidOut { walk(it) }
        return out
    }
    private fun waitText(t: String, ms: Long = 3_000) {
        val end = System.currentTimeMillis() + ms
        while (texts().none { t in it }) { assertTrue("widget shows \"$t\": ${texts()}", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    @Test fun aTaskAddedInTheAppShowsAtOnceAndItsTickWorks() = runBlocking {
        dao.putTask(Task("t1", "Pay rent", TaskKind.Note, routineDay(), null, null, Repeat.None, false, false, null, nowMs(), 0))
        Repo.touch(); Repo.settle()
        waitText("Pay rent")
        // tap the task's row on the widget as drawn in-process: its button must still reach TaskToggle
        laidOut { root ->
            fun find(v: View): View? { if (v is TextView && "Pay rent" in v.text) return v; if (v is ViewGroup) (0 until v.childCount).forEach { i -> find(v.getChildAt(i))?.let { return it } }; return null }
            var v: View? = find(root)
            while (v != null && !v.hasOnClickListeners()) v = v.parent as? View
            assertNotNull("the task row is clickable", v); v!!.performClick()
        }
        val end = System.currentTimeMillis() + 5_000
        while (!dao.tasksOnce().single().done) { assertTrue("the widget tick reached the app", System.currentTimeMillis() < end); Thread.sleep(100) }
    }

    @Test fun refreshDrawsWithoutStartingAGlanceSessionJob() = runBlocking {
        val wm = androidx.work.WorkManager.getInstance(ctx)
        wm.cancelAllWork().result.get()
        refreshAll(ctx)
        waitText("Today")
        val glanceJobs = wm.getWorkInfosByTag("androidx.glance.session.SessionWorker").get().filter { !it.state.isFinished && it.initialDelayMillis < 60_000 }   // not Glance's 10-year placeholder job
        assertTrue("no Glance session job was needed: $glanceJobs", glanceJobs.isEmpty())
    }

    private val dao get() = Repo.dao
}
