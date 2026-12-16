package com.dinam.app.ui.screens

import kotlinx.coroutines.flow.first

import androidx.core.net.toUri
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.dinam.app.*
import com.dinam.app.R
import com.dinam.app.data.*
import androidx.compose.runtime.saveable.rememberSaveable
import com.dinam.app.ui.Vm
import com.dinam.app.ui.MedicineDraftSaver
import com.dinam.app.ui.TimesDraftSaver
import com.dinam.app.ui.nullable
import com.dinam.app.ui.water
import com.dinam.app.ui.design.*
import com.dinam.app.ui.icons.ChevronRight
import com.dinam.app.ui.icons.SaveAlt
import com.dinam.app.ui.nav.Route
import com.dinam.app.ui.nav.SettingsSection
import java.text.DateFormat as JDateFormat


/** A settings page: back arrow, title, scrolling content. */
@Composable
fun SettingsPage(vm: Vm, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        DfTopBar(title, onBack = { vm.nav.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xxl), content = content)
    }
}

@Composable
private fun Chevron() = Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Df.colors.mut)

@Composable
private fun Note(text: String) = Text(text, style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s,
    start = 2.dp, end = 2.dp))

/** Settings (RELEASE_1.1.0 §14), opened from the gear on Today. */
@Composable
fun SettingsScreen(vm: Vm) {
    val p = vm.prefs.value; val w = vm.water()
    val sum: Map<SettingsSection, String> = mapOf(
        SettingsSection.Profile to stringResource(R.string.set_profile_sum, p.name.ifBlank { stringResource(R.string.set_no_name) },
            fmtMinute(tmin(p.wake)), fmtMinute(tmin(p.sleep))),
        SettingsSection.Reminders to if (!p.notifications) stringResource(R.string.set_off) else if (p.quietSleep)
            stringResource(R.string.set_rem_on_quiet, fmtMinute(tmin(p.sleep)), fmtMinute(tmin(p.wake))) else stringResource(R.string.set_on),
        SettingsSection.DayTypes to if (p.dayTypesOn) vm.kinds.value.joinToString(", ") { it.name } else stringResource(R.string.set_days_off),
        SettingsSection.MorningEvening to stringResource(R.string.set_brief_sum,
            if (p.morningOn) stringResource(R.string.set_brief_at, fmtMinute(p.morningMin)) else stringResource(R.string.set_brief_off),
            if (p.wrapUpOn) stringResource(R.string.set_wrap_at, fmtMinute(p.wrapUpMin)) else stringResource(R.string.set_wrap_off)),
        SettingsSection.Water to stringResource(R.string.set_water_sum, fmtMl(w?.goal ?: DEFAULT_WATER_GOAL_ML), fmtMl(p.glassMl),
            intervalText(p.waterInterval)),
        SettingsSection.Medicine to pluralStringResource(R.plurals.set_meds_sum, vm.meds.value.size,
            vm.meds.value.size) + if (p.exactMedAlarms) stringResource(R.string.set_exact_on) else "",
        SettingsSection.Look to stringResource(R.string.set_look_sum,
            stringResource(when (p.theme) { Theme.Light -> R.string.lk_light; Theme.Dark -> R.string.lk_dark; Theme.Follow -> R.string.lk_follow }),
            when (p.widgetAlpha) {
                100 -> stringResource(R.string.lk_solid).lowercase()
                0 -> stringResource(R.string.lk_clear).lowercase()
                else -> "${p.widgetAlpha}%"
            }),
        SettingsSection.Backup to stringResource(R.string.set_backup_sum,
            stringResource(if (BackupRepo.androidBackupOn(LocalContext.current)) R.string.set_on else R.string.set_off).lowercase()),
        SettingsSection.About to stringResource(R.string.set_about_sum),
    )
    SettingsPage(vm, stringResource(R.string.settings)) {
        listOf(SettingsSection.entries.take(6), SettingsSection.entries.drop(6)).forEach { group ->
            DfCard(Modifier.padding(bottom = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                group.forEachIndexed { i, s ->
                    DfListRow(stringResource(s.title), subtitle = sum[s], divider = i < group.lastIndex,
                        leading = { DfIconTile(s.icon, s.hue) }, trailing = { Chevron() }, onClick = { vm.nav.open(Route.SettingsPage(s)) })
                }
            }
        }
        DfTextButton(stringResource(R.string.set_welcome_again), { vm.nav.open(Route.Welcome) })
        Text(stringResource(R.string.set_footer, stringResource(R.string.app_name) + " " + BuildConfig.VERSION_NAME),
            style = Df.type.caption, color = Df.colors.mut,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = Space.s))
    }
}

