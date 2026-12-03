package com.abyss.manager.upload

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.abyss.manager.data.AbyssRepository
import com.abyss.manager.data.local.UploadItem
import com.abyss.manager.data.local.UploadState
import com.abyss.manager.data.local.UploadStore
import com.abyss.manager.data.network.ApiException
import java.util.UUID

data class EnqueueResult(
    val added: Int,
    val duplicates: List<String>,
    val rejected: List<String>,
    val error: ApiException? = null,
)

class UploadManager(
    private val context: Context,
    private val repository: AbyssRepository,
    private val store: UploadStore,
) {
    private val work get() = WorkManager.getInstance(context)

    private fun query(uri: Uri): Pair<String, Long> {
        var name: String? = null
        var size = -1L
        try {
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni)
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
        } catch (e: Exception) {
            // fall through to defaults
        }
        return (name ?: uri.lastPathSegment ?: "video") to size
    }

    /**
     * Validates against maxUploadSize + remaining daily quota (real /v1/about data),
     * skips duplicates, then hands each accepted file to WorkManager.
     */
    suspend fun enqueue(uris: List<Uri>): EnqueueResult {
        val about = try {
            repository.about(forceRefresh = true)
        } catch (e: Exception) {
            return EnqueueResult(0, emptyList(), emptyList(), ApiException.from(e))
        }
        var remaining = about.dailyRemaining
        val duplicates = mutableListOf<String>()
        val rejected = mutableListOf<String>()
        var added = 0

        for (uri in uris) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e: Exception) {
                // Not persistable (e.g. shared from another app): transient grant is still usable now.
            }
            val (name, size) = query(uri)
            val dup = store.items.value.any {
                it.name == name && it.size == size &&
                    (it.state == UploadState.QUEUED || it.state == UploadState.UPLOADING || it.state == UploadState.DONE)
            }
            if (dup) {
                duplicates.add(name)
                continue
            }
            val max = about.maxUploadSize
            if (max != null && max > 0 && size > max) {
                rejected.add("$name: larger than your maximum upload size")
                continue
            }
            if (remaining != null && size > remaining) {
                rejected.add("$name: exceeds your remaining daily upload quota")
                continue
            }
            if (remaining != null && size > 0) remaining -= size

            val item = UploadItem(
                id = UUID.randomUUID().toString(),
                uri = uri.toString(),
                name = name,
                size = size,
                state = UploadState.QUEUED,
            )
            store.add(item)
            schedule(item.id)
            added++
        }
        return EnqueueResult(added, duplicates, rejected)
    }

    private fun schedule(id: String) {
        val request = OneTimeWorkRequestBuilder<UploadWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInputData(workDataOf(UploadWorker.KEY_ID to id))
            .build()
        work.enqueueUniqueWork("upload_$id", ExistingWorkPolicy.REPLACE, request)
    }

    fun retry(id: String) {
        store.update(id) {
            it.copy(state = UploadState.QUEUED, uploaded = 0, speedBps = 0, etaSec = -1, error = null)
        }
        schedule(id)
    }

    fun cancel(id: String) {
        store.update(id) { it.copy(state = UploadState.CANCELED, speedBps = 0, etaSec = -1) }
        work.cancelUniqueWork("upload_$id")
    }

    fun remove(id: String) {
        work.cancelUniqueWork("upload_$id")
        store.remove(id)
    }

    fun clearFinished() = store.clearFinished()
}
