package com.dinam.app.widget

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.dinam.app.MainActivity

/**
 * Every way Dinam opens itself: notifications, widgets and the "Start the next routine" / "Add a task" app-icon
 * shortcuts (no UI).
 * - Shortcuts: Android starts static shortcuts with "clear task", which closed whatever Dinam had open, an unsaved
 *   task editor included (TC-SHC-010). This passes them on to the Dinam already open; the new page opens on top.
 * - Starting a routine: MainActivity has to be exported (it's the launcher icon), so any app could open it asking to
 *   start a routine (TC-SEC-004). This activity isn't exported, so only Dinam's own notifications, widgets and
 *   shortcuts reach it, and it adds [LaunchToken]; MainActivity starts a routine only with that token.
 */
class OpenShortcutActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, MainActivity::class.java).replaceExtras(intent.extras).putExtra(LaunchToken.EXTRA, LaunchToken.value)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        finish()
    }
}

/** A secret that exists only in this app's memory: proof that an intent came through [OpenShortcutActivity]. */
object LaunchToken {
    const val EXTRA = "dinam_launch"
    val value: String = java.util.UUID.randomUUID().toString()
    fun trusted(i: Intent) = i.getStringExtra(EXTRA) == value
}
