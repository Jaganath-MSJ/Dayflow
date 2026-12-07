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

/** The app icon and launch screen follow Settings › Look, not only the phone's dark mode (Dec 2026). */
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
        val end = System.currentTimeMillis() + 5_000
        while (!ok()) { assertTrue(what, System.currentTimeMillis() < end); Thread.sleep(100) }
    }

    @Test fun followThePhoneIsTheOnlyIconByDefault() {
        assertEquals(listOf("com.dinam.app.LauncherFollow"), launchers())
    }

    @Test fun darkThemeUsesTheDarkIconAndDarkLaunchScreen() {
        AppLook.apply(ctx, Theme.Dark)
        assertEquals(listOf("com.dinam.app.LauncherDark"), launchers())
        waitFor("the app's resources are in night mode") { night() }
    }

    @Test fun lightThemeUsesTheLightIconAndLightLaunchScreen() {
        AppLook.apply(ctx, Theme.Dark); waitFor("dark first") { night() }
        AppLook.apply(ctx, Theme.Light)
        assertEquals(listOf("com.dinam.app.LauncherLight"), launchers())
        waitFor("the app's resources are in day mode") { !night() }
    }

    /** Changing the setting is enough: the app applies it (DinamApp), also after a restore. */
    @Test fun changingTheSettingSwitchesTheIcon() = runBlocking {
        SettingsRepo.store.theme(Theme.Dark)
        waitFor("the dark icon after the setting changes") { launchers() == listOf("com.dinam.app.LauncherDark") }
        assertEquals(Theme.Dark, AppLook.current(ctx))
    }
}