@Composable
fun intervalText(min: Int) = if (min < 120) stringResource(R.string.wa_min, min) else stringResource(R.string.wa_h, litres(min * 1000 / 60))

/** Settings › Profile: name, wake-up and sleep times. The sleep time must be before midnight. */
@Composable
fun ProfileSettings(vm: Vm) {
    val p = vm.prefs.value; val midnight = stringResource(R.string.pf_sleep_midnight)
    SettingsPage(vm, stringResource(R.string.settings_profile)) {
        DfTextField(stringResource(R.string.pf_name), p.name, { v -> vm.act { SettingsRepo.store.name(v.take(40)) } })
        Row(Modifier.padding(top = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            DfTimeField(stringResource(R.string.pf_wake), p.wake, { v -> vm.act { SettingsRepo.setWake(v) } }, Modifier.weight(1f))
            DfTimeField(stringResource(R.string.pf_sleep), p.sleep, { v ->
                val m = tmin(v) ?: 0
                if (m < 12 * 60) vm.say(midnight) else vm.act { SettingsRepo.setSleep(v) }
            }, Modifier.weight(1f))
        }
        Note(stringResource(R.string.pf_note))
    }
}

/** Settings › Morning and evening: briefing and wrap-up, each with a time and a preview. */
@Composable
fun MorningEveningSettings(vm: Vm) {
    val p = vm.prefs.value; val ctx = LocalContext.current
    var preview by remember { mutableStateOf<Pair<String?, String>?>(null) }
    LaunchedEffect(p, vm.minute) {
        val plan = com.dinam.app.notify.planDay(ctx, com.dinam.app.nowLocal())
        fun bodyOf(k: com.dinam.app.notify.Kind) = plan.find { it.kind == k }?.body
        preview = bodyOf(com.dinam.app.notify.Kind.Briefing) to (bodyOf(com.dinam.app.notify.Kind.WrapUp) ?: "")
    }
    SettingsPage(vm, stringResource(R.string.settings_morning_evening)) {
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfSwitchRow(stringResource(R.string.me_brief), p.morningOn, { vm.act { SettingsRepo.store.morning(it, p.morningAt, p.morningParts) } },
                subtitle = stringResource(R.string.me_brief_sub), divider = false)
        }
        if (p.morningOn) {
            DfTimeField(stringResource(R.string.me_time), p.morningAt ?: p.wake, { v -> vm.act { SettingsRepo.store.morning(true, v,
                p.morningParts) } }, Modifier.padding(top = Space.m))
            if (p.morningAt == null) Note(stringResource(R.string.me_uses_wake))
            else DfTextButton(stringResource(R.string.me_use_wake), { vm.act { SettingsRepo.store.morning(true, null, p.morningParts) } })
            Label(stringResource(R.string.me_include))
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                val parts = (if (p.dayTypesOn) listOf(BriefPart.Kind to R.string.me_inc_kind) else emptyList()) +
                    listOf(BriefPart.Routine to R.string.me_inc_routine, BriefPart.Tasks to R.string.me_inc_tasks, BriefPart.Meds to R.string.me_inc_meds)
                parts.forEachIndexed { i, (part, label) ->
                    DfSwitchRow(stringResource(label), part in p.morningParts, { on ->
                        vm.act { SettingsRepo.store.morning(true, p.morningAt,
                            if (on) p.morningParts + part else p.morningParts - part) } }, divider = i < parts.lastIndex)
                }
            }
            preview?.first?.let { NotificationPreview("☀️", stringResource(R.string.n_brief_title).drop(2), it) }
        }
        DfCard(Modifier.padding(top = Space.l), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfSwitchRow(stringResource(R.string.me_wrap), p.wrapUpOn, { vm.act { SettingsRepo.store.wrapUp(it, p.wrapUpAt) } },
                subtitle = stringResource(R.string.me_wrap_sub), divider = false)
        }
        if (p.wrapUpOn) {
            DfTimeField(stringResource(R.string.me_time), p.wrapUpAt ?: hhmm(p.wrapUpMin), { v -> vm.act { SettingsRepo.store.wrapUp(true, v) } },
                Modifier.padding(top = Space.m))
            if (p.wrapUpAt == null) Note(stringResource(R.string.me_uses_sleep))
            else DfTextButton(stringResource(R.string.me_use_sleep), { vm.act { SettingsRepo.store.wrapUp(true, null) } })
            preview?.second?.takeIf { it.isNotEmpty() }?.let { NotificationPreview("🌙", stringResource(R.string.n_wrap_title).drop(2), it) }
        }
        Note(stringResource(R.string.me_note))
    }
}

