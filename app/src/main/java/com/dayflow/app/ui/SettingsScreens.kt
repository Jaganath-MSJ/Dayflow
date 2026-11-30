package com.dayflow.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dayflow.app.BuildConfig
import com.dayflow.app.R
import com.dayflow.app.ui.design.*
import com.dayflow.app.ui.icons.ChevronRight
import com.dayflow.app.ui.nav.Route
import com.dayflow.app.ui.nav.SettingsSection

/** Settings, opened from the gear on Today. Built only from design-system parts. */
@Composable
fun SettingsScreen(vm: Vm) {
    Column(Modifier.fillMaxSize()) {
        DfTopBar(stringResource(R.string.settings), onBack = { vm.nav.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter).padding(bottom = Space.xl)) {
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                val pages = SettingsSection.entries
                pages.forEachIndexed { i, s ->
                    DfListRow(stringResource(s.title), subtitle = stringResource(s.sub), divider = i < pages.lastIndex,
                        leading = { DfIconTile(s.icon, s.hue) }, trailing = { Chevron() },
                        onClick = { vm.nav.open(Route.SettingsPage(s)) })
                }
            }
            Spacer(Modifier.height(Space.l))
            DfCard(padding = PaddingValues(horizontal = Space.l, vertical = Space.xs)) {
                DfListRow(stringResource(R.string.settings_current), subtitle = stringResource(R.string.settings_current_sub),
                    divider = BuildConfig.DEBUG, leading = { DfIconTile(Icons.Filled.Settings, Hue.slate) }, trailing = { Chevron() },
                    onClick = { vm.nav.open(Route.LegacySettings) })
                if (BuildConfig.DEBUG)
                    DfListRow(stringResource(R.string.settings_design), subtitle = stringResource(R.string.settings_design_sub),
                        divider = false, leading = { DfIconTile(Icons.Filled.Build, Hue.blue) }, trailing = { Chevron() },
                        onClick = { vm.nav.open(Route.DesignSample) })
            }
        }
    }
}

/** One settings page. Each is filled in during phase 5; until then it points to the 1.0 settings. */
@Composable
fun SettingsPageScreen(vm: Vm, page: SettingsSection) {
    Column(Modifier.fillMaxSize()) {
        DfTopBar(stringResource(page.title), onBack = { vm.nav.back() })
        Column(Modifier.padding(horizontal = Space.gutter)) {
            DfCard {
                Text(stringResource(R.string.settings_coming_title), style = Df.type.title, color = Df.colors.ink)
                Spacer(Modifier.height(Space.xs))
                Text(stringResource(R.string.settings_coming_body), style = Df.type.body, color = Df.colors.mut)
                Spacer(Modifier.height(Space.m))
                DfButton(stringResource(R.string.settings_open_current), { vm.nav.open(Route.LegacySettings) }, kind = DfButtonKind.Secondary)
            }
        }
    }
}

@Composable
private fun Chevron() = Icon(Icons.Filled.ChevronRight, contentDescription = null, tint = Df.colors.mut)
