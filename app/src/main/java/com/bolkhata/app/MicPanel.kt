package com.bolkhata.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** The microphone button and what it heard. */
@Composable
fun MicPanel(voice: VoiceViewModel, openModels: () -> Unit) {
    val state by voice.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var explaining by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) voice.listen()
    }
    val busy = state is VoiceState.Listening || state is VoiceState.Loading

    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterHorizontally,
    ) {
        FilledIconButton(
            onClick = {
                when {
                    state is VoiceState.Listening -> voice.stop()
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> {
                        denied = false
                        voice.listen()
                    }
                    else -> explaining = true
                }
            },
            modifier = Modifier.size(96.dp),
            enabled = state !is VoiceState.Loading,
        ) {
            when (state) {
                VoiceState.Loading -> CircularProgressIndicator()
                is VoiceState.Listening ->
                    Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.mic_stop), Modifier.size(48.dp))
                else -> Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.mic_start), Modifier.size(48.dp))
            }
        }
        val text = when (val current = state) {
            VoiceState.Idle -> stringResource(if (denied) R.string.mic_denied else R.string.mic_hint)
            VoiceState.Loading -> stringResource(R.string.mic_loading)
            is VoiceState.Listening -> current.text.ifEmpty { stringResource(R.string.mic_listening) }
            is VoiceState.Heard -> current.text.ifEmpty { stringResource(R.string.mic_silence) }
            VoiceState.NoModel -> stringResource(R.string.mic_no_model)
            VoiceState.Failed -> stringResource(R.string.mic_failed)
        }
        Text(
            text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        when {
            busy -> TextButton(voice::cancel) { Text(stringResource(R.string.cancel)) }
            state is VoiceState.NoModel -> TextButton(openModels) { Text(stringResource(R.string.models)) }
            // After two refusals Android no longer asks, so the way back is the system settings.
            denied -> TextButton({
                val app = Uri.fromParts("package", context.packageName, null)
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
            }) { Text(stringResource(R.string.open_settings)) }
        }
    }

    if (explaining) {
        AlertDialog(
            onDismissRequest = { explaining = false },
            title = { Text(stringResource(R.string.mic_permission_title)) },
            text = { Text(stringResource(R.string.mic_permission_text)) },
            confirmButton = {
                TextButton({
                    explaining = false
                    permission.launch(Manifest.permission.RECORD_AUDIO)
                }) { Text(stringResource(R.string.mic_permission_ok)) }
            },
            dismissButton = { TextButton({ explaining = false }) { Text(stringResource(R.string.not_now)) } },
        )
    }
}
