package com.dinam.app

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dinam.app.data.Repo
import com.dinam.app.data.SettingsRepo
import com.dinam.app.data.Theme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The launch screen and colours follow Settings › Look; the app icon follows the phone's light or dark mode and is
 * never switched, which closed the app and removed its home-screen shortcut (Dec 2026).
 */
@RunWith(AndroidJUnit4::class)
class AppLookTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Before fun reset() = runBlocking { Repo.init(ctx); AppLook.apply(ctx, Theme.Follow) }
    @After fun back() = runBlocking { SettingsRepo.store.theme(Theme.Follow); AppLook.apply(ctx, Theme.Follow) }

    /** The launcher entries the phone shows for Dinam right now. */
    private fun launchers() = ctx.packageManager.queryIntentActivities(
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(ctx.packageName), 0).map { it.activityInfo.name }
    private fun night() = ctx.applicationContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    private fun waitFor(what: String, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + 10_000
        while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(100) }
    }

    @Test fun oneLauncherIconTheMainScreen() {
        assertEquals(listOf("com.dinam.app.MainActivity"), launchers())
    }

    // The theme is set the way Settings › Look sets it: the stored setting, which the app applies (DinamApp). Calling
    // AppLook.apply directly raced the app's own first apply of the stored theme at start-up (Dec 2026)
    @Test fun darkThemeUsesTheDarkLaunchScreen() = runBlocking {
        SettingsRepo.store.theme(Theme.Dark)
        waitFor("the app's resources are in night mode") { night() }
    }

    @Test fun lightThemeUsesTheLightLaunchScreen() = runBlocking {
        SettingsRepo.store.theme(Theme.Dark); waitFor("dark first") { night() }
        SettingsRepo.store.theme(Theme.Light)
        waitFor("the app's resources are in day mode") { !night() }
    }

    /** Changing the theme with the app open keeps it open and leaves the icon alone. */
    @Test fun changingTheSettingKeepsTheAppOpenAndTheIcon() = runBlocking {
        val app = androidx.test.core.app.ActivityScenario.launch(MainActivity::class.java)
        SettingsRepo.store.theme(Theme.Dark)
        waitFor("the app's resources are in night mode") { night() }
        Thread.sleep(1_000)
        app.onActivity { assertFalse("the screen is still open", it.isFinishing) }
        app.moveToState(androidx.lifecycle.Lifecycle.State.CREATED)
        Thread.sleep(1_000)
        assertEquals(listOf("com.dinam.app.MainActivity"), launchers())
        app.close()
    }
}
