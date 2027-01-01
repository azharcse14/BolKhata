package com.bolkhata.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate

/** The part of the settings that is not about models. */
@Composable
fun DataSection(viewModel: DataViewModel) {
    val result by viewModel.result.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf(false) }
    var licenses by rememberSaveable { mutableStateOf(false) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) viewModel.export(uri)
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.import(uri)
    }

    Column(Modifier.padding(vertical = 8.dp), Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.your_data),
            Modifier.semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(stringResource(R.string.export_note))
        OutlinedButton({ export.launch("bolkhata-${LocalDate.now()}.json") }, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.export_data))
        }
        // Not every file app knows the type of a .json file.
        OutlinedButton({ import.launch("*/*") }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.import_data)) }
        val message = when (val current = result) {
            null -> ""
            DataResult.Exported -> stringResource(R.string.export_done)
            DataResult.ExportFailed -> stringResource(R.string.export_failed)
            is DataResult.Imported -> stringResource(R.string.import_done, formatNumber(current.count))
            DataResult.ImportFailed -> stringResource(R.string.import_failed)
        }
        Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        TextButton({ deleting = true }) {
            Text(stringResource(R.string.delete_all), color = MaterialTheme.colorScheme.error)
        }
        TextButton({ licenses = true }) { Text(stringResource(R.string.licenses)) }
    }

    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_all)) },
            text = { Text(stringResource(R.string.delete_all_text)) },
            confirmButton = {
                TextButton({ deleting = false; viewModel.deleteEverything() }) {
                    Text(stringResource(R.string.delete_all), color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton({ deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (licenses) Licenses { licenses = false }
}

@Composable
private fun Licenses(close: () -> Unit) {
    val context = LocalContext.current
    val paragraphs = remember {
        context.assets.open("licenses.txt").bufferedReader().use { it.readText() }.split(Regex("\n\\s*\n"))
    }
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding()) {
                TextButton(close) { Text(stringResource(R.string.back)) }
                LazyColumn(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(paragraphs) { Text(it, style = MaterialTheme.typography.bodySmall) }
                }
            }
        }
    }
}
