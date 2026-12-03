package com.dayflow.app.widget

import com.dayflow.app.NO_TIME
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.lifecycleScope
import com.dayflow.app.R
import com.dayflow.app.data.*
import com.dayflow.app.fmtMl
import com.dayflow.app.ui.design.*
import kotlinx.coroutines.launch

/**
 * Set up a home-screen widget (RELEASE_1.1.0 §12): shown when a widget is added, and again from touch and hold
 * (widgetFeatures="reconfigurable|configuration_optional"). Each widget keeps its own setup (PrefsStore.widgetSetup).
 */
class WidgetSetupActivity : ComponentActivity() {
    private enum class Kind { Today, Water, Routines }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // backing out leaves the widget as it was (a new one keeps its defaults: configuration_optional)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val kind = when (AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className) {
            WaterReceiver::class.java.name -> Kind.Water
            MomentsReceiver::class.java.name -> Kind.Routines
            else -> Kind.Today
        }
        lifecycleScope.launch {
            Repo.init(applicationContext)
            val start = SettingsRepo.store.widgetSetup(id)
            val prefs = SettingsRepo.current()
            val routines = Repo.dao.routinesOnce().filter { it.type == RoutineType.Routine }.sortedBy { it.usualTime ?: NO_TIME }
            setContent {
                val dark = when (prefs.theme) { Theme.Light -> false; Theme.Dark -> true; Theme.Follow -> isSystemInDarkTheme() }
                DfTheme(dark) {
                    var s by remember { mutableStateOf(start) }
                    Column(Modifier.fillMaxSize().background(Df.colors.bg).systemBarsPadding()) {
                        DfTopBar(stringResource(when (kind) { Kind.Today -> R.string.ws_title_today; Kind.Water -> R.string.ws_title_water
                            Kind.Routines -> R.string.ws_title_routines }), onBack = { finish() })
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)) {
                            when (kind) {
                                Kind.Today -> TodaySetup(s) { s = it }
                                Kind.Water -> WaterSetup(s, prefs.glassMl) { s = it }
                                Kind.Routines -> RoutinesSetup(s, routines) { s = it }
                            }
                            Text(stringResource(R.string.ws_bg_note), style = Df.type.caption, color = Df.colors.mut,
                                modifier = Modifier.padding(top = Space.l))
                        }
                        DfButton(stringResource(R.string.ws_add_widget), { save(id, s) }, Modifier.fillMaxWidth().padding(Space.gutter))
                    }
                }
            }
        }
    }

    private fun save(id: Int, s: WidgetSetup) = lifecycleScope.launch {
        SettingsRepo.store.widgetSetup(id, s)
        Repo.touch()   // live widget sessions reload their setup
        refreshAll(applicationContext)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        finish()
    }
}

@Composable private fun TodaySetup(s: WidgetSetup, onChange: (WidgetSetup) -> Unit) {
    DfSectionHeader(stringResource(R.string.ws_show))
    DfCard {
        listOf("next" to R.string.ws_next, "tasks" to R.string.ws_tasks, "habits" to R.string.ws_habits, "water" to R.string.ws_water).forEach { (key, label) ->
            CheckRow(key in s.show, { on -> onChange(s.copy(show = if (on) s.show + key else s.show - key)) }, stringResource(label))
        }
    }
    DfSectionHeader(stringResource(R.string.ws_rows), Modifier.padding(top = Space.m))
    DfSegmented(listOf(3 to "3", 4 to "4", 6 to "6"), s.rows.let { if (it in setOf(3, 4, 6)) it else 4 }, { onChange(s.copy(rows = it)) })
}

@Composable private fun WaterSetup(s: WidgetSetup, glass: Int, onChange: (WidgetSetup) -> Unit) {
    DfSectionHeader(stringResource(R.string.ws_add_amount))
    DfSegmented(listOf("glass" to stringResource(R.string.ws_glass, fmtMl(glass)), "500" to fmtMl(500), "1000" to fmtMl(1000)),
        s.waterAdd.takeIf { it in setOf("glass", "500", "1000") } ?: "glass", { onChange(s.copy(waterAdd = it)) })
}

@Composable private fun RoutinesSetup(s: WidgetSetup, routines: List<Routine>, onChange: (WidgetSetup) -> Unit) {
    DfSectionHeader(stringResource(R.string.ws_pick))
    Text(stringResource(R.string.ws_pick_note), style = Df.type.caption, color = Df.colors.mut)
    DfCard(Modifier.padding(top = Space.s)) {
        routines.forEach { m ->
            CheckRow(m.id in s.routines, { want -> onChange(s.copy(routines = if (want) s.routines + m.id else s.routines - m.id)) }, "${m.icon} ${m.name}")
        }
    }
    DfSectionHeader(stringResource(R.string.ws_done), Modifier.padding(top = Space.m))
    DfSegmented(listOf("hide" to stringResource(R.string.ws_done_hide), "dim" to stringResource(R.string.ws_done_dim)), s.doneRoutines,
        { onChange(s.copy(doneRoutines = it)) })
}

/** A checkbox with its name beside it; the whole row toggles. */
@Composable private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, label: String) {
    Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange), verticalAlignment = Alignment.CenterVertically) {
        DfCheck(checked, onChange, label, Modifier.clearAndSetSemantics { })
        Text(label, style = Df.type.body, color = Df.colors.ink, modifier = Modifier.padding(start = Space.s))
    }
}
