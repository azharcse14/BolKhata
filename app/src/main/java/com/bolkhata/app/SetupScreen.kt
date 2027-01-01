package com.bolkhata.app

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bolkhata.core.models.ModelError
import com.bolkhata.core.models.ModelState

@Composable
fun SetupScreen(viewModel: SetupViewModel, data: DataViewModel, firstRun: Boolean, close: () -> Unit) {
    Scaffold(
        bottomBar = {
            OutlinedButton(close, Modifier.fillMaxWidth().padding(16.dp).padding(bottom = 24.dp)) {
                Text(stringResource(if (firstRun) R.string.not_now else R.string.done))
            }
        },
    ) { padding ->
        LazyColumn(Modifier.padding(padding).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Column(Modifier.padding(top = 16.dp), Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(if (firstRun) R.string.setup_title else R.string.settings),
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    Text(stringResource(R.string.setup_intro))
                    Text(stringResource(R.string.device_info, formatNumber(viewModel.ramGB), formatSize(viewModel.freeBytes)))
                }
            }
            section(R.string.recommended, viewModel.recommended, viewModel)
            section(R.string.other_models, viewModel.others, viewModel)
            if (!firstRun) item { DataSection(data) }
        }
    }
}

private fun LazyListScope.section(title: Int, models: List<ModelItem>, viewModel: SetupViewModel) {
    item { Text(stringResource(title), Modifier.padding(top = 8.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium) }
    items(models, { it.key }) { ModelCard(it, viewModel) }
}

@Composable
private fun ModelCard(item: ModelItem, viewModel: SetupViewModel) {
    val state by remember(item) { viewModel.state(item) }.collectAsStateWithLifecycle(null)
    val title = item.title ?: stringResource(R.string.voice_model)
    var asking by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) viewModel.import(item, uri)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.model_info, formatSize(item.sizeBytes), formatNumber(item.minRamGB)))
            if (item.minRamGB > viewModel.ramGB) {
                Text(stringResource(R.string.too_big), color = MaterialTheme.colorScheme.error)
            }
            when (val current = state) {
                null -> {}
                ModelState.NotInstalled, is ModelState.Failed -> {
                    if (current is ModelState.Failed) {
                        Text(stringResource(errorText(current.reason)), color = MaterialTheme.colorScheme.error)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val label = stringResource(R.string.download_named, title)
                        Button({ asking = true }, Modifier.semantics { contentDescription = label }) {
                            Text(stringResource(if (current is ModelState.Failed) R.string.retry else R.string.download))
                        }
                        // A picked file can only be one of the two voice files, so this is for single-file models.
                        if (item.specs.size == 1) {
                            TextButton({ picker.launch("*/*") }) { Text(stringResource(R.string.import_file)) }
                        }
                    }
                }
                is ModelState.Downloading -> {
                    LinearProgressIndicator({ current.bytes.toFloat() / current.total }, Modifier.fillMaxWidth())
                    val progress = stringResource(R.string.progress, formatSize(current.bytes), formatSize(current.total))
                    Text(if (current.waiting) stringResource(R.string.waiting, progress) else progress)
                    TextButton({ viewModel.cancel(item) }) { Text(stringResource(R.string.cancel)) }
                }
                ModelState.Verifying -> {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(stringResource(R.string.verifying))
                }
                is ModelState.Installed -> Row(
                    Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.installed), color = MaterialTheme.colorScheme.primary)
                    TextButton({ deleting = true }) { Text(stringResource(R.string.delete)) }
                }
            }
        }
    }

    if (asking) ConsentDialog(item, title, viewModel) { asking = false }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            text = { Text(stringResource(R.string.delete_model, title)) },
            confirmButton = {
                TextButton({ deleting = false; viewModel.delete(item) }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ deleting = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ConsentDialog(item: ModelItem, title: String, viewModel: SetupViewModel, close: () -> Unit) {
    var wifiOnly by rememberSaveable { mutableStateOf(true) }
    // The download runs either way; without the permission there is only no progress notification.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { close() }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.download_title, title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.download_size, formatSize(item.sizeBytes)))
                Text(stringResource(R.string.download_free, formatSize(viewModel.freeBytes)))
                Text(stringResource(R.string.download_license, item.license))
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(wifiOnly, role = Role.Switch) { wifiOnly = it },
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.wifi_only))
                    Switch(wifiOnly, null)
                }
            }
        },
        confirmButton = {
            TextButton({
                viewModel.download(item, wifiOnly)
                if (Build.VERSION.SDK_INT >= 33) permission.launch(Manifest.permission.POST_NOTIFICATIONS) else close()
            }) { Text(stringResource(R.string.download)) }
        },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun errorText(reason: String): Int = when (ModelError.entries.find { it.name == reason }) {
    ModelError.NETWORK -> R.string.error_network
    ModelError.STORAGE -> R.string.error_storage
    ModelError.CORRUPT -> R.string.error_corrupt
    ModelError.SERVER, null -> R.string.error_server
}
