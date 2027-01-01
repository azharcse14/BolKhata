package com.bolkhata.core.models

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.await
import androidx.work.workDataOf
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update

internal fun modelStore(context: Context) = ModelStore(File(context.filesDir, "models"))

/** Phone memory in GB as sold: the system reports a little less than the real amount. */
fun deviceRamGB(context: Context): Int {
    val info = ActivityManager.MemoryInfo()
    context.getSystemService(ActivityManager::class.java).getMemoryInfo(info)
    return ceil(info.totalMem / (1L shl 30).toDouble()).toInt()
}

/** Downloads with WorkManager, so they survive the app being killed. */
class WorkModelManager(private val context: Context) : ModelManager {
    private val work = WorkManager.getInstance(context)
    private val store = modelStore(context)

    /** What WorkManager cannot know: an import's state, or null to look at the files again after a change. */
    private val local = MutableStateFlow<Map<String, Pair<Int, ModelState?>>>(emptyMap())

    override val catalog = loadCatalog(context)

    private fun spec(id: String) = catalog.first { it.id == id }

    private fun setLocal(id: String, state: ModelState?) =
        local.update { it + (id to ((it[id]?.first ?: 0) + 1 to state)) }

    override fun state(id: String): Flow<ModelState> {
        val spec = spec(id)
        return combine(work.getWorkInfosForUniqueWorkFlow(id), local) { infos, local ->
            local[id]?.second ?: state(spec, infos.lastOrNull())
        }.distinctUntilChanged().flowOn(Dispatchers.IO)
    }

    private fun state(spec: ModelSpec, info: WorkInfo?): ModelState {
        val file = store.file(spec)
        if (file.exists()) return ModelState.Installed(file.path)
        val saved = store.part(spec).length()
        return when (info?.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED ->
                ModelState.Downloading(saved, spec.sizeBytes, waiting = true)
            WorkInfo.State.RUNNING ->
                if (info.progress.getBoolean(DownloadWorker.KEY_VERIFYING, false)) ModelState.Verifying
                else ModelState.Downloading(maxOf(saved, info.progress.getLong(DownloadWorker.KEY_BYTES, 0)), spec.sizeBytes)
            WorkInfo.State.FAILED ->
                ModelState.Failed(info.outputData.getString(DownloadWorker.KEY_ERROR) ?: ModelError.SERVER.name)
            WorkInfo.State.SUCCEEDED, WorkInfo.State.CANCELLED, null -> ModelState.NotInstalled
        }
    }

    override fun recommend(): ModelSpec? {
        val ram = deviceRamGB(context)
        return catalog.filter { it.type == "llm" && it.minRamGB <= ram }.maxByOrNull { it.minRamGB }
    }

    override suspend fun download(id: String, wifiOnly: Boolean) {
        setLocal(id, null)
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setInputData(workDataOf(DownloadWorker.KEY_ID to id))
            .setConstraints(Constraints(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED))
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
        if (spec(id).type != "llm") request.addTag(DownloadWorker.TAG_VOICE)
        work.enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, request.build()).await()
    }

    override suspend fun cancel(id: String) {
        work.cancelUniqueWork(id).await()
    }

    override suspend fun delete(id: String) {
        work.cancelUniqueWork(id).await()
        store.delete(spec(id))
        setLocal(id, null)
    }

    override suspend fun importFromFile(id: String, uri: Uri) {
        cancel(id)
        setLocal(id, ModelState.Verifying)
        var result: ModelState? = null
        try {
            store.import(spec(id)) { context.contentResolver.openInputStream(uri) ?: throw IOException("no stream") }
        } catch (e: ModelException) {
            result = ModelState.Failed(e.error.name)
        } catch (_: IOException) {
            result = ModelState.Failed(ModelError.STORAGE.name)
        } finally {
            setLocal(id, result)
        }
    }
}
