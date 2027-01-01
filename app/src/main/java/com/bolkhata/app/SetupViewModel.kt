package com.bolkhata.app

import android.app.Application
import android.net.Uri
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.bolkhata.core.models.ModelSpec
import com.bolkhata.core.models.ModelState
import com.bolkhata.core.models.deviceRamGB
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private val Application.settings by preferencesDataStore("settings")
private val setupDone = booleanPreferencesKey("setup_done")

/** One row of the screen. Voice input is two files that are useless apart. */
class ModelItem(val title: String?, val specs: List<ModelSpec>) {
    val key = specs.first().id
    val sizeBytes = specs.sumOf { it.sizeBytes }
    val minRamGB = specs.maxOf { it.minRamGB }
    val license = specs.map { it.license }.distinct().joinToString()
}

class SetupViewModel(private val app: Application) : AndroidViewModel(app) {
    private val models = (app as BolKhataApp).models

    val ramGB = deviceRamGB(app)
    val freeBytes get() = app.filesDir.usableSpace

    private val voice = ModelItem(null, models.catalog.filter { it.type != "llm" })
    private val llms = models.catalog.filter { it.type == "llm" }.map { ModelItem(it.title, listOf(it)) }
    private val best = models.recommend()?.id

    val recommended = listOf(voice) + llms.filter { it.key == best }
    val others = llms.filter { it.key != best }

    /** Null until it has been read. */
    val needsSetup = app.settings.data.map { it[setupDone] != true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    fun finishSetup() {
        viewModelScope.launch { app.settings.edit { it[setupDone] = true } }
    }

    fun state(item: ModelItem): Flow<ModelState> =
        combine(item.specs.map { models.state(it.id) }) { merge(item, it.toList()) }

    fun download(item: ModelItem, wifiOnly: Boolean) = forEach(item) { models.download(it, wifiOnly) }
    fun cancel(item: ModelItem) = forEach(item) { models.cancel(it) }
    fun delete(item: ModelItem) = forEach(item) { models.delete(it) }
    fun import(item: ModelItem, uri: Uri) = forEach(item) { models.importFromFile(it, uri) }

    private fun forEach(item: ModelItem, action: suspend (String) -> Unit) {
        viewModelScope.launch { item.specs.forEach { action(it.id) } }
    }
}

/** The state of several files as one. */
internal fun merge(item: ModelItem, states: List<ModelState>): ModelState {
    states.singleOrNull()?.let { return it }
    val busy = states.filter { it is ModelState.Downloading || it is ModelState.Verifying }
    return when {
        busy.isNotEmpty() -> ModelState.Downloading(
            bytes = states.zip(item.specs).sumOf { (state, spec) ->
                when (state) {
                    is ModelState.Downloading -> state.bytes
                    is ModelState.Installed, ModelState.Verifying -> spec.sizeBytes
                    else -> 0
                }
            },
            total = item.sizeBytes,
            waiting = busy.all { it is ModelState.Downloading && it.waiting },
        )
        else -> states.firstOrNull { it is ModelState.Failed }
            ?: states.firstOrNull { it is ModelState.NotInstalled }
            ?: states.first()
    }
}