/** How a notification will look (Settings › Morning and evening). */
@Composable
private fun NotificationPreview(icon: String, title: String, body: String) {
    Label(stringResource(R.string.me_preview))
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Radius.card)).background(Df.colors.surf2).padding(Space.l)) {
        Text("$icon ${title.trim()}", style = Df.type.bodyStrong, color = Df.colors.ink)
        Text(body, style = Df.type.body, color = Df.colors.ink, modifier = Modifier.padding(top = Space.xs))
    }
}

/** Settings › Water: goal (250 ml steps), glass size, reminder interval. */
@Composable
fun WaterSettings(vm: Vm) {
    val p = vm.prefs.value; val goal = vm.water()?.goal ?: DEFAULT_WATER_GOAL_ML
    SettingsPage(vm, stringResource(R.string.settings_water)) {
        DfCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.wa_goal), style = Df.type.bodyStrong, color = Df.colors.ink)
                    Text(stringResource(R.string.wa_goal_sub), style = Df.type.caption, color = Df.colors.mut)
                }
                DfIconButton(minusIcon(), stringResource(R.string.wa_lower), { vm.act { WaterRepo.setGoal(goal - 250) } }, tint = Df.colors.mut)
                Text(fmtMl(goal), style = Df.type.title, color = Df.colors.ink, modifier = Modifier.widthIn(min = 64.dp), textAlign = TextAlign.Center)
                DfIconButton(Icons.Filled.Add, stringResource(R.string.wa_raise), { vm.act { WaterRepo.setGoal(goal + 250) } }, filled = true)
            }
        }
        Label(stringResource(R.string.wa_glass))
        DfSegmented(listOf(150, 200, 250, 300, 500).map { it to "$it" }, p.glassMl, { vm.act { SettingsRepo.store.glassMl(it) } })
        Note(stringResource(R.string.wa_glass_note))
        Label(stringResource(R.string.wa_every))
        DfSegmented(listOf(60, 90, 120, 180).map { it to intervalText(it) }, p.waterInterval, { vm.act { SettingsRepo.store.waterInterval(it) } })
        Note(stringResource(R.string.wa_window))
    }
}

