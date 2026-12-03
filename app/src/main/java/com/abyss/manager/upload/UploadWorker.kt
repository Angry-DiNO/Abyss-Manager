package com.abyss.manager.upload

import android.content.Context
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.abyss.manager.AbyssApp
import com.abyss.manager.data.local.UploadState
import com.abyss.manager.data.network.ApiException
import kotlinx.coroutines.CancellationException

class UploadWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    private fun foreground(id: String, name: String, percent: Int): ForegroundInfo {
        val notifId = id.hashCode()
        val n = Notifier.progress(applicationContext, name, percent)
        return if (Build.VERSION.SDK_INT >= 29) {
            ForegroundInfo(notifId, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notifId, n)
        }
    }

    override suspend fun doWork(): Result {
        val graph = (applicationContext as AbyssApp).graph
        val store = graph.uploadStore
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        val item = store.get(id) ?: return Result.failure()
        val notifId = id.hashCode()

        try {
            setForeground(foreground(id, item.name, 0))
        } catch (e: Exception) {
            // Foreground start can be refused in rare background states; upload continues regardless.
        }

        store.update(id) {
            it.copy(state = UploadState.UPLOADING, uploaded = 0, speedBps = 0, etaSec = -1, error = null)
        }

        var lastNotifPercent = -1
        return try {
            val slug = graph.repository.uploadVideo(Uri.parse(item.uri), item.name, item.size) { sent, speed, eta ->
                store.update(id, persist = false) {
                    it.copy(uploaded = sent, speedBps = speed, etaSec = eta)
                }
                val pct = if (item.size > 0) ((sent * 100) / item.size).toInt() else 0
                if (pct != lastNotifPercent) {
                    lastNotifPercent = pct
                    Notifier.notifyProgress(applicationContext, notifId, item.name, pct)
                }
            }
            // Default upload destination: the upload endpoint has no folder parameter, so we move the
            // new file with the documented PATCH /v1/files/{id} once it exists.
            val folderId = graph.settings.current.defaultFolderId
            var note: String? = null
            if (!folderId.isNullOrBlank()) {
                try {
                    graph.repository.moveFile(slug, folderId)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    note = "Uploaded, but could not move to the default folder: ${ApiException.from(e).userMessage}"
                }
            }
            store.update(id) {
                it.copy(state = UploadState.DONE, slug = slug, uploaded = it.size, speedBps = 0, etaSec = 0, error = note)
            }
            Notifier.result(applicationContext, notifId, item.name, true, null)
            graph.repository.invalidateAbout()
            graph.filesChanged.tryEmit(Unit)
            Result.success()
        } catch (e: CancellationException) {
            // User cancel marks the item CANCELED before stopping us; a system stop should resume later.
            val current = store.get(id)?.state
            if (current != UploadState.CANCELED) {
                store.update(id) { it.copy(state = UploadState.QUEUED, speedBps = 0, etaSec = -1) }
            }
            throw e
        } catch (e: Throwable) {
            val api = ApiException.from(e)
            store.update(id) {
                it.copy(state = UploadState.FAILED, error = api.userMessage, speedBps = 0, etaSec = -1)
            }
            Notifier.result(applicationContext, notifId, item.name, false, api.userMessage)
            Result.failure()
        }
    }

    companion object {
        const val KEY_ID = "upload_id"
    }
}
