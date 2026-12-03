package com.dayflow.app

import android.app.Application
import com.dayflow.app.data.Prefs
import com.dayflow.app.data.Repo
import com.dayflow.app.data.SettingsRepo
import com.dayflow.app.notify.Notifier
import com.dayflow.app.notify.schedule
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DayflowApp : Application() {
    // a start-up failure is logged and kept in Repo.problem (the app then shows the database problem screen), not a crash (A6)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CoroutineExceptionHandler { _, e -> logError("start-up", e) })
    override fun onCreate() {
        super.onCreate()
        Repo.effects = AndroidEffects(this)      // widgets, notifications and alarms after writes (A2)
        Repo.setup(this)                         // handles only; UI flows can subscribe immediately
        scope.launch {
            // once per process, off the main thread (A7): channels, the periodic passes, then seeding and the daily roll
            Notifier.init(this@DayflowApp); schedule(this@DayflowApp)
            Repo.init(this@DayflowApp)
            // a change to a setting that reminders or widgets use re-plans them now, not at the next 15-minute pass (B4)
            SettingsRepo.flow.map { it.planned() }.distinctUntilChanged().drop(1).collect { Repo.touch() }
        }
    }
}

/** The settings reminders and widgets are planned from (not the name, welcome answers or bookkeeping). */
private fun Prefs.planned() = listOf(notifications, quietSleep, wake, sleep, waterInterval, glassMl, morningOn, morningAt, morningParts,
    wrapUpOn, wrapUpAt, beforeBedOn, beforeBedMin, liveLock, liveLate, exactMedAlarms, widgetAlpha, dayTypesOn, usualWeek)

/** The Android side of [com.dayflow.app.data.SideEffects]: Glance widgets, notifications and WorkManager. */
private class AndroidEffects(private val app: Application) : com.dayflow.app.data.SideEffects {
    override suspend fun afterWrite() { com.dayflow.app.widget.refreshAll(app); com.dayflow.app.notify.refresh(app) }
    override fun cancelReminder(key: String) = Notifier.cancel(app, key)
    override fun wakeLater(key: String, minutes: Int) = com.dayflow.app.notify.runAfter(app, key, minutes)
}