/** Settings › Medicine: the list, exact alarms, the disclaimer (RELEASE_1.1.0 §10). */
@Composable
fun MedicineSettings(vm: Vm) {
    val p = vm.prefs.value; val ctx = LocalContext.current
    val am = ctx.getSystemService(AlarmManager::class.java)
    var canExact by remember { mutableStateOf(am.canScheduleExactAlarms()) }
    LifecycleResumeEffect(Unit) {
        canExact = am.canScheduleExactAlarms()
        // permission refused or taken back in Android settings. The settings as they are now, not as the page first
        // read them: turning the switch on and refusing on Android's page left it on (TC-PRM-014)
        if (vm.prefs.value.exactMedAlarms && !canExact) vm.act { SettingsRepo.store.exactMedAlarms(false) }
        onPauseOrDispose { }
    }
    SettingsPage(vm, stringResource(R.string.settings_medicine)) {
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            if (vm.meds.value.isEmpty()) Text(stringResource(R.string.md_none), style = Df.type.body, color = Df.colors.mut,
                modifier = Modifier.padding(vertical = Space.m))
            vm.meds.value.forEach { m ->
                val times = vm.timesOf(m.id).map { fmtMinute(tmin(it)) }.joinToString(", ")
                DfListRow(m.name, subtitle = stringResource(R.string.md_line, listOf(m.dose, times).filter { it.isNotBlank() }.joinToString(", "), m.snoozeMin),
                    leading = { Emoji("💊") }, onClick = { vm.nav.open(Route.MedEdit(m.id)) },
                    trailing = { DfSwitchCompact(m.enabled, stringResource(R.string.md_reminders_for,
                        m.name)) { on -> vm.act { MedicineRepo.setEnabled(m, on) } } })
            }
            DfListRow(stringResource(R.string.md_add), leading = { Icon(Icons.Filled.Add, null, tint = Df.colors.accText) },
                divider = false, onClick = { vm.nav.open(Route.MedEdit(null)) })
        }
        DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfSwitchRow(stringResource(R.string.md_exact), p.exactMedAlarms && canExact, { on ->
                if (on && !canExact) ctx.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, ("package:" + ctx.packageName).toUri()))
                vm.act { SettingsRepo.store.exactMedAlarms(on) }
            }, subtitle = stringResource(R.string.md_exact_sub), divider = false)
        }
        Note(stringResource(R.string.md_disclaimer))
    }
}

/** A switch for a list row's end (the row itself does something else). */
@Composable
fun DfSwitchCompact(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    Box(Modifier.size(64.dp, Size.touch).toggleable(checked, role = Role.Switch, onValueChange = onChange)
        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) { DfSwitch(checked) }
}

/** Add or edit a medicine (RELEASE_1.1.0 §10). */
@Composable
fun MedicineEditor(vm: Vm, id: String?) {
    val existing = vm.meds.value.find { it.id == id }
    // keyed to what's loaded: editing a medicine before the list arrives must not start a blank copy with a new id,
    // and its dose times must not default to 09:00 and overwrite the real ones on Save (B8)
    val savedTimes = id?.let { vm.timesOf(it) }.orEmpty()
    // The drafts are null until the person changes something, and saveable (A5): until then the editor shows what's
    // loaded, so the medicine and its times can arrive after it opens; after a change the draft wins
    var mDraft by rememberSaveable(id, stateSaver = MedicineDraftSaver.nullable()) { mutableStateOf<Medicine?>(null) }
    var timesDraft by rememberSaveable(id, stateSaver = TimesDraftSaver.nullable()) { mutableStateOf<List<String>?>(null) }
    val newId = rememberSaveable(id) { id ?: uid() }; val createdAt = rememberSaveable(id) { nowMs() }
    val m = mDraft ?: existing ?: Medicine(newId, "", "", 10, false, true, createdAt)
    val times = timesDraft ?: savedTimes.ifEmpty { listOf("09:00") }
    var confirmDelete by remember { mutableStateOf(false) }
    val needName = stringResource(R.string.md_name_needed)
    val saved = stringResource(R.string.md_saved)
    val deleted = stringResource(R.string.undo_deleted, m.name)
    fun save() {
        if (m.name.isBlank()) { vm.say(needName); return }
        vm.act { MedicineRepo.save(m.copy(name = m.name.trim(), dose = m.dose.trim()), times.mapNotNull { normTime(it) }.distinct().sorted()) }
        vm.say(saved); vm.nav.back()
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(Space.xs), verticalAlignment = Alignment.CenterVertically) {
            DfIconButton(Icons.Filled.Close, stringResource(R.string.close), { vm.nav.back() })
            Text(stringResource(if (existing == null) R.string.md_add else R.string.md_edit),
                style = Df.type.headline.copy(fontSize = 22.sp), color = Df.colors.ink, modifier = Modifier.weight(1f))
            DfButton(stringResource(R.string.save), ::save, Modifier.padding(end = Space.m))
        }
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xxl)) {
            DfTextField(stringResource(R.string.md_name), m.name, { mDraft = m.copy(name = it) }, placeholder = stringResource(R.string.md_name_hint))
            DfTextField(stringResource(R.string.md_dose), m.dose, { mDraft = m.copy(dose = it) }, Modifier.padding(top = Space.m),
                stringResource(R.string.md_dose_hint))
            Label(stringResource(R.string.md_times))
            times.forEachIndexed { i, t ->
                Row(Modifier.padding(bottom = Space.s), verticalAlignment = Alignment.CenterVertically) {
                    DfTimeField(stringResource(R.string.md_dose_n, i + 1), t,
                        { v -> timesDraft = times.toMutableList().also { it[i] = v } }, Modifier.weight(1f))
                    if (times.size > 1) DfIconButton(Icons.Filled.Close, stringResource(R.string.md_remove_time),
                        { timesDraft = times.filterIndexed { j, _ -> j != i } }, tint = Df.colors.mut)
                }
            }
            DfTextButton("+ " + stringResource(R.string.md_add_time), { timesDraft = times + "21:00" })
            Label(stringResource(R.string.md_snooze))
            DfSegmented(listOf(5, 10, 15, 30).map { it to stringResource(R.string.wa_min, it) }, m.snoozeMin, { mDraft = m.copy(snoozeMin = it) })
            DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
                DfSwitchRow(stringResource(R.string.md_ring_quiet), m.overrideQuiet, { mDraft = m.copy(overrideQuiet = it) },
                    subtitle = stringResource(R.string.md_ring_quiet_sub))
                DfSwitchRow(stringResource(R.string.md_on), m.enabled, { mDraft = m.copy(enabled = it) },
                    subtitle = stringResource(R.string.md_on_sub), divider = false)
            }
            if (existing != null) DfButton(stringResource(R.string.md_delete), { confirmDelete = true },
                Modifier.fillMaxWidth().padding(top = Space.l), kind = DfButtonKind.Danger)
        }
    }
    if (confirmDelete) DfDialog(stringResource(R.string.md_delete_q), confirm = stringResource(R.string.delete) to {
        confirmDelete = false; vm.nav.back()
        vm.undoable(deleted) { val med = m; val ts = times
            MedicineRepo.delete(med.id); suspend { MedicineRepo.save(med, ts) } } },
        onDismissRequest = { confirmDelete = false }, text = stringResource(R.string.md_delete_body),
        dismiss = stringResource(R.string.cancel) to { confirmDelete = false }, destructive = true)
}

