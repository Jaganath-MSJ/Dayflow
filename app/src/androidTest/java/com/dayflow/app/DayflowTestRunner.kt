package com.dayflow.app

import android.app.Application
import androidx.test.runner.AndroidJUnitRunner
import com.dayflow.app.data.Repo

/**
 * Points [Repo] at an in-memory database and a separate settings file *before* the Application starts, so
 * instrumented tests (which call Repo.resetAll) can never wipe the data of the app installed on the phone (ISS-33).
 */
class DayflowTestRunner : AndroidJUnitRunner() {
    override fun callApplicationOnCreate(app: Application) {
        Repo.setupForTests(app)
        // UI tests start on Today, not the welcome screens
        kotlinx.coroutines.runBlocking { com.dayflow.app.data.SettingsRepo.store.welcome(true, emptyList()) }
        super.callApplicationOnCreate(app)
    }
}
