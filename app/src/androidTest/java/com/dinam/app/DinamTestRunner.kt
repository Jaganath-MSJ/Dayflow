package com.dinam.app

import android.app.Application
import androidx.test.runner.AndroidJUnitRunner
import com.dinam.app.data.Repo

/**
 * Points [Repo] at an in-memory database and a separate settings file *before* the Application starts, so
 * instrumented tests (which call Repo.resetAll) can never wipe the data of the app installed on the phone (ISS-33).
 */
class DinamTestRunner : AndroidJUnitRunner() {
    override fun callApplicationOnCreate(app: Application) {
        TestClock.reset()   // a fixed time of day for every test (see TestClock)
        Repo.setupForTests(app)
        // WorkManager's reminder passes would run at the real time, in the middle of whatever test is running, and
        // post or clear its notifications. Tests run passes themselves (runReminders); queued work is still recorded.
        androidx.work.testing.WorkManagerTestInitHelper.initializeTestWorkManager(app, androidx.work.Configuration.Builder()
            .setExecutor(androidx.work.testing.SynchronousExecutor()).setWorkerFactory(NoBackgroundPasses).build())
        // UI tests start on Today, not the welcome screens
        kotlinx.coroutines.runBlocking { com.dinam.app.data.SettingsRepo.store.welcome(true, emptyList()) }
        super.callApplicationOnCreate(app)
    }
}

/** Every queued pass finishes at once without doing anything (see [DinamTestRunner]). */
private object NoBackgroundPasses : androidx.work.WorkerFactory() {
    override fun createWorker(appContext: android.content.Context, workerClassName: String, workerParameters: androidx.work.WorkerParameters) =
        object : androidx.work.Worker(appContext, workerParameters) { override fun doWork() = Result.success() }
}