/** Settings › Look and widgets: theme and widget background. */
@Composable
fun LookSettings(vm: Vm) {
    val p = vm.prefs.value
    SettingsPage(vm, stringResource(R.string.settings_look)) {
        Label(stringResource(R.string.lk_theme))
        DfSegmented(listOf(Theme.Follow to stringResource(R.string.lk_follow), Theme.Light to stringResource(R.string.lk_light),
            Theme.Dark to stringResource(R.string.lk_dark)),
            p.theme, { vm.act { SettingsRepo.store.theme(it) } })
        Label(stringResource(R.string.lk_widget_bg))
        DfSegmented(listOf(100 to stringResource(R.string.lk_solid), 75 to "75%", 50 to "50%", 25 to "25%", 0 to stringResource(R.string.lk_clear)),
            p.widgetAlpha, { vm.act { SettingsRepo.store.widgetAlpha(it) } })
        Note(stringResource(R.string.lk_widgets_note))
    }
}

/** Settings › Backup and data: export, import (checked first), check my data, Android backup, erase. */
@Composable
fun BackupSettings(vm: Vm) {
    val ctx = LocalContext.current; val p = vm.prefs.value
    var phoneBackup by remember { mutableStateOf(BackupRepo.androidBackupOn(ctx)) }
    var pending by remember { mutableStateOf<BackupRepo.Info?>(null) }
    var checkResult by remember { mutableStateOf<String?>(null) }
    var confirmErase by remember { mutableStateOf(false) }
    val msgExported = stringResource(R.string.bk_exported); val msgFail = stringResource(R.string.bk_export_failed, "%s")
    val msgBad = stringResource(R.string.bk_import_bad); val msgNewer = stringResource(R.string.bk_import_newer)
    val msgImported = stringResource(R.string.bk_imported); val msgErased = stringResource(R.string.bk_erased)
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) vm.act { runCatching { BackupRepo.export(ctx,
            uri) }.onSuccess { vm.say(msgExported) }.onFailure { com.dinam.app.logError("export", it); vm.say(msgFail.format(it.message ?: "")) } }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.act { when (val c = BackupRepo.inspect(ctx, uri)) {
            is BackupRepo.Check.Ok -> pending = c.info; BackupRepo.Check.Bad -> vm.say(msgBad); BackupRepo.Check.Newer -> vm.say(msgNewer) } }
    }
    val counts = vm.routines.value.size to vm.habits.value.count { it.id != WATER_ID }
    // tasks and days of history counted in the database: the screens only hold a window of them
    val tick by Repo.changes.collectAsState()
    val dbCounts by produceState(0 to 0, tick) { value = BackupRepo.counts() }
    val okText = stringResource(R.string.bk_check_ok); val res = androidx.compose.ui.platform.LocalResources.current
    val countsText = backupCounts(res, counts.first, counts.second, dbCounts.first, vm.meds.value.size, dbCounts.second)
    SettingsPage(vm, stringResource(R.string.settings_backup)) {
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfListRow(stringResource(R.string.bk_export), subtitle = stringResource(R.string.bk_export_sub,
                if (p.lastExport == 0L) stringResource(R.string.bk_never) else JDateFormat.getDateTimeInstance(JDateFormat.MEDIUM,
                    JDateFormat.SHORT).format(java.util.Date(p.lastExport))),
                leading = { DfIconTile(Icons.Filled.SaveAlt, Hue.green) }, onClick = { export.launch("dinam-${today()}.zip") })
            DfListRow(stringResource(R.string.bk_import), subtitle = stringResource(R.string.bk_import_sub),
                leading = { DfIconTile(Icons.Filled.Refresh, Hue.blue) }, onClick = { import.launch(arrayOf("application/zip",
                    "application/octet-stream", "*/*")) })
            DfListRow(stringResource(R.string.bk_check), subtitle = stringResource(R.string.bk_check_sub), divider = false,
                leading = { DfIconTile(Icons.Filled.CheckCircle, Hue.amber) }, onClick = { vm.act { val n = BackupRepo.check()
                    checkResult = countsText + "\n" + (if (n > 0) res.getQuantityString(R.plurals.bk_check_fixed, n, n) else okText) } })
        }
        checkResult?.let { DfCard(Modifier.padding(top = Space.m)) { Text(stringResource(R.string.bk_check_title),
            style = Df.type.bodyStrong, color = Df.colors.ink)
            Text(it, style = Df.type.body, color = Df.colors.mut) } }
        DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfSwitchRow(stringResource(R.string.bk_android), phoneBackup, { phoneBackup = it; BackupRepo.setAndroidBackup(ctx, it) },
                subtitle = stringResource(R.string.bk_android_sub), divider = false)
        }
        DfButton(stringResource(R.string.bk_erase), { confirmErase = true }, Modifier.fillMaxWidth().padding(top = Space.l), kind = DfButtonKind.Danger)
    }
    pending?.let { info ->
        val what = backupCounts(androidx.compose.ui.platform.LocalResources.current, info.routines, info.habits, info.tasks, info.meds, info.days)
        DfDialog(stringResource(R.string.bk_import_q), confirm = stringResource(R.string.bk_replace) to {
            pending = null; vm.act { if (BackupRepo.import(ctx)) vm.say(msgImported) else vm.say(msgBad) } },
            onDismissRequest = { pending = null }, text = stringResource(R.string.bk_import_body,
                JDateFormat.getDateInstance(JDateFormat.MEDIUM).format(java.util.Date(info.exportedAt)), what),
            dismiss = stringResource(R.string.cancel) to { pending = null }, destructive = true)
    }
    if (confirmErase) DfDialog(stringResource(R.string.bk_erase_q), confirm = stringResource(R.string.bk_erase) to {
        confirmErase = false
        // the welcome opens once the erase is done and the app sees the empty settings: opened at once, it took the old
        // name into "Your name" and saved it again (TC-WEL-028)
        vm.act {
            Repo.resetAll(); SettingsRepo.store.welcome(false, emptyList())
            kotlinx.coroutines.withTimeoutOrNull(3_000) {
                androidx.compose.runtime.snapshotFlow { vm.prefs.value }.first { !it.welcomeDone && it.name.isEmpty() } }
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                vm.say(msgErased); vm.nav.selectTab(Route.Tab.Today); vm.nav.open(Route.Welcome) }
        } },
        onDismissRequest = { confirmErase = false }, text = stringResource(R.string.bk_erase_body),
        dismiss = stringResource(R.string.cancel) to { confirmErase = false }, destructive = true)
}

