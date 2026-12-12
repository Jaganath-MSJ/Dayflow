package com.dinam.app.widget

import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.dinam.app.R
import com.dinam.app.data.Repo
import com.dinam.app.data.SettingsRepo
import com.dinam.app.data.WaterRepo
import com.dinam.app.data.routineDay
import com.dinam.app.fmtMl
import kotlinx.coroutines.launch

/** The "Add water" app-icon shortcut: adds your glass and shows a toast, without opening the app (no UI). */
class WaterShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lifecycleScope.launch {
            // the data can't be opened (or has no water): the app shows what's wrong instead of a crash or a wrong
            // "Added 250 ml" (TC-SHC-013)
            if (runCatching { Repo.init(applicationContext) }.isFailure || WaterRepo.water() == null) {
                startActivity(android.content.Intent(this@WaterShortcutActivity, com.dinam.app.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); finish(); return@launch
            }
            val glass = SettingsRepo.current().glassMl
            WaterRepo.addMl(glass)
            Repo.settle()   // widgets and reminders updated before the activity (and maybe the process) goes
            Toast.makeText(applicationContext, getString(R.string.sc_water_added, fmtMl(glass), fmtMl(WaterRepo.ml(routineDay()))), Toast.LENGTH_SHORT).show()
            finish()
        }
    }
}
