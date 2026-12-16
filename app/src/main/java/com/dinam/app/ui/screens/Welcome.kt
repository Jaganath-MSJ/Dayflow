package com.dinam.app.ui.screens

import com.dinam.app.hhmm
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.rules.*
import com.dinam.app.tmin
import com.dinam.app.ui.Vm
import com.dinam.app.ui.design.*
import com.dinam.app.ui.nav.Route

private enum class Step { Hello, Groups, Plan, Meds, Day, Remind }

private val GROUP_TEXT = mapOf("work" to (R.string.wl_g_work to R.string.wl_g_work_sub), "home" to (R.string.wl_g_home to R.string.wl_g_home_sub),
    "health" to (R.string.wl_g_health to R.string.wl_g_health_sub), "study" to (R.string.wl_g_study to R.string.wl_g_study_sub))

/**
 * The welcome screens (RELEASE_1.1.0 §2): Hello, What fills your days?, Your starting plan, Your medicines (only for
 * My health), Your day, Reminders. A back arrow on every step after the first. Finishing applies the plan.
 */
@Composable
fun WelcomeScreen(vm: Vm) {
    val ctx = LocalContext.current
    var step by rememberSaveable { mutableStateOf(Step.Hello) }
    var answers by rememberSaveable { mutableStateOf(listOf<String>()) }
    // all saveable: Add medicine opens its editor page, and the welcome must come back with its plan (6 Dec 2026)
    var skipped by rememberSaveable { mutableStateOf(false) }
    val plan = remember(answers, skipped) { welcomePlan(answers, skipped) }
    var rows by rememberSaveable(stateSaver = RowsSaver) { mutableStateOf(listOf<WelcomeRepo.Row>()) }
    var habits by rememberSaveable(stateSaver = StringsSaver) { mutableStateOf(listOf<String>()) }
    var meds by rememberSaveable { mutableStateOf(true) }
    var track by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf(vm.prefs.value.name) }
    var dayTypes by rememberSaveable { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<BackupRepo.Info?>(null) }
    val steps = listOfNotNull(Step.Hello, Step.Groups, Step.Plan, if ("health" in answers) Step.Meds else null, Step.Day, Step.Remind)
    val idx = steps.indexOf(step).coerceAtLeast(0)
    fun build(skip: Boolean = false) {
        skipped = skip; val p = welcomePlan(answers, skip)
        rows = p.routines.map { WelcomeRepo.Row(it.key, it.time, true) }
        habits = p.habits; meds = p.medicine || vm.meds.value.isNotEmpty(); dayTypes = false
    }
    fun finish(reminders: Boolean) {
        val wake = rows.find { it.key == "wake" }?.time ?: plan.wake; val sleep = rows.find { it.key == "sleep" }?.time ?: plan.sleep
        vm.act { WelcomeRepo.apply(answers, rows, habits, meds, track, name, wake, sleep, dayTypes, reminders) }
        vm.nav.welcomeFinished()   // and the page a shortcut opened meanwhile (TC-SHC-011)
    }
    fun next() { step = steps[(idx + 1).coerceAtMost(steps.lastIndex)] }
    BackHandler(enabled = idx > 0) { step = steps[idx - 1] }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { finish(true) }
    val bad = stringResource(R.string.bk_import_bad); val newer = stringResource(R.string.bk_import_newer)
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.act { when (val c = BackupRepo.inspect(ctx, uri)) {
            is BackupRepo.Check.Ok -> pendingImport = c.info; BackupRepo.Check.Bad -> vm.say(bad); BackupRepo.Check.Newer -> vm.say(newer) } }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = Space.xs), verticalAlignment = Alignment.CenterVertically) {
            if (idx > 0) DfIconButton(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.ds_back),
                { step = steps[idx - 1] }) else Spacer(Modifier.width(Size.touch))
            Spacer(Modifier.weight(1f))
            DfProgressDots(steps.size, idx, Modifier.padding(end = Space.l))
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)) {
            if (step != Step.Hello) Text(stringResource(R.string.wl_step, idx + 1, steps.size), style = Df.type.caption, color = Df.colors.mut)
            when (step) {
                Step.Hello -> HelloStep()
                Step.Groups -> GroupsStep(answers) { answers = it }
                Step.Plan -> PlanStep(plan, rows, { rows = it }, habits, { habits = it }, meds, { meds = it }, track, { track = it })
                Step.Meds -> MedsStep(vm)
                Step.Day -> DayStep(plan, answers, rows, { rows = it }, name, { name = it }, dayTypes, { dayTypes = it })
                Step.Remind -> RemindStep()
            }
            Spacer(Modifier.height(Space.xl))
        }
        Column(Modifier.fillMaxWidth().padding(Space.l)) {
            when (step) {
                Step.Hello -> {
                    DfButton(stringResource(R.string.wl_get_started), { step = Step.Groups }, Modifier.fillMaxWidth())
                    DfTextButton(stringResource(R.string.wl_restore), { restore.launch(arrayOf("application/zip",
                        "application/octet-stream", "*/*")) }, Modifier.align(Alignment.CenterHorizontally))
                }
                Step.Groups -> {
                    DfButton(stringResource(R.string.wl_continue), { build(); next() }, Modifier.fillMaxWidth())
                    DfTextButton(stringResource(R.string.wl_skip),
                        { answers = emptyList(); build(skip = true); finish(vm.prefs.value.notifications) }, Modifier.align(Alignment.CenterHorizontally))
                }
                Step.Meds -> {
                    DfButton(stringResource(R.string.wl_continue), { next() }, Modifier.fillMaxWidth())
                    DfTextButton(stringResource(R.string.wl_not_now), { next() }, Modifier.align(Alignment.CenterHorizontally))
                }
                Step.Remind -> {
                    DfButton(stringResource(R.string.wl_turn_on), {
                        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx,
                            Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                            ask.launch(Manifest.permission.POST_NOTIFICATIONS) else finish(true) }, Modifier.fillMaxWidth())
                    DfTextButton(stringResource(R.string.wl_not_now), { finish(false) }, Modifier.align(Alignment.CenterHorizontally))
                }
                else -> DfButton(stringResource(R.string.wl_continue), { next() }, Modifier.fillMaxWidth())
            }
        }
    }
    pendingImport?.let { info ->
        val msgImported = stringResource(R.string.bk_imported)
        DfDialog(stringResource(R.string.bk_import_q), confirm = stringResource(R.string.bk_replace) to {
            pendingImport = null; vm.act { if (BackupRepo.import(ctx)) { vm.say(msgImported); vm.nav.close(Route.Welcome) } } },
            onDismissRequest = { pendingImport = null },
            text = stringResource(R.string.bk_import_body, java.text.DateFormat.getDateInstance().format(java.util.Date(info.exportedAt)),
                backupCounts(androidx.compose.ui.platform.LocalResources.current, info.routines, info.habits, info.tasks, info.meds, info.days)),
            dismiss = stringResource(R.string.cancel) to { pendingImport = null })
    }
}


