package com.dayflow.app.ui.screens

import com.dayflow.app.NO_TIME
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayflow.app.R
import com.dayflow.app.data.*
import com.dayflow.app.rules.*
import com.dayflow.app.ui.Vm
import com.dayflow.app.ui.design.*
import com.dayflow.app.ui.nav.UiSheet

/** Settings › Day types (RELEASE_1.1.0 §8): on/off, your kinds, usual week, what's-on grid, suggested lists. */
@Composable
fun DayTypesSettings(vm: Vm) {
    val p = vm.prefs.value; val kinds = vm.kinds.value
    val long = stringArrayResource(R.array.dow_long).toList()
    SettingsPage(vm, stringResource(R.string.settings_day_types)) {
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfSwitchRow(stringResource(R.string.dt_use), p.dayTypesOn, { on ->
                if (on && kinds.isEmpty()) vm.act { DayTypesRepo.applyPreset(suggestedPreset(p.welcomeAnswers)) }
                else vm.act { DayTypesRepo.setOn(on) } }, subtitle = stringResource(R.string.dt_use_sub), divider = false)
        }
        if (!p.dayTypesOn) {
            if (kinds.isNotEmpty()) Text(stringResource(R.string.dt_kept, kinds.joinToString(", ") { "${it.icon} ${it.name}" }), style = Df.type.body,
                color = Df.colors.mut, modifier = Modifier.padding(top = Space.m))
            else PresetList(vm, stringResource(R.string.dt_start_from))
            return@SettingsPage
        }
        val items = vm.routines.value.filter { it.type == RoutineType.Routine }.sortedBy { it.usualTime ?: NO_TIME } to
            vm.habits.value.filter { it.id != WATER_ID }.sortedBy { it.sortOrder }
        val total = items.first.size + items.second.size
        fun onFor(k: String) = items.first.count { onKind(parseKinds(it.kinds), k) } + items.second.count { onKind(parseKinds(it.kinds), k) }
        SecHead(stringResource(R.string.dt_yours), trailing = stringResource(R.string.dt_n_of_max, kinds.size, MAX_KINDS))
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            kinds.forEach { k ->
                val wd = (0..6).filter { p.usualWeek.getOrNull(it) == k.id }
                DfListRow(k.name, subtitle = pluralStringResource(R.plurals.dt_kind_sub, total, onFor(k.id), total) +
                    (if (wd.isNotEmpty()) stringResource(R.string.dt_usual_on, wd.toSet().daysText(long)) else "") +
                    (if (k.newPaused) stringResource(R.string.dt_new_paused) else ""),
                    leading = { Emoji(k.icon) }, trailing = { Icon(Icons.Filled.Edit, null,
                        tint = Df.colors.mut) }, onClick = { vm.uiSheet = UiSheet.KindEdit(k.id) })
            }
            if (kinds.size < MAX_KINDS) DfListRow(stringResource(R.string.dt_add), leading = { Icon(Icons.Filled.Add, null, tint = Df.colors.accText) },
                divider = false, onClick = { vm.uiSheet = UiSheet.KindEdit(null) })
            else Text(stringResource(R.string.dt_max, MAX_KINDS), style = Df.type.caption, color = Df.colors.mut,
                modifier = Modifier.padding(vertical = Space.m))
        }
        SecHead(stringResource(R.string.dt_usual_week))
        DfCard(padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            val days = listOf(1, 2, 3, 4, 5, 6, 0)
            days.forEachIndexed { i, dow ->
                var open by remember { mutableStateOf(false) }
                val cur = kinds.find { it.id == p.usualWeek.getOrNull(dow) }
                DfListRow(long[dow], divider = i < days.lastIndex, onClick = { open = true }, trailing = {
                    Box {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(cur?.let { "${it.icon} ${it.name}" } ?: "—", style = Df.type.bodyStrong, color = Df.colors.ink)
                            Icon(Icons.Filled.KeyboardArrowDown, null, tint = Df.colors.mut)
                        }
                        androidx.compose.material3.DropdownMenu(open, { open = false }, containerColor = Df.colors.surf) {
                            kinds.forEach { k -> androidx.compose.material3.DropdownMenuItem(text = { Text("${k.icon} ${k.name}",
                                style = Df.type.body, color = Df.colors.ink) },
                                onClick = { open = false; vm.act { DayTypesRepo.setUsual(dow, k.id) } }) }
                        }
                    }
                })
            }
        }
        Note2(stringResource(R.string.dt_usual_note))
        SecHead(stringResource(R.string.dt_grid))
        DfCard(padding = PaddingValues(Space.m)) {
            Row { Spacer(Modifier.weight(1f)); kinds.forEach { k -> Text(k.icon, fontSize = 16.sp, textAlign = TextAlign.Center,
                modifier = Modifier.width(Size.touch)) } }
            Text(stringResource(R.string.dt_grid_routines), style = Df.type.label, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
            items.first.forEach { m -> GridRow(vm, "${m.icon} ${m.name}", m.kinds, kinds) { k -> vm.act { DayTypesRepo.toggle(m.id, true, k) } } }
            Text(stringResource(R.string.dt_grid_habits), style = Df.type.label, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
            items.second.forEach { h -> GridRow(vm, "${h.icon} ${h.name}", h.kinds, kinds) { k -> vm.act { DayTypesRepo.toggle(h.id, false, k) } } }
            Text(stringResource(R.string.dt_grid_note), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.m))
        }
        DfTextButton(stringResource(R.string.dt_restart), { vm.uiSheet = UiSheet.KindPresets })
    }
}

