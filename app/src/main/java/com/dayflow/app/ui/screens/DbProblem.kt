package com.dayflow.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import com.dayflow.app.R
import com.dayflow.app.data.BackupRepo
import com.dayflow.app.logError
import com.dayflow.app.ui.design.*
import kotlinx.coroutines.launch

/**
 * Shown instead of the app when the database can't be opened (A6): a failed upgrade or a damaged file. Nothing is
 * changed; the person can save the raw data files and close the app, instead of a crash on every start.
 */
@Composable
fun DbProblemScreen(error: Throwable, onClose: () -> Unit) {
    val ctx = LocalContext.current; val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.db_problem_saved); val failed = stringResource(R.string.db_problem_failed)
    var result by remember { mutableStateOf<String?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) scope.launch {
            result = runCatching { BackupRepo.exportRawFiles(ctx, uri) }.onFailure { logError("raw export", it) }.fold({ saved }, { failed })
        }
    }
    Column(Modifier.fillMaxSize().background(Df.colors.bg).windowInsetsPadding(WindowInsets.safeDrawing)
        .verticalScroll(rememberScrollState()).padding(Space.l), verticalArrangement = Arrangement.spacedBy(Space.m)) {
        Text(stringResource(R.string.db_problem_title), style = Df.type.headline, color = Df.colors.ink, modifier = Modifier.semantics { heading() })
        Text(stringResource(R.string.db_problem_body), style = Df.type.body, color = Df.colors.ink)
        Text(error.javaClass.simpleName + (error.message?.let { ": " + it.take(300) } ?: ""), style = Df.type.caption, color = Df.colors.mut)
        DfButton(stringResource(R.string.db_problem_save), { save.launch("dayflow-data.zip") }, Modifier.fillMaxWidth())
        result?.let { Text(it, style = Df.type.body, color = Df.colors.ink) }
        DfTextButton(stringResource(R.string.db_problem_close), onClose, Modifier.fillMaxWidth())
    }
}
