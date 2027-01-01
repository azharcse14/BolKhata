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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bolkhata.core.speech.MicrophoneBusyException
import com.bolkhata.core.session.NothingHeardException
import com.bolkhata.core.session.SessionState

/** The microphone button and what it heard. */
@Composable
fun MicPanel(voice: VoiceViewModel, openModels: () -> Unit) {
    val state by voice.state.collectAsStateWithLifecycle()
    val modelFailed by voice.modelFailed.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var explaining by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (granted) voice.listen()
    }
    val listening = state as? SessionState.Listening
    val waiting = listening?.ready == false || state is SessionState.Thinking

    Column(
        Modifier.fillMaxWidth().padding(16.dp),
        Arrangement.spacedBy(12.dp),
        Alignment.CenterHorizontally,
    ) {
        val pleaseWait = stringResource(R.string.please_wait)
        FilledIconButton(
            onClick = {
                when {
                    listening != null -> voice.stop()
                    context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED -> {
                        denied = false
                        voice.listen()
                    }
                    else -> explaining = true
                }
            },
            modifier = Modifier.size(96.dp),
            enabled = !waiting,
        ) {
            when {
                waiting -> CircularProgressIndicator(Modifier.semantics { contentDescription = pleaseWait })
                listening != null ->
                    Icon(painterResource(R.drawable.ic_stop), stringResource(R.string.mic_stop), Modifier.size(48.dp))
                else -> Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.mic_start), Modifier.size(48.dp))
            }
        }
        val noModel = (state as? SessionState.Error)?.cause is NoVoiceModelException
        val text = when (val current = state) {
            SessionState.Idle -> stringResource(if (denied) R.string.mic_denied else R.string.mic_hint)
            is SessionState.Listening -> current.text.ifEmpty {
                stringResource(if (current.ready) R.string.mic_listening else R.string.mic_loading)
            }
            is SessionState.Thinking -> current.text
            is SessionState.Confirming -> answer(current.draft, current.text)
            is SessionState.Saved -> current.result.person?.let {
                stringResource(R.string.saved_with_balance, it.name, formatAmount(it.balancePaisa))
            } ?: stringResource(R.string.saved)
            is SessionState.Error -> stringResource(
                when {
                    noModel -> R.string.mic_no_model
                    current.cause is MicrophoneBusyException -> R.string.mic_busy
                    current.cause is NothingHeardException -> R.string.mic_silence
                    else -> R.string.mic_failed
                },
            )
        }
        Text(
            text,
            Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
        )
        when {
            listening != null || state is SessionState.Thinking -> TextButton(voice::cancel) { Text(stringResource(R.string.cancel)) }
            noModel -> TextButton(openModels) { Text(stringResource(R.string.models)) }
            // After two refusals Android no longer asks, so the way back is the system settings.
            denied -> TextButton({
                val app = Uri.fromParts("package", context.packageName, null)
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
            }) { Text(stringResource(R.string.open_settings)) }
        }
        if (modelFailed) {
            Text(stringResource(R.string.model_failed), color = MaterialTheme.colorScheme.error, textAlign = TextAlign.Center)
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

@Composable
private fun answer(understood: Understood, heard: String): String = when (understood) {
    is Understood.NewEntry -> heard // the card is open
    is Understood.Balance ->
        if (understood.people.isEmpty()) stringResource(R.string.not_in_khata, understood.name)
        else understood.people.map { stringResource(R.string.balance_is, it.name, formatAmount(it.balancePaisa)) }
            .joinToString("\n")
    Understood.Nothing -> "“$heard”\n" + stringResource(R.string.not_understood)
}
