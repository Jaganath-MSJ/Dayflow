package com.dinam.app

import android.app.UiModeManager
import android.content.Context
import androidx.core.content.edit
import com.dinam.app.data.Theme

/**
 * Makes the launch screen and window colours follow Settings › Look, not only the phone's dark mode (Dec 2026), by
 * setting the app's own night mode, so values-night follows the app's theme. Inside the app, Compose already uses
 * the setting (MainActivity).
 *
 * The app icon is not switched with it: it follows the phone's light or dark mode (mipmap-anydpi/ic_launcher.xml).
 * Switching launcher icons closed the app and removed its home-screen shortcut.
 */
object AppLook {
    fun apply(ctx: Context, t: Theme) {
        val prefs = ctx.getSharedPreferences("app_look", Context.MODE_PRIVATE)
        if (prefs.getString("night", null) == t.name) return   // not on every start
        ctx.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(when (t) {
            Theme.Follow -> UiModeManager.MODE_NIGHT_AUTO; Theme.Light -> UiModeManager.MODE_NIGHT_NO; Theme.Dark -> UiModeManager.MODE_NIGHT_YES
        })
        prefs.edit { putString("night", t.name) }
    }
}