/** Settings › About Dinam. */
@Composable
fun AboutSettings(vm: Vm) {
    val ctx = LocalContext.current
    SettingsPage(vm, stringResource(R.string.settings_about)) {
        Column(Modifier.fillMaxWidth().padding(vertical = Space.l), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🌅", fontSize = 48.sp)
            Text(stringResource(R.string.app_name), style = Df.type.headline, color = Df.colors.ink)
            Text(stringResource(R.string.ab_version, BuildConfig.VERSION_NAME), style = Df.type.caption, color = Df.colors.mut)
        }
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfListRow(stringResource(R.string.ab_privacy), leading = { DfIconTile(Icons.Filled.Lock, Hue.slate) }, trailing = { Chevron() },
                onClick = { vm.nav.open(Route.Privacy) })
            DfListRow(stringResource(R.string.ab_licences), leading = { DfIconTile(Icons.Filled.Info, Hue.slate) },
                trailing = { Chevron() }, onClick = { vm.nav.open(Route.Licences) })
            DfListRow(stringResource(R.string.ab_rate), leading = { DfIconTile(Icons.Filled.Star, Hue.amber) }, divider = false, onClick = {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, ("market://details?id=" + ctx.packageName).toUri())) }
                    .onFailure { ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        ("https://play.google.com/store/apps/details?id=" + ctx.packageName).toUri())) } })
        }
    }
}