// ── the welcome steps (C4: one composable each) ──

@Composable
private fun HelloStep() {
    Spacer(Modifier.height(48.dp)); Text("🌅", fontSize = 64.sp)
    Title(stringResource(R.string.wl_hello_title)); Sub(stringResource(R.string.wl_hello_sub))
}

/** What fills your days?: the answers, the first one is the main one. */
@Composable
private fun GroupsStep(answers: List<String>, setAnswers: (List<String>) -> Unit) {
    Title(stringResource(R.string.wl_groups_title)); Sub(stringResource(R.string.wl_groups_sub))
    ANSWERS.values.forEach { a ->
        val on = a.key in answers; val (t, s) = GROUP_TEXT.getValue(a.key)
        Row(Modifier.fillMaxWidth().padding(top = Space.s).clip(RoundedCornerShape(Radius.card))
            .border(if (on) 2.dp else 1.dp, if (on) Df.colors.acc else Df.colors.line, RoundedCornerShape(Radius.card))
            .toggleable(on, role = Role.Checkbox) { setAnswers(if (on) answers - a.key else answers + a.key) }
            .padding(Space.l), verticalAlignment = Alignment.CenterVertically) {
            Emoji(a.icon, 26); Spacer(Modifier.width(Space.m))
            Column(Modifier.weight(1f)) {
                Text(stringResource(t), style = Df.type.bodyStrong, color = Df.colors.ink)
                Text(stringResource(s), style = Df.type.caption, color = Df.colors.mut)
            }
            if (answers.firstOrNull() == a.key) DfPill(stringResource(R.string.wl_main), selected = true)
            else if (on) DfPill("✓")
        }
    }
}

