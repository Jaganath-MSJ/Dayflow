package com.dinam.app

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dinam.app.data.Repo
import com.dinam.app.data.WaterRepo
import com.dinam.app.widget.WaterAddReceiver
import com.dinam.app.widget.WaterReceiver
import com.dinam.app.widget.WaterWidget
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Water widget shows a new amount straight away, from its + button and from the app (Dec 2026): it redraws
 * itself directly, not through a WorkManager job that battery savers can hold back (seen on a OnePlus).
 */
@RunWith(AndroidJUnit4::class)
class WaterWidgetTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()
    private val ins = InstrumentationRegistry.getInstrumentation()
    private lateinit var host: AppWidgetHost
    private lateinit var view: AppWidgetHostView
    private var id = 0

    @Before fun place() = runBlocking {
        Repo.init(ctx); Repo.resetAll(); Repo.settle()
        ins.uiAutomation.executeShellCommand("appwidget grantbind --package ${ctx.packageName}").close()
        Thread.sleep(300)
        ins.runOnMainSync {
            host = AppWidgetHost(ctx, 7301).also { it.startListening() }
            id = host.allocateAppWidgetId()
            val mgr = AppWidgetManager.getInstance(ctx)
            assertTrue("bind allowed", mgr.bindAppWidgetIdIfAllowed(id, ComponentName(ctx, WaterReceiver::class.java)))
            view = host.createView(ctx, id, mgr.getAppWidgetInfo(id))
            view.updateAppWidgetSize(Bundle(), listOf(SizeF(180f, 180f)))   // 164 dp inside the host's 8 dp padding: the full layout
        }
        WaterWidget.drawAll(ctx)
        waitText("0 ml")
    }
    @After fun remove() = ins.runOnMainSync { host.deleteAppWidgetId(id); host.stopListening() }

    /** The size the widget is laid out at (dp): the host picks the layout from it. */
    private var w = 180; private var h = 180
    private fun texts(): List<String> {
        val out = mutableListOf<String>()
        fun walk(v: View) { if (v is TextView) out += v.text.toString(); if (v is ViewGroup) (0 until v.childCount).forEach { walk(v.getChildAt(it)) } }
        ins.runOnMainSync {
            // a real 180 × 180 dp layout, so Android picks the full-size Water layout (the host shows the smallest until laid out)
            val d = ctx.resources.displayMetrics.density; val pw = (w * d).toInt(); val ph = (h * d).toInt()
            view.measure(View.MeasureSpec.makeMeasureSpec(pw, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(ph, View.MeasureSpec.EXACTLY))
            view.layout(0, 0, pw, ph); walk(view)
        }
        return out
    }
    private fun waitText(t: String, ms: Long = 3_000) {
        val end = System.currentTimeMillis() + ms
        while (t !in texts()) { assertTrue("widget shows \"$t\": ${texts()}", System.currentTimeMillis() < end); Thread.sleep(50) }
    }

    @Test fun plusButtonAddsAndRedrawsAtOnce() {
        ctx.sendBroadcast(Intent(ctx, WaterAddReceiver::class.java).setAction("com.dinam.app.widget.WATER_ADD").putExtra("ml", 250))
        waitText("250 ml")
        assertEquals(250, runBlocking { WaterRepo.ml() })
        assertTrue("the + button says the glass: ${texts()}", "+250 ml" in texts())
    }

    @Test fun waterAddedInTheAppShowsOnTheWidget() = runBlocking {
        WaterRepo.addMl(500); Repo.settle()
        waitText("500 ml")
    }

    /** 110–159 dp tall: the medium layout, with the goal and the bar (they were clipped in the full layout, TC-WID-010). */
    @Test fun aMediumHeightWidgetShowsTheGoalAndBar() {
        w = 160; h = 130
        ins.runOnMainSync { view.updateAppWidgetSize(Bundle(), listOf(SizeF(160f, 130f))) }   // about 144 × 114 dp inside the padding
        runBlocking { WaterWidget.drawAll(ctx) }
        waitText("0 ml"); assertTrue("of the goal: ${texts()}", texts().any { it.startsWith("of ") })
    }

    /** Another app can't log water through the + button's receiver. */
    @Test fun addReceiverIsNotExported() {
        val info = ctx.packageManager.getReceiverInfo(ComponentName(ctx, WaterAddReceiver::class.java), 0)
        assertFalse(info.exported)
    }
}
