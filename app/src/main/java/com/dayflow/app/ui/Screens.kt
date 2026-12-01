package com.dayflow.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.Send
import com.dayflow.app.ui.icons.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayflow.app.*
import com.dayflow.app.data.*
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

@Composable fun StatTile(icon: String, v: String, l: String, c: Color, mod: Modifier = Modifier) {
    Column(mod.clip(RoundedCornerShape(16.dp)).background(Brush.verticalGradient(listOf(C.surf, C.bg2)))
        .border(1.dp, C.line, RoundedCornerShape(16.dp)).padding(14.dp)) {
        Text("$icon $v", color = c, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
        Text(l, color = C.mut, fontSize = 11.sp) }
}
@Composable fun MoreScreen(vm: Vm) {
    val p = vm.prefs.value; val scope = rememberCoroutineScope()
    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Sec("Settings") }
        item { DCard {
            SetRow("Your name", "Used in greeting") { val (name, setName) = rememberSynced("name", p.name) { SettingsRepo.store.name(it) }
                OutlinedTextField(name, setName,
                modifier = Modifier.width(140.dp), singleLine = true, colors = tfColors()) }
            SetRow("Wake-up time") { TimeBtn(p.wake) { scope.launch { SettingsRepo.store.wake(it) } } }
            SetRow("Sleep time") { TimeBtn(p.sleep) { scope.launch { SettingsRepo.store.sleepTime(it) } } } } }
        item { Sec("🔔 Notifications") }
        item { DCard {
            SetRow("Real notifications", "Battery-friendly inexact; Android may batch.") { Toggle(p.notifications) { scope.launch { SettingsRepo.store.notifications(!p.notifications) } } }
            SetRow("Auto quiet hours", "Mutes while sleeping; resumes on “I woke up”.") { Tag("ON", C.grn) }
            SetRow("Manual quiet window") { Toggle(p.quietEnabled) { scope.launch { SettingsRepo.store.quietEnabled(!p.quietEnabled) } } }
            if (p.quietEnabled) SetRow("Quiet from / to") { Row {
                TimeBtn(p.quietStart) { scope.launch { SettingsRepo.store.quietStart(it) } }; Spacer(Modifier.width(6.dp))
                TimeBtn(p.quietEnd) { scope.launch { SettingsRepo.store.quietEnd(it) } } } }
            Btn("Send test", true, true, Modifier.padding(top = 12.dp)) {
                com.dayflow.app.notify.Notifier.post(vm.getApplication(), "test", "🔔 Dayflow test", "Notifications are working!", "water", "water") } } }
        item { Sec("🎙️ Voice & focus") }
        item { DCard {
            SetRow("Voice input", "Inline recognizer + system dialog fallback.") { Tag("ready", C.grn) }
            SetRow("Focus mode", "Highlights active moment; navigation stays visible.") { Toggle(p.focusMode) { scope.launch { SettingsRepo.store.focus(!p.focusMode) } } } } }
        item { Sec("💧 Water") }
        item { DCard {
            val goal = vm.habits.value.find { it.id == WATER_ID }?.goal ?: DEFAULT_WATER_GOAL_ML
            SetRow("Daily goal") { Stepper(fmtMl(goal), C.aqua,
                { scope.launch { WaterRepo.setGoal(goal - 250) } }, { scope.launch { WaterRepo.setGoal(goal + 250) } }) }
            SetRow("Remind every") { var open by remember { mutableStateOf(false) }
                Box { Btn("${p.waterInterval} min", false, true) { open = true }
                    DropdownMenu(open, { open = false }, containerColor = C.surf2) {
                        listOf(60,90,120,180).forEach { m -> DropdownMenuItem({ Text("$m min", color = C.ink) }, { scope.launch { SettingsRepo.store.waterInterval(m) }; open = false }) } } } }
            SetRow("Active hours") { Row { TimeBtn(p.waterStart) { scope.launch { SettingsRepo.store.waterStart(it) } }
                Spacer(Modifier.width(6.dp)); TimeBtn(p.waterEnd) { scope.launch { SettingsRepo.store.waterEnd(it) } } } } } }
        item { Sec("📊 Sunday review") }
        item { DCard {
            SetRow("Automatic Sunday review") { Toggle(p.reviewEnabled) { scope.launch { SettingsRepo.store.reviewEnabled(!p.reviewEnabled) } } }
            SetRow("Review time") { TimeBtn(p.reviewTime) { scope.launch { SettingsRepo.store.reviewTime(it) } } }
            Btn("Open weekly review", false, true, Modifier.fillMaxWidth().padding(top = 10.dp)) {
                vm.run { vm.review = DayRepo.generateReview(); vm.sheet = "review" } } } }
        item { Sec("💊 Medicine", "${vm.meds.value.size}", "+ Add") { vm.openSheet("med") } }
        item { DCard { if (vm.meds.value.isEmpty()) Text("No medicines yet. Add one for anyone who needs it.", color = C.dim, fontSize = 12.sp)
            vm.meds.value.forEach { m -> SetRow(m.name, "${m.dose} · ${vm.timesOf(m.id).joinToString(", ") { fmtT(it) }} · snooze ${m.snoozeMin}m") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Toggle(m.enabled) { scope.launch { Repo.dao.putMed(m.copy(enabled = !m.enabled)); Repo.touch() } }
                    IconButton(onClick = { vm.openSheet("med", m.id) }) { Icon(Icons.Default.Edit, null, tint = C.mut) } } } } } }
        item { Sec("🎨 Sound & look") }
        item { DCard {
            SetRow("Sounds & haptics") { Toggle(p.sound) { scope.launch { SettingsRepo.store.sound(!p.sound) } } }
            SetRow("Accent") { Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                listOf("dawn" to "#FFB347","aqua" to "#39D0D8","violet" to "#8B7BFF","green" to "#4ADE80").forEach { (k, hex) ->
                    Box(Modifier.size(34.dp).clip(CircleShape).background(col(hex))
                        .border(if (p.accent == k) 2.dp else 0.dp, C.ink, CircleShape)
                        .clickable { scope.launch { SettingsRepo.store.accent(k) } }) } } }
            // how see-through the home-screen widgets are (background only; text and buttons stay solid)
            Text("Widget background", color = C.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 11.dp))
            Text("How see-through the home-screen widgets are", color = C.dim, fontSize = 11.sp)
            Row(Modifier.padding(top = 8.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(100 to "Solid", 75 to "75%", 50 to "50%", 25 to "25%", 0 to "Clear").forEach { (v, l) ->
                    Btn(l, p.widgetAlpha == v, true, Modifier.weight(1f)) { scope.launch { SettingsRepo.store.widgetAlpha(v); Repo.touch() } } } } } }
        item { Sec("🩺 Health check") }
        item { DCard { Btn("Run checks", true, true) {
                vm.say("✓ ${vm.habits.value.size} habits · ${vm.tasks.value.size} tasks · ${vm.moments.value.size} moments · 4 widgets") }
            Spacer(Modifier.height(8.dp))
            Btn("Repair data", false, true) { vm.run { Repo.touch() }; vm.say("Data repaired") } } }
        item { Sec("🗄️ Data & privacy") }
        item { DCard { SetRow("Stored only on this device", "Room + DataStore. No account, no cloud.") { Tag("🔒 private", C.grn) }
            Btn("Reset app", false, true, Modifier.padding(top = 12.dp)) {
                vm.confirmFn = { vm.run { Repo.resetAll() }; vm.say("App reset") }; vm.sheet = "confirm" } } }
        item { Text("Dayflow v1.0.4 · native · private · offline", color = C.dim, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(16.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
        item { Spacer(Modifier.height(90.dp)) }
    }
}
