package com.dinam.app.widget

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.dinam.app.MainActivity

/**
 * The "Start the next routine" and "Add a task" app-icon shortcuts. Android starts static shortcuts with "clear task",
 * which closed whatever Dinam had open, an unsaved task editor included (TC-SHC-010). This passes the shortcut on to
 * the Dinam already open, so its pages stay and the new one opens on top (Back returns to the draft). No UI.
 */
class OpenShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java).replaceExtras(intent.extras)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}
