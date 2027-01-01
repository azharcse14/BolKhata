package com.bolkhata.core.models

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.SystemClock
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.io.IOException
import kotlinx.coroutines.flow.first

internal class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val spec = loadCatalog(context).find { it.id == inputData.getString(KEY_ID) }

    override suspend fun doWork(): Result {
        val spec = spec ?: return Result.failure() // dropped from the manifest by an app update
        showProgress(0)
        // The voice files are small and useful at once, so a language model lets them finish first.
        if (spec.type == "llm") {
            WorkManager.getInstance(applicationContext).getWorkInfosByTagFlow(TAG_VOICE)
                .first { infos -> infos.none { it.state == WorkInfo.State.RUNNING } }
        }
        var last = 0L
        return try {
            modelStore(applicationContext).download(
                spec,
                onProgress = { bytes ->
                    val now = SystemClock.elapsedRealtime()
                    if (now - last >= 500) {
                        last = now
                        setProgress(workDataOf(KEY_BYTES to bytes))
                        showProgress(bytes)
                    }
                },
                onVerify = { setProgress(workDataOf(KEY_VERIFYING to true)) },
            )
            Result.success()
        } catch (e: ModelException) {
            if (e.error == ModelError.NETWORK && runAttemptCount < MAX_RETRIES) Result.retry()
            else Result.failure(workDataOf(KEY_ERROR to e.error.name))
        } catch (_: IOException) {
            Result.failure(workDataOf(KEY_ERROR to ModelError.STORAGE.name)) // could not unpack or save
        }
    }

    private suspend fun showProgress(bytes: Long) {
        try {
            setForeground(foregroundInfo(bytes))
        } catch (_: IllegalStateException) {
            // Restarted in the background, where Android forbids it. The work goes on, and resumes if it is stopped.
        }
    }

    override suspend fun getForegroundInfo() = foregroundInfo(0)

    private fun foregroundInfo(bytes: Long): ForegroundInfo {
        val context = applicationContext
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.models_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val percent = spec?.let { (bytes * 100 / it.sizeBytes).toInt() } ?: 0
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(context.getString(R.string.models_downloading, spec?.title.orEmpty()))
            .setProgress(100, percent, bytes == 0L)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(
                context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
                    PendingIntent.getActivity(context, 0, it, PendingIntent.FLAG_IMMUTABLE)
                },
            )
            .build()
        return ForegroundInfo(id.hashCode(), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    companion object {
        const val KEY_ID = "id"
        const val KEY_BYTES = "bytes"
        const val KEY_VERIFYING = "verifying"
        const val KEY_ERROR = "error"
        const val TAG_VOICE = "models-voice"
        private const val CHANNEL = "models"
        private const val MAX_RETRIES = 5
    }
}
