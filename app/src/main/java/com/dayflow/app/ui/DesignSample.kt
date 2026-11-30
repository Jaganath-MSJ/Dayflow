package com.dayflow.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dayflow.app.R
import com.dayflow.app.ui.design.*
import com.dayflow.app.ui.icons.WaterDrop
import androidx.compose.material.icons.Icons

/**
 * Debug builds (Settings › Design system): every shared component on one screen, with a Light / Dark switch.
 * Uses only design-system parts — the reference for rebuilding screens in phase 3.
 */
@Composable
fun DesignSampleScreen(onBack: () -> Unit) {
    var theme by remember { mutableIntStateOf(0) }   // 0 follow, 1 light, 2 dark
    val dark = when (theme) { 1 -> false; 2 -> true; else -> isSystemInDarkTheme() }
    DfTheme(dark) {
        val toasts = remember { DfToastState() }
        Box(Modifier.fillMaxSize().background(Df.colors.bg)) {
            Column(Modifier.fillMaxSize()) {
                DfTopBar(stringResource(R.string.settings_design), onBack = onBack)
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = 96.dp)) {
                    Content(theme, { theme = it }, toasts)
                }
            }
            DfToastHost(toasts, Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun Content(theme: Int, setTheme: (Int) -> Unit, toasts: DfToastState) {
    val c = Df.colors
    DfSectionHeader(stringResource(R.string.sample_theme))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        listOf(R.string.sample_follow, R.string.sample_light, R.string.sample_dark).forEachIndexed { i, s ->
            DfPill(stringResource(s), selected = theme == i, onClick = { setTheme(i) })
        }
    }

    DfSectionHeader(stringResource(R.string.sample_cards))
    DfCard {
        Text(stringResource(R.string.sample_card_title), style = Df.type.title, color = c.ink)
        Text(stringResource(R.string.sample_card_body), style = Df.type.caption, color = c.mut)
        Spacer(Modifier.height(Space.m))
        var water by remember { mutableStateOf(false) }
        var walk by remember { mutableStateOf(true) }
        DfListRow(stringResource(R.string.sample_row_water), subtitle = stringResource(R.string.sample_row_water_sub),
            leading = { DfIconTile(Icons.Filled.WaterDrop, Hue.teal) },
            trailing = { DfCheck(water, { water = it }, stringResource(R.string.sample_row_water)) })
        DfListRow(stringResource(R.string.sample_row_walk), divider = false,
            trailing = { DfCheck(walk, { walk = it }, stringResource(R.string.sample_row_walk)) })
    }

    DfSectionHeader(stringResource(R.string.sample_pills))
    var pill by remember { mutableIntStateOf(1) }
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s), verticalAlignment = Alignment.CenterVertically) {
        listOf(R.string.sample_pill_all, R.string.sample_pill_today, R.string.sample_pill_week).forEachIndexed { i, s ->
            DfPill(stringResource(s), selected = pill == i, onClick = { pill = i })
        }
        DfPill("4")
    }

    DfSectionHeader(stringResource(R.string.sample_switches))
    DfCard(padding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
        var a by remember { mutableStateOf(true) }
        var b by remember { mutableStateOf(false) }
        DfSwitchRow(stringResource(R.string.sample_switch_reminders), a, { a = it })
        DfSwitchRow(stringResource(R.string.sample_switch_quiet), b, { b = it },
            subtitle = stringResource(R.string.sample_switch_quiet_sub), divider = false)
    }
    Spacer(Modifier.height(Space.m))
    var wake by remember { mutableStateOf("06:30") }
    DfTimeField(stringResource(R.string.sample_wake), wake, { wake = it })

    DfSectionHeader(stringResource(R.string.sample_buttons))
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        DfButton(stringResource(R.string.sample_primary), {})
        DfButton(stringResource(R.string.sample_secondary), {}, kind = DfButtonKind.Secondary)
        DfButton(stringResource(R.string.sample_danger), {}, kind = DfButtonKind.Danger)
    }

    DfSectionHeader(stringResource(R.string.sample_overlays))
    var sheet by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    val deleted = stringResource(R.string.sample_toast); val undone = stringResource(R.string.sample_undone)
    Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
        DfButton(stringResource(R.string.sample_open_sheet), { sheet = true }, kind = DfButtonKind.Secondary)
        DfButton(stringResource(R.string.sample_open_dialog), { dialog = true }, kind = DfButtonKind.Secondary)
    }
    Spacer(Modifier.height(Space.s))
    DfButton(stringResource(R.string.sample_show_toast), { toasts.show(deleted) { toasts.show(undone) } }, kind = DfButtonKind.Secondary)
    if (sheet) DfBottomSheet({ sheet = false }, title = stringResource(R.string.sample_sheet_title)) {
        Text(stringResource(R.string.sample_sheet_body), style = Df.type.body, color = c.mut)
        Spacer(Modifier.height(Space.l))
        Row(horizontalArrangement = Arrangement.spacedBy(Space.s)) {
            DfButton(stringResource(R.string.ds_cancel), { sheet = false }, Modifier.weight(1f), kind = DfButtonKind.Secondary)
            DfButton(stringResource(R.string.ds_ok), { sheet = false }, Modifier.weight(1f))
        }
    }
    if (dialog) DfDialog(stringResource(R.string.sample_dialog_title),
        confirm = stringResource(R.string.sample_danger) to { dialog = false; toasts.show(deleted) { toasts.show(undone) } },
        onDismissRequest = { dialog = false }, text = stringResource(R.string.sample_dialog_body),
        dismiss = stringResource(R.string.ds_cancel) to { dialog = false }, destructive = true)

    DfSectionHeader(stringResource(R.string.sample_dots))
    var step by remember { mutableIntStateOf(1) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.m)) {
        DfProgressDots(4, step)
        DfTextButton(stringResource(R.string.sample_next), { step = (step + 1) % 4 })
    }
    Spacer(Modifier.height(Space.l))
    Text(stringResource(R.string.sample_digits), style = Df.type.body, color = c.ink)
    Text("0123456789", style = Df.type.display, color = c.accText)
}