/** Your starting plan: routine times, everyday habits, and the medicine and sleep switches. */
@Composable
private fun PlanStep(plan: WelcomePlan, rows: List<WelcomeRepo.Row>, setRows: (List<WelcomeRepo.Row>) -> Unit,
                     habits: List<String>, setHabits: (List<String>) -> Unit, meds: Boolean, setMeds: (Boolean) -> Unit,
                     track: Boolean, setTrack: (Boolean) -> Unit) {
    var more by remember { mutableStateOf(false) }
    Title(stringResource(R.string.wl_plan_title)); Sub(stringResource(R.string.wl_plan_sub))
    ListCard {
        rows.forEachIndexed { i, r ->
            val t = ROUTINE_TEMPLATES[r.key]; val from = plan.routines.find { it.key == r.key }?.from?.let { ANSWERS[it] }
            val fixed = r.key == "wake" || r.key == "sleep"
            Row(Modifier.fillMaxWidth().padding(vertical = Space.xs), verticalAlignment = Alignment.CenterVertically) {
                DfTimeField("", hhmm(r.time), { v -> setRows(rows.map { if (it.key == r.key) it.copy(time = tmin(v) ?: it.time) else it }) },
                    Modifier.width(118.dp))
                Spacer(Modifier.width(Space.s))
                Column(Modifier.weight(1f)) {
                    Text("${t?.icon ?: ""} ${t?.name ?: r.key}", style = Df.type.bodyStrong, color = Df.colors.ink)
                    from?.let { Text("${it.icon} " + stringResource(GROUP_TEXT.getValue(it.key).first),
                        style = Df.type.caption, color = Df.colors.mut) }
                }
                if (!fixed) DfCheck(r.on, { v -> setRows(rows.map { if (it.key == r.key) it.copy(on = v) else it }) },
                    stringResource(R.string.wl_tick_desc, t?.name ?: r.key, fmtMinute(r.time)))
            }
            if (i < rows.lastIndex) androidx.compose.material3.HorizontalDivider(color = Df.colors.line)
        }
    }
    Label(stringResource(R.string.wl_every_day))
    FlowRowCompat {
        val shown = if (more) HABIT_TEMPLATES.keys.toList() else (habits + plan.habits).distinct()
        shown.mapNotNull { HABIT_TEMPLATES[it] }.forEach { h ->
            DfPill("${h.icon} ${h.name}", selected = h.id in habits, check = false,
                onClick = { if (h.id != "water") setHabits(if (h.id in habits) habits - h.id else habits + h.id) })
        }
        DfPill(stringResource(if (more) R.string.wl_less else R.string.wl_more), check = false, onClick = { more = !more })
    }
    DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
        DfSwitchRow("💊 " + stringResource(R.string.wl_meds_switch), meds, setMeds)
        DfSwitchRow("😴 " + stringResource(R.string.wl_sleep_switch), track, setTrack,
            subtitle = stringResource(R.string.wl_sleep_switch_sub), divider = false)
    }
}

