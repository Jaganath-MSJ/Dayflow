package com.dayflow.app.ui.nav

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dayflow.app.R
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.dayflow.app.col
import com.dayflow.app.ui.*
import com.dayflow.app.ui.design.*

/**
 * The 1.1.0 frame around every screen: the four tabs, Settings (from the gear on Today), the full-screen routine
 * runner, the legacy sheets and the toast. Tab contents are still the 1.0 screens until phase 3 rebuilds them;
 * they keep their own dark look inside [Legacy].
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppShell(vm: Vm) {
    val nav = vm.nav
    val keyboard = WindowInsets.isImeVisible
    val showBar = nav.top is Route.Tab && !keyboard
    Box(Modifier.fillMaxSize().background(Df.colors.bg)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .then(if (showBar) Modifier else Modifier.windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom)))) {
                NavDisplay(
                    backStack = nav.backStack,
                    onBack = { nav.back() },
                    entryProvider = { route -> NavEntry(route) { Page(vm, it) } },
                )
            }
            if (showBar) TabBar(nav.tab) { nav.selectTab(it) }
        }
        DayflowTheme(vm.prefs.value.accent) { Sheets(vm) }   // 1.0 sheets: their own window, no background box
        DfToastHost(vm.toasts, Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
            .padding(bottom = if (showBar) Size.tabBar else 0.dp))
    }
}

@Composable
private fun Page(vm: Vm, route: Route) {
    when (route) {
        is Route.Tab -> TabPage(vm, route)
        Route.Settings -> SettingsScreen(vm)
        is Route.SettingsPage -> SettingsPageScreen(vm, route.page)
        Route.LegacySettings -> Column(Modifier.fillMaxSize()) {
            DfTopBar(stringResource(R.string.settings_current), onBack = { vm.nav.back() })
            Legacy(vm) { MoreScreen(vm) }
        }
        Route.Runner -> Legacy(vm) { Runner(vm) }
        Route.DesignSample -> DesignSampleScreen(onBack = { vm.nav.back() })
    }
}

@Composable
private fun TabPage(vm: Vm, tab: Route.Tab) {
    Column(Modifier.fillMaxSize()) {
        DfTopBar(stringResource(tab.label)) {
            if (tab == Route.Tab.Today)
                DfIconButton(Icons.Filled.Settings, stringResource(R.string.settings_open), { vm.nav.open(Route.Settings) }, tint = Df.colors.mut)
        }
        Box(Modifier.weight(1f)) {
            Legacy(vm) {
                when (tab) {
                    Route.Tab.Today -> TodayScreen(vm)
                    Route.Tab.Plan -> TasksScreen(vm)
                    Route.Tab.Routines -> MomentsScreen(vm)
                    Route.Tab.Progress -> StatsScreen(vm)
                }
            }
            if (tab == Route.Tab.Plan || tab == Route.Tab.Routines) LegacyFab(vm, tab)
        }
    }
}

/** 1.0 screens keep their old dark theme and background until phase 3 rebuilds them. */
@Composable
private fun Legacy(vm: Vm, content: @Composable () -> Unit) =
    DayflowTheme(vm.prefs.value.accent) { Box(Modifier.fillMaxSize().background(C.bg)) { content() } }

@Composable
private fun BoxScope.LegacyFab(vm: Vm, tab: Route.Tab) {
    val acc = LocalAcc.current
    val label = if (tab == Route.Tab.Plan) "New task" else "New moment"
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp).size(56.dp)
        .clip(RoundedCornerShape(18.dp)).background(Brush.horizontalGradient(listOf(acc.first, acc.second)))
        .clickable(role = Role.Button) { vm.openSheet(if (tab == Route.Tab.Plan) "task" else "moment") }
        .semantics { contentDescription = label },
        contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, null, tint = col("#1A1206")) }
}

/** The bottom tab bar: icon in an accent pill when selected, text label always shown. */
@Composable
private fun TabBar(current: Route.Tab, onSelect: (Route.Tab) -> Unit) {
    val c = Df.colors
    Column(Modifier.fillMaxWidth().background(c.surf).windowInsetsPadding(WindowInsets.navigationBars)) {
        HorizontalDivider(thickness = 1.dp, color = c.line)
        Row(Modifier.fillMaxWidth().height(Size.tabBar - 1.dp).selectableGroup()) {
            Route.Tab.entries.forEach { t ->
                val on = t == current
                Column(Modifier.weight(1f).fillMaxHeight().selectable(selected = on, role = Role.Tab) { onSelect(t) },
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Box(Modifier.clip(RoundedCornerShape(Radius.pill))
                        .background(if (on) c.acc.copy(alpha = .28f) else c.surf).padding(horizontal = 18.dp, vertical = 3.dp)) {
                        Icon(t.icon, contentDescription = null, tint = if (on) c.ink else c.mut, modifier = Modifier.size(Size.icon))
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(stringResource(t.label), style = Df.type.label.copy(fontSize = 12.sp),
                        color = if (on) c.ink else c.mut)
                }
            }
        }
    }
}
