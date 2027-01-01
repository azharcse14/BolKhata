package com.bolkhata.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle

class MainActivity : ComponentActivity() {
    private val ledger by viewModels<LedgerViewModel>()
    private val voice by viewModels<VoiceViewModel>()
    private val setup by viewModels<SetupViewModel>()
    private val data by viewModels<DataViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                val firstRun by setup.needsSetup.collectAsStateWithLifecycle()
                var showModels by rememberSaveable { mutableStateOf(false) }
                val closeSetup = {
                    showModels = false
                    setup.finishSetup()
                }
                when {
                    firstRun == null -> {}
                    firstRun == true || showModels -> {
                        BackHandler(onBack = closeSetup)
                        SetupScreen(setup, data, firstRun == true, closeSetup)
                    }
                    else -> LedgerScreen(ledger, voice) { showModels = true }
                }
            }
        }
    }

    /** Never listen behind the user's back. */
    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) voice.stopListening()
    }
}