/** Your medicines (only for My health): the list, add and edit. */
@Composable
private fun MedsStep(vm: Vm) {
    Title(stringResource(R.string.wl_meds_title)); Sub(stringResource(R.string.wl_meds_sub))
    ListCard {
        vm.meds.value.forEach { m -> DfListRow(m.name, subtitle = vm.timesOf(m.id).map { fmtMinute(tmin(it)) }.joinToString(", "),
            leading = { Emoji("💊") }, onClick = { vm.nav.open(Route.MedEdit(m.id)) }) }
        DfListRow(stringResource(R.string.md_add), divider = false, onClick = { vm.nav.open(Route.MedEdit(null)) },
            leading = { Text("+", style = Df.type.title, color = Df.colors.accText) })
    }
    Text(stringResource(R.string.md_disclaimer), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
}

/** Your day: name, wake-up and sleep times, kinds of day. */
@Composable
private fun DayStep(plan: WelcomePlan, answers: List<String>, rows: List<WelcomeRepo.Row>, setRows: (List<WelcomeRepo.Row>) -> Unit,
                    name: String, setName: (String) -> Unit, dayTypes: Boolean, setDayTypes: (Boolean) -> Unit) {
    Title(stringResource(R.string.wl_day_title))
    DfTextField(stringResource(R.string.pf_name), name, { setName(it.take(40)) }, Modifier.padding(top = Space.m))
    Row(Modifier.padding(top = Space.m), horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        val wake = rows.find { it.key == "wake" }?.time ?: plan.wake; val sleep = rows.find { it.key == "sleep" }?.time ?: plan.sleep
        DfTimeField(stringResource(R.string.pf_wake), hhmm(wake),
            { v -> setRows(rows.map { if (it.key == "wake") it.copy(time = tmin(v) ?: it.time) else it }) }, Modifier.weight(1f))
        DfTimeField(stringResource(R.string.pf_sleep), hhmm(sleep),
            { v ->
                val m = tmin(v) ?: sleep
                if (m >= 12 * 60) setRows(rows.map { if (it.key == "sleep") it.copy(time = m) else it })
            }, Modifier.weight(1f))
    }
    val preset = KIND_PRESETS[suggestedPreset(answers)]
    DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
        DfSwitchRow(stringResource(R.string.wl_kinds), dayTypes, setDayTypes,
            subtitle = preset?.let { stringResource(R.string.wl_kinds_sub,
                it.kinds.joinToString(", ") { k -> "${k.icon} ${k.name}" }) }, divider = false)
    }
}

/** Reminders: what they're for, and the battery setting. */
@Composable
private fun RemindStep() {
    val ctx = LocalContext.current
    Title(stringResource(R.string.wl_remind_title)); Sub(stringResource(R.string.wl_remind_sub))
    ListCard {
        listOf("⏰" to R.string.wl_remind_routines, "💊" to R.string.wl_remind_meds, "💧" to R.string.wl_remind_water,
            "🌙" to R.string.wl_remind_sleep)
            .forEachIndexed { i, (e, s) -> DfListRow(stringResource(s), leading = { Emoji(e) }, divider = i < 3) }
    }
    DfCard(Modifier.padding(top = Space.m)) {
        Text(stringResource(R.string.rem_battery), style = Df.type.bodyStrong, color = Df.colors.ink)
        Text(stringResource(R.string.rem_battery_body), style = Df.type.caption, color = Df.colors.mut)
        DfTextButton(stringResource(R.string.rem_open_battery),
            { runCatching { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } })
    }
}

@Composable
private fun Title(t: String) = Text(t, style = Df.type.display.copy(fontSize = 28.sp, lineHeight = 34.sp), color = Df.colors.ink,
    modifier = Modifier.padding(top = Space.xs).semantics { heading() })

@Composable
private fun Sub(t: String) = Text(t, style = Df.type.body, color = Df.colors.mut, modifier = Modifier.padding(top = Space.xs, bottom = Space.s))

/** The welcome's routine rows, saved as "key,minutes,on;…" (keys are template names, no commas). */
private val RowsSaver = Saver<List<WelcomeRepo.Row>, String>(
    save = { rows -> rows.joinToString(";") { "${it.key},${it.time},${it.on}" } },
    restore = { s -> if (s.isEmpty()) emptyList() else s.split(";").map { val p = it.split(","); WelcomeRepo.Row(p[0], p[1].toInt(), p[2].toBoolean()) } })
private val StringsSaver = Saver<List<String>, ArrayList<String>>(save = { ArrayList(it) }, restore = { it })
