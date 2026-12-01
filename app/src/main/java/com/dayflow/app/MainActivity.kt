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
import androidx.compose.foundation.isSystemInDarkTheme
import com.dayflow.app.data.Theme
import androidx.core.content.ContextCompat
import com.dayflow.app.notify.Notifier
import com.dayflow.app.notify.runNow
import com.dayflow.app.notify.schedule
import com.dayflow.app.ui.Vm
import com.dayflow.app.ui.design.DfTheme
import com.dayflow.app.ui.nav.AppShell

class MainActivity : ComponentActivity() {
    private val vm: Vm by viewModels()
    private val notifPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Notifier.init(this); schedule(this); runNow(this)
        // POST_NOTIFICATIONS only exists on Android 13+; on Android 12 notifications are allowed without asking.
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            notifPerm.launch(Manifest.permission.POST_NOTIFICATIONS)
        if (savedInstanceState == null) handleIntent(intent)  // don't restart the moment on recreation
        setContent {
            val dark = when (vm.prefs.value.theme) { Theme.Light -> false; Theme.Dark -> true; Theme.Follow -> isSystemInDarkTheme() }
            DfTheme(dark) { AppShell(vm) }
        }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); handleIntent(intent) }
    private fun handleIntent(i: Intent) {
        val id = i.getStringExtra("moment")
        i.removeExtra("moment")
        if (!id.isNullOrBlank()) vm.startMoment(id)
    }
}
