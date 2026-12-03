package com.dayflow.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.dayflow.app.ui.screens.DbProblemScreen
import com.dayflow.app.data.Theme
import androidx.core.content.ContextCompat
import com.dayflow.app.notify.Open
import com.dayflow.app.ui.nav.Route
import com.dayflow.app.ui.nav.UiSheet
import com.dayflow.app.notify.runNow
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.dayflow.app.data.Repo
import com.dayflow.app.ui.Vm
import com.dayflow.app.ui.design.DfTheme
import com.dayflow.app.ui.nav.AppShell

/** The longest the launch screen waits for the settings. */
private const val SPLASH_MAX_MS = 800L

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // the launch screen stays until the settings are loaded, so the first frame already has the chosen theme (P7);
        // never longer than SPLASH_MAX_MS
        val shown = android.os.SystemClock.uptimeMillis()
        installSplashScreen().setKeepOnScreenCondition { !vm.ready && android.os.SystemClock.uptimeMillis() - shown < SPLASH_MAX_MS }
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Notification channels and the periodic passes are set up once per process, in DayflowApp (A7). A reminder
        // pass runs when the app is opened, not on every rotation (WorkManager runs it off the main thread); the
        // notification permission is asked only from "Turn on reminders" (Settings › Reminders, the welcome screens).
        if (savedInstanceState == null) {
            runNow(this)
            handleIntent(intent)   // don't repeat the action on recreation
        }
        setContent {
            val dark = when (vm.prefs.value.theme) { Theme.Light -> false; Theme.Dark -> true; Theme.Follow -> isSystemInDarkTheme() }
            val problem by Repo.problem.collectAsState()
            DfTheme(dark) { problem?.let { DbProblemScreen(it) { finishAndRemoveTask() } } ?: AppShell(vm) }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }

    /** A notification, widget or shortcut opened the app: start a routine, or open a page (see notify.Open). */
    private fun handleIntent(i: Intent) {
        val id = i.getStringExtra("moment"); val open = i.getStringExtra("open"); val arg = i.getStringExtra("arg").orEmpty()
        i.removeExtra("moment"); i.removeExtra("open")
        if (!id.isNullOrBlank()) { vm.startRoutine(id); return }
        when (open) {
            Open.WRAP -> { vm.nav.selectTab(Route.Tab.Today); vm.nav.open(Route.WrapUp) }
            Open.RUNNER -> vm.runner = true
            Open.KIND -> { vm.nav.selectTab(Route.Tab.Today); vm.uiSheet = UiSheet.Kind(arg.ifEmpty { com.dayflow.app.data.routineDay() }) }
            Open.TASK -> vm.uiSheet = UiSheet.TaskView(arg, canEdit = false)
            Open.TODAY -> vm.nav.selectTab(Route.Tab.Today)
            Open.NEW_TASK -> { vm.nav.selectTab(Route.Tab.Today); vm.nav.open(Route.TaskEdit(null)) }
            // the shortcut can arrive before Vm has loaded, so read the database directly
            Open.NEXT -> lifecycleScope.launch {
                Repo.init(applicationContext)
                val next = com.dayflow.app.widget.nextRoutine()
                if (next != null) vm.startRoutine(next.id) else vm.nav.selectTab(Route.Tab.Today)
            }
        }
    }
}
