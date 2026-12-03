package com.dayflow.app.ui.screens

import androidx.core.net.toUri
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dayflow.app.R
import com.dayflow.app.data.SettingsRepo
import com.dayflow.app.ui.Vm
import com.dayflow.app.ui.design.*

/**
 * Settings › Reminders (RELEASE_1.1.0 §9, §14): on/off (the only place, with the welcome screens, that asks for the
 * notification permission), quiet while you sleep, running routines, habits left before bed, and the battery guide.
 * "Don't allow" breaks nothing: the app works, it just can't notify.
 */
@Composable
fun RemindersSettings(vm: Vm) {
    val ctx = LocalContext.current; val p = vm.prefs.value
    var allowed by remember { mutableStateOf(NotificationManagerCompat.from(ctx).areNotificationsEnabled()) }
    LifecycleResumeEffect(Unit) { allowed = NotificationManagerCompat.from(ctx).areNotificationsEnabled(); onPauseOrDispose { } }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        allowed = ok || NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        vm.act { SettingsRepo.store.notifications(true) }
    }
    fun turnOn() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
        else vm.act { SettingsRepo.store.notifications(true) }
    }
    val openAndroid = { ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)) }
    Column(Modifier.fillMaxSize()) {
        DfTopBar(stringResource(R.string.settings_reminders), onBack = { vm.nav.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xxl)) {
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                DfSwitchRow(stringResource(R.string.rem_on), p.notifications && allowed,
                    { on -> if (on) turnOn() else vm.act { SettingsRepo.store.notifications(false) } },
                    subtitle = stringResource(R.string.rem_on_sub), divider = !allowed && p.notifications)
                if (!allowed && p.notifications) {
                    Text(stringResource(R.string.rem_blocked), style = Df.type.caption, color = Df.colors.alert, modifier = Modifier.padding(top = Space.s))
                    DfTextButton(stringResource(R.string.rem_open_android), openAndroid)
                }
            }
            Spacer(Modifier.height(Space.m))
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                DfSwitchRow(stringResource(R.string.rem_quiet), p.quietSleep, { vm.act { SettingsRepo.store.quietSleep(it) } },
                    subtitle = stringResource(R.string.rem_quiet_sub), divider = false)
            }
            SecHead(stringResource(R.string.rem_running))
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                DfSwitchRow(stringResource(R.string.rem_lock), p.liveLock, { vm.act { SettingsRepo.store.live(it, p.liveLate) } },
                    subtitle = stringResource(R.string.rem_lock_sub))
                DfSwitchRow(stringResource(R.string.rem_late), p.liveLate, { vm.act { SettingsRepo.store.live(p.liveLock, it) } },
                    subtitle = stringResource(R.string.rem_late_sub), divider = false)
            }
            SecHead(stringResource(R.string.rem_before_bed))
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                DfSwitchRow(stringResource(R.string.rem_bed), p.beforeBedOn, { vm.act { SettingsRepo.store.beforeBed(it, p.beforeBedMin) } },
                    subtitle = stringResource(R.string.rem_bed_sub), divider = false)
                // short labels under a heading, so the three choices stay on one line
                if (p.beforeBedOn) {
                    Text(stringResource(R.string.rem_bed_when), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(bottom = Space.xs))
                    DfSegmented(listOf(15, 30, 60).map { it to (if (it % 60 == 0) stringResource(R.string.wa_h,
                        "${it / 60}") else stringResource(R.string.wa_min, it)) },
                        p.beforeBedMin, { vm.act { SettingsRepo.store.beforeBed(true, it) } }, Modifier.padding(bottom = Space.s))
                }
            }
            SecHead(stringResource(R.string.rem_battery))
            DfCard {
                Text(stringResource(R.string.rem_battery_body), style = Df.type.body, color = Df.colors.ink)
                Text(stringResource(when (Build.MANUFACTURER.lowercase()) {
                    "xiaomi", "redmi", "poco" -> R.string.rem_battery_xiaomi; "samsung" -> R.string.rem_battery_samsung
                    "oppo", "realme", "oneplus" -> R.string.rem_battery_oppo; "vivo", "iqoo" -> R.string.rem_battery_vivo
                    else -> R.string.rem_battery_other }), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
                DfButton(stringResource(R.string.rem_open_battery), {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }
                        .onFailure { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            ("package:" + ctx.packageName).toUri())) }
                }, Modifier.padding(top = Space.m), kind = DfButtonKind.Secondary)
            }
        }
    }
}
