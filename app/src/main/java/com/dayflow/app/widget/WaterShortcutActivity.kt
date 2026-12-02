package com.dayflow.app.widget

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.dayflow.app.R
import com.dayflow.app.data.Repo
import com.dayflow.app.data.SettingsRepo
import com.dayflow.app.data.WaterRepo
import com.dayflow.app.data.routineDay
import com.dayflow.app.fmtMl
import kotlinx.coroutines.launch

/** The "Add water" app-icon shortcut: adds your glass and shows a toast, without opening the app (no UI). */
class WaterShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            Repo.init(applicationContext)
            val glass = SettingsRepo.current().glassMl
            WaterRepo.addMl(glass)
            Repo.settle()   // widgets and reminders updated before the activity (and maybe the process) goes
            Toast.makeText(applicationContext, getString(R.string.sc_water_added, fmtMl(glass), fmtMl(WaterRepo.ml(routineDay()))), Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