@Composable
private fun Note2(t: String) = Text(t, style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s, start = 2.dp))

/** The preset that fits the main welcome answer (office worker when there is none). */
fun suggestedPreset(answers: List<String>) = answers.firstOrNull()?.let { ANSWERS[it]?.preset } ?: "office"

@Composable
private fun GridRow(vm: Vm, name: String, stored: String?, kinds: List<DayKind>, onToggle: (String) -> Unit) {
    val on = parseKinds(stored)
    // with large text the name gets its own line, so it isn't cut to "I wo…" (the boxes stay under their icons)
    val stacked = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    if (stacked) Text(name, style = Df.type.body, color = Df.colors.ink, modifier = Modifier.padding(top = Space.s))
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (stacked) Spacer(Modifier.weight(1f))
        else Text(name, style = Df.type.body, color = Df.colors.ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        kinds.forEach { k ->
            val checked = onKind(on, k.id)
            val desc = stringResource(R.string.dt_grid_cell, name, k.name)
            Box(Modifier.size(Size.touch).toggleable(checked, role = Role.Checkbox) { onToggle(k.id) }.semantics { contentDescription = desc },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(28.dp).clip(RoundedCornerShape(Radius.check)).background(if (checked) Df.colors.acc else Df.colors.surf2),
                    contentAlignment = Alignment.Center) { if (checked) Icon(Icons.Filled.Check, null, tint = Df.colors.accInk,
                        modifier = Modifier.size(18.dp)) }
            }
        }
    }
}

/** The four suggested lists; choosing one replaces the kinds and the usual week (routines and habits stay). */
@Composable
private fun PresetList(vm: Vm, title: String, after: () -> Unit = {}) {
    if (title.isNotEmpty()) SecHead(title)
    KIND_PRESETS.values.forEach { pr ->
        DfCard(Modifier.padding(bottom = Space.s), onClick = { vm.act { DayTypesRepo.applyPreset(pr.key) }; after() }) {
            Text(pr.name, style = Df.type.bodyStrong, color = Df.colors.ink)
            Text(pr.kinds.joinToString(", ") { "${it.icon} ${it.name}" }, style = Df.type.caption, color = Df.colors.mut)
        }
    }
    Note2(stringResource(R.string.dt_start_note))
}

@Composable
fun KindPresetsSheet(vm: Vm, close: () -> Unit) = DfBottomSheet(close, title = stringResource(R.string.dt_restart)) {
    Text(stringResource(R.string.dt_restart_sub), style = Df.type.body, color = Df.colors.mut)
    Column(Modifier.verticalScroll(rememberScrollState())) { PresetList(vm, "", close) }
}

