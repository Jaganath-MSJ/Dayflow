package com.dayflow.app

import android.app.Application
import com.dayflow.app.data.Prefs
import com.dayflow.app.data.Repo
import com.dayflow.app.data.SettingsRepo
import com.dayflow.app.notify.Notifier
import com.dayflow.app.notify.schedule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class DayflowApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onCreate() {
        super.onCreate()
        Repo.setup(this)                         // handles only; UI flows can subscribe immediately
        scope.launch {
            Repo.init(this@DayflowApp)           // seeding + daily roll off the main thread
            // a change to a setting that reminders or widgets use re-plans them now, not at the next 15-minute pass (B4)
            SettingsRepo.flow.map { it.planned() }.distinctUntilChanged().drop(1).collect { Repo.touch() }
        }
        Notifier.init(this); schedule(this)
    }
}

/** The settings reminders and widgets are planned from (not the name, welcome answers or bookkeeping). */
private fun Prefs.planned() = listOf(notifications, quietSleep, wake, sleep, waterInterval, glassMl, morningOn, morningAt, morningParts,
    wrapUpOn, wrapUpAt, beforeBedOn, beforeBedMin, liveLock, liveLate, exactMedAlarms, widgetAlpha, dayTypesOn, usualWeek)
