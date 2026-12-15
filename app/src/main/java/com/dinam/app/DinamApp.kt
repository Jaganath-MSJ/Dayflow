package com.dinam.app

import android.app.Application
import androidx.core.content.edit
import com.dinam.app.data.Prefs
import com.dinam.app.data.Repo
import com.dinam.app.data.SettingsRepo
import com.dinam.app.notify.Notifier
import com.dinam.app.notify.schedule
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DinamApp : Application() {
    /**
     * The widgets size their text from the font size when they're drawn (WaterWidget, at most 1.3×), so a change of
     * the phone's font size redraws them: while the app runs, and at its next start (TC-WID-022).
     */
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig); redrawWidgetsIfFontChanged()
    }
    private fun redrawWidgetsIfFontChanged() {
        val fs = resources.configuration.fontScale; val sp = getSharedPreferences("widgets", MODE_PRIVATE)
        val before = sp.getFloat("font_scale", -1f)
        if (before == fs) return
        sp.edit { putFloat("font_scale", fs) }
        if (before < 0f) return   // the first start: nothing drawn with another size yet
        scope.launch { Repo.init(this@DinamApp); com.dinam.app.widget.refreshAll(this@DinamApp) }
    }

    // a start-up failure is logged and kept in Repo.problem (the app then shows the database problem screen), not a crash (A6)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> logError("start-up", e) })
    override fun onCreate() {
        super.onCreate()
        Repo.effects = AndroidEffects(this)      // widgets, notifications and alarms after writes (A2)
        Repo.setup(this)                         // handles only; UI flows can subscribe immediately
        redrawWidgetsIfFontChanged()
        scope.launch {
            // once per process, off the main thread (A7): channels, the periodic passes, then seeding and the daily roll
            Notifier.init(this@DinamApp); schedule(this@DinamApp)
            Repo.init(this@DinamApp)
            runCatching { com.dinam.app.data.BackupRepo.finishImport(this@DinamApp) }.onFailure { logError("finish import", it) }
            // the launch screen follows Settings › Look (AppLook), also after a backup is restored
            launch { SettingsRepo.flow.map { it.theme }.distinctUntilChanged().collect { AppLook.apply(this@DinamApp, it) } }
            // a change to a setting that reminders or widgets use re-plans them now, not at the next 15-minute pass (B4)
            SettingsRepo.flow.map { it.planned() }.distinctUntilChanged().drop(1).collect { Repo.touch() }
        }
    }
}

/** The settings reminders and widgets are planned from (not the name, welcome answers or bookkeeping). */
private fun Prefs.planned() = listOf(notifications, quietSleep, wake, sleep, waterInterval, glassMl, morningOn, morningAt, morningParts,
    wrapUpOn, wrapUpAt, beforeBedOn, beforeBedMin, liveLock, liveLate, exactMedAlarms, widgetAlpha, dayTypesOn, usualWeek)

/** The Android side of [com.dinam.app.data.SideEffects]: Glance widgets, notifications and WorkManager. */
private class AndroidEffects(private val app: Application) : com.dinam.app.data.SideEffects {
    override suspend fun afterWrite() { com.dinam.app.widget.refreshAll(app); com.dinam.app.notify.refresh(app) }
    override fun cancelReminder(key: String) = Notifier.cancel(app, key)
    override fun wakeLater(key: String, minutes: Int) = com.dinam.app.notify.runAfter(app, key, minutes)
}