/** Add or edit one kind of day: name, one of 16 icons, what's on to start with (new), "new things start paused". */
@Composable
fun KindEditSheet(vm: Vm, id: String?, close: () -> Unit) {
    val existing = vm.kinds.value.find { it.id == id }
    var name by remember(id) { mutableStateOf(existing?.name ?: "") }
    var icon by remember(id) { mutableStateOf(existing?.icon ?: KIND_EMOJIS[0]) }
    var rest by remember(id) { mutableStateOf(existing?.newPaused ?: false) }
    var copy by remember(id) { mutableStateOf(vm.kinds.value.firstOrNull()?.id ?: "all") }
    var confirmDelete by remember { mutableStateOf(false) }
    val long = stringArrayResource(R.array.dow_long).toList()
    DfBottomSheet(close, title = stringResource(if (existing == null) R.string.dt_new else R.string.dt_edit)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(56.dp).clip(RoundedCornerShape(Radius.tile)).background(Df.colors.surf2),
                contentAlignment = Alignment.Center) { Text(icon, fontSize = 28.sp) }
            Spacer(Modifier.width(Space.m))
            DfTextField(stringResource(R.string.dt_name), name, { name = it.take(20) }, Modifier.weight(1f), stringResource(R.string.dt_name_hint))
        }
        Label(stringResource(R.string.dt_icon))
        LazyVerticalGrid(GridCells.Adaptive(Size.touch), Modifier.fillMaxWidth().heightIn(max = 160.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(KIND_EMOJIS) { e ->
                Box(Modifier.aspectRatio(1f).clip(RoundedCornerShape(Radius.check))
                    .background(if (e == icon) Df.colors.acc.copy(alpha = .3f) else Df.colors.surf2)
                    .then(if (e == icon) Modifier.border(2.dp, Df.colors.accText, RoundedCornerShape(Radius.check)) else Modifier)
                    .selectable(e == icon,
                        role = Role.RadioButton) { icon = e }.semantics { contentDescription = e }, contentAlignment = Alignment.Center) { Text(e,
                        fontSize = 20.sp) }
            }
        }
        if (existing == null) {
            Label(stringResource(R.string.dt_copy))
            FlowRowCompat {
                vm.kinds.value.forEach { k -> DfPill(stringResource(R.string.dt_copy_same, "${k.icon} ${k.name}"), selected = copy == k.id,
                    check = false, onClick = { copy = k.id }) }
                DfPill(stringResource(R.string.dt_copy_all), selected = copy == "all", check = false, onClick = { copy = "all" })
                DfPill(stringResource(R.string.dt_copy_none), selected = copy == "none", check = false, onClick = { copy = "none" })
            }
        }
        DfCard(Modifier.padding(top = Space.m), padding = PaddingValues(horizontal = Space.l, vertical = 2.dp)) {
            DfSwitchRow(stringResource(R.string.dt_rest), rest, { rest = it }, subtitle = stringResource(R.string.dt_rest_sub), divider = false)
        }
        DfButton(stringResource(if (existing == null) R.string.dt_add_btn else R.string.save), {
            if (name.isNotBlank()) { vm.act { if (existing == null) DayTypesRepo.add(name, icon, rest,
                copy) else DayTypesRepo.edit(existing.copy(name = name.trim(), icon = icon, newPaused = rest)) }; close() }
        }, Modifier.fillMaxWidth().padding(top = Space.l), enabled = name.isNotBlank())
        if (existing != null) {
            if (vm.kinds.value.size > MIN_KINDS) DfButton(stringResource(R.string.delete), { confirmDelete = true },
                Modifier.fillMaxWidth().padding(top = Space.s), kind = DfButtonKind.Danger)
            else Note2(stringResource(R.string.dt_keep_min, MIN_KINDS))
        }
    }
    if (confirmDelete && existing != null) {
        val p = vm.prefs.value; val wd = (0..6).filter { p.usualWeek.getOrNull(it) == existing.id }
        val to = vm.kinds.value.first { it.id != existing.id }
        DfDialog(stringResource(R.string.dt_delete_q, existing.name), confirm = stringResource(R.string.delete) to {
            confirmDelete = false; close(); vm.act { DayTypesRepo.delete(existing.id) } },
            onDismissRequest = { confirmDelete = false },
            text = (if (wd.isNotEmpty()) stringResource(R.string.dt_delete_moves, wd.toSet().daysText(long),
                "${to.icon} ${to.name}") + " " else "") + stringResource(R.string.dt_delete_rest),
            dismiss = stringResource(R.string.cancel) to { confirmDelete = false }, destructive = true)
    }
}
