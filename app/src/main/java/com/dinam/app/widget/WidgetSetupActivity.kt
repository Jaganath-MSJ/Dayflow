package com.dinam.app.widget

import com.dinam.app.NO_TIME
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
import com.dinam.app.R
import com.dinam.app.data.*
import com.dinam.app.ui.design.*
import kotlinx.coroutines.launch

/**
 * Set up a home-screen widget (RELEASE_1.1.0 §12): shown when a widget is added, and again from touch and hold
 * (widgetFeatures="reconfigurable": the launcher's settings or edit button on the widget).
 * Each widget keeps its own setup (PrefsStore.widgetSetup).
 */
class WidgetSetupActivity : ComponentActivity() {
    private enum class Kind { Today, Routines }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val id = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID) ?: AppWidgetManager.INVALID_APPWIDGET_ID
        // backing out leaves the widget as it was, and a new one is still added, with the defaults
        // (RESULT_CANCELED would make the launcher drop a widget being added)
        setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) { finish(); return }
        val kind = when (AppWidgetManager.getInstance(this).getAppWidgetInfo(id)?.provider?.className) {
            MomentsReceiver::class.java.name -> Kind.Routines
            else -> Kind.Today
        }
        lifecycleScope.launch {
            if (runCatching { Repo.init(applicationContext) }.isFailure) {   // the app shows what's wrong, not a crash
                startActivity(android.content.Intent(this@WidgetSetupActivity, com.dinam.app.MainActivity::class.java)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); finish(); return@launch
            }
            val start = SettingsRepo.store.widgetSetup(id)
            val prefs = SettingsRepo.current()
            val routines = Repo.dao.routinesOnce().filter { it.type == RoutineType.Routine }.sortedBy { it.usualTime ?: NO_TIME }
            setContent {
                val dark = when (prefs.theme) { Theme.Light -> false; Theme.Dark -> true; Theme.Follow -> isSystemInDarkTheme() }
                DfTheme(dark) {
                    var s by remember { mutableStateOf(start) }
                    Column(Modifier.fillMaxSize().background(Df.colors.bg).systemBarsPadding()) {
                        DfTopBar(stringResource(when (kind) { Kind.Today -> R.string.ws_title_today
                            Kind.Routines -> R.string.ws_title_routines }), onBack = { finish() })
                        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = Space.gutter)) {
                            when (kind) {
                                Kind.Today -> TodaySetup(s) { s = it }
                                Kind.Routines -> RoutinesSetup(s, routines) { s = it }
                            }
                            Text(stringResource(R.string.ws_bg_note), style = Df.type.caption, color = Df.colors.mut,
                                modifier = Modifier.padding(top = Space.l))
                        }
                        DfButton(stringResource(R.string.ws_save), { save(id, s) }, Modifier.fillMaxWidth().padding(Space.gutter))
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
    Text(stringResource(R.string.ws_rows_note), style = Df.type.caption, color = Df.colors.mut, modifier = Modifier.padding(top = Space.s))
}

@Composable private fun RoutinesSetup(s: WidgetSetup, routines: List<Routine>, onChange: (WidgetSetup) -> Unit) {
    DfSectionHeader(stringResource(R.string.ws_pick))
    Text(stringResource(R.string.ws_pick_note), style = Df.type.caption, color = Df.colors.mut)
    // nothing stored = all (routines added later show too), so all start ticked; ticking every one stores "all" again,
    // and the last one can't be unticked
    val ids = routines.map { it.id }
    val picked = s.routines.filter { it in ids }.ifEmpty { ids }
    DfCard(Modifier.padding(top = Space.s)) {
        routines.forEach { m ->
            CheckRow(m.id in picked, { want ->
                val next = if (want) picked + m.id else picked - m.id
                if (next.isNotEmpty()) onChange(s.copy(routines = if (next.containsAll(ids)) emptyList() else next))
            }, "${m.icon} ${m.name}")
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

