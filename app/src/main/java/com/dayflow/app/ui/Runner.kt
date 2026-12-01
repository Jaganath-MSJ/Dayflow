package com.dayflow.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayflow.app.*
import com.dayflow.app.data.*
import com.dayflow.app.ui.icons.DragHandle
import sh.calvin.reorderable.ReorderableColumn
import kotlinx.coroutines.launch
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheets(vm: Vm) {
    val kind = vm.sheet ?: return
    // Hidden ⇄ Expanded only (no half-open state)
    val state = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = { vm.closeSheet() }, sheetState = state,
        containerColor = C.surf2, contentColor = C.ink,
        dragHandle = { Box(Modifier.padding(10.dp).width(44.dp).height(5.dp).clip(CircleShape).background(C.line2)) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 30.dp).verticalScroll(rememberScrollState())) {
            when (kind) {
                "med" -> MedSheet(vm)
                "confirm" -> { Text("Are you sure?", color = C.ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Text("This cannot be undone.", color = C.mut, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
                    Row { Btn("Cancel", false, false, Modifier.weight(1f)) { vm.closeSheet() }
                        Spacer(Modifier.width(10.dp))
                        Btn("Confirm", true, false, Modifier.weight(1f)) { vm.confirmFn?.invoke(); vm.closeSheet(discard = false) } } }
                "review" -> vm.review?.let { r ->
                    Text("📊 Weekly review", color = C.ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold)
                    Spacer(Modifier.height(12.dp))
                    Row { StatTile("🎯", "${r.pct}%", "habits", LocalAcc.current.first, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp)); StatTile("🗒️", "${r.tasksDone}", "tasks", C.grn, Modifier.weight(1f)) }
                    Spacer(Modifier.height(8.dp))
                    Row { StatTile("💧", r.waterAvg, "water/day", C.aqua, Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp)); StatTile("😴", fmtDur(r.sleepAvg), "avg sleep", C.vio, Modifier.weight(1f)) }
                    Text(r.headline, color = C.mut, fontSize = 13.sp, modifier = Modifier.padding(vertical = 14.dp))
                    Btn("Regenerate", true, false, Modifier.fillMaxWidth()) { vm.run { vm.review = DayRepo.generateReview() } } }
            }
        }
    }
}
@Composable private fun Head(title: String, vm: Vm) {
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = C.ink, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.weight(1f))
        IconButton(onClick = { vm.closeSheet() }) { Icon(Icons.Default.Close, null, tint = C.mut) } }
}
@Composable private fun MedSheet(vm: Vm) {
    val d = vm.draft as Medicine
    Head(if (vm.editId == null) "Add medicine" else "Edit medicine", vm)
    Field("Name", d.name, { vm.draft = d.copy(name = it) }, "e.g. Vitamin D")
    Field("Dose / note", d.dose, { vm.draft = d.copy(dose = it) }, "1 tablet after food")
    Field("Times (| separated)", vm.medTimesText, { vm.medTimesText = it }, "09:00|21:00")
    Text("SNOOZE", color = C.mut, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold); Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf(5,10,15,30).forEach { m ->
        Btn("${m}m", d.snoozeMin == m, true, Modifier.weight(1f)) { vm.draft = d.copy(snoozeMin = m) } } }
    SetRow("Override quiet hours") { Toggle(d.overrideQuiet) { vm.draft = d.copy(overrideQuiet = !d.overrideQuiet) } }
    SetRow("Enabled", "Off = saved but no alerts") { Toggle(d.enabled) { vm.draft = d.copy(enabled = !d.enabled) } }
    Row(Modifier.padding(top = 16.dp)) {
        if (vm.editId != null) { Btn("Delete", false, false, Modifier.weight(1f)) { vm.deleteDraft() }; Spacer(Modifier.width(10.dp)) }
        Btn("Save", true, false, Modifier.weight(2f)) { vm.saveDraft() } }
}
