package com.dinam.app

import android.app.UiModeManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.dinam.app.data.Theme

/**
 * Makes the parts Android draws itself follow Settings › Look, not only the phone's dark mode (Dec 2026):
 * - the app icon: one launcher alias per choice (AndroidManifest.xml), exactly one enabled;
 * - the launch screen and window colours: the app's own night mode, so values-night follows the app's theme.
 * Inside the app, Compose already uses the setting (MainActivity).
 */
object AppLook {
    private fun alias(t: Theme) = when (t) { Theme.Follow -> "LauncherFollow"; Theme.Light -> "LauncherLight"; Theme.Dark -> "LauncherDark" }
    private fun component(ctx: Context, t: Theme) = ComponentName(ctx.packageName, "com.dinam.app." + alias(t))

    /** The launcher entry that is on now (the manifest default is Follow). */
    fun current(ctx: Context): Theme = Theme.entries.firstOrNull { enabled(ctx, it) } ?: Theme.Follow

    private fun enabled(ctx: Context, t: Theme) = when (ctx.packageManager.getComponentEnabledSetting(component(ctx, t))) {
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> t == Theme.Follow
        else -> false
    }

    /** Applies [t]. Does nothing when it's already applied, so the launcher icon isn't touched on every start. */
    fun apply(ctx: Context, t: Theme) {
        if (enabled(ctx, t) && Theme.entries.none { it != t && enabled(ctx, it) }) return
        ctx.getSystemService(UiModeManager::class.java)?.setApplicationNightMode(when (t) {
            Theme.Follow -> UiModeManager.MODE_NIGHT_AUTO; Theme.Light -> UiModeManager.MODE_NIGHT_NO; Theme.Dark -> UiModeManager.MODE_NIGHT_YES
        })
        val pm = ctx.packageManager
        // the new one first, so there's never a moment with no launcher entry
        pm.setComponentEnabledSetting(component(ctx, t), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        Theme.entries.filter { it != t }.forEach {
            pm.setComponentEnabledSetting(component(ctx, it), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        }
    }
}