@Composable
fun PrivacyPage(vm: Vm) = SettingsPage(vm, stringResource(R.string.ab_privacy)) {
    Text(stringResource(R.string.ab_privacy_text), style = Df.type.body, color = Df.colors.ink)
}

/** Open-source licences: the fonts (SIL OFL, bundled texts) and the Apache 2.0 libraries. */
@Composable
fun LicencesPage(vm: Vm) {
    val ctx = LocalContext.current
    val fonts = remember { listOf("Bricolage Grotesque" to "bricolage_grotesque_OFL.txt",
        "Atkinson Hyperlegible" to "atkinson_hyperlegible_OFL.txt", "Lexend" to "lexend_OFL.txt") }
    var open by remember { mutableStateOf<String?>(null) }
    SettingsPage(vm, stringResource(R.string.ab_licences)) {
        Text(stringResource(R.string.ab_licences_intro), style = Df.type.body, color = Df.colors.mut)
        SecHead("Fonts")
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            fonts.forEachIndexed { i, (name, file) -> DfListRow(name, subtitle = "SIL Open Font License 1.1", divider = i < fonts.lastIndex,
                onClick = { open = if (open == file) null else file }) }
        }
        open?.let { f -> DfCard(Modifier.padding(top = Space.s)) { Text(remember(f) { ctx.assets.open("licenses/$f").bufferedReader().readText() },
            style = Df.type.caption, color = Df.colors.ink) } }
        SecHead("Libraries")
        DfCard {
            Text(listOf("AndroidX: Compose, Material 3, Navigation 3, Room, DataStore, WorkManager, Glance, Core, Activity, Lifecycle",
                "Kotlin and kotlinx.coroutines", "Reorderable (Calvin Liang)", "Material icons").joinToString("\n"),
            style = Df.type.body, color = Df.colors.ink)
            Text("Apache License 2.0 — www.apache.org/licenses/LICENSE-2.0", style = Df.type.caption, color = Df.colors.mut,
                modifier = Modifier.padding(top = Space.s))
        }
    }
}
