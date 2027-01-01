package com.bolkhata.core.models

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class ModelSpec(
    val id: String,
    /** asr, vad or llm. */
    val type: String,
    val title: String,
    val url: String,
    val mirrorUrl: String? = null,
    /** "gzip" or null. [sizeBytes] and [sha256] are of the file as downloaded. */
    val compressed: String? = null,
    val sizeBytes: Long,
    val unpackedBytes: Long,
    val sha256: String,
    val minRamGB: Int,
    val license: String,
) {
    internal val gzip get() = compressed == "gzip"
}

@Serializable
internal class Manifest(val schema: Int, val models: List<ModelSpec>)

private val json = Json { ignoreUnknownKeys = true }

/** Reads assets/models.json, which the app provides. */
internal fun loadCatalog(context: Context): List<ModelSpec> {
    val text = context.assets.open("models.json").bufferedReader().use { it.readText() }
    val manifest = json.decodeFromString<Manifest>(text)
    check(manifest.schema == 1) { "unknown manifest schema ${manifest.schema}" }
    return manifest.models
}

/** Why a download or an import failed; the name is [ModelState.Failed.reason]. */
enum class ModelError { NETWORK, SERVER, STORAGE, CORRUPT }

sealed interface ModelState {
    data object NotInstalled : ModelState

    /** [waiting]: queued until there is a suitable network, or until the next try. */
    data class Downloading(val bytes: Long, val total: Long, val waiting: Boolean = false) : ModelState
    data object Verifying : ModelState
    data class Installed(val path: String) : ModelState
    data class Failed(val reason: String) : ModelState
}

interface ModelManager {
    val catalog: List<ModelSpec>

    fun state(id: String): Flow<ModelState>

    /** The largest language model that this phone's memory allows. */
    fun recommend(): ModelSpec?

    /** Starts or resumes. Calling again with another [wifiOnly] replaces the running download. */
    suspend fun download(id: String, wifiOnly: Boolean)

    /** Stops, but keeps what was downloaded so that [download] can resume. */
    suspend fun cancel(id: String)

    /** Removes the model and any partial download. */
    suspend fun delete(id: String)

    /** Installs a file the user already has. It must be the exact file in the manifest. */
    suspend fun importFromFile(id: String, uri: Uri)
}
