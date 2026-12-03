package com.abyss.manager.data.local

import android.content.Context
import com.google.gson.Gson
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

enum class UploadState { QUEUED, UPLOADING, DONE, FAILED, CANCELED }

data class UploadItem(
    val id: String,
    val uri: String,
    val name: String,
    val size: Long,
    val state: UploadState,
    val uploaded: Long = 0L,
    val speedBps: Long = 0L,
    val etaSec: Long = -1L,
    val slug: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

/** Upload queue + history, persisted as JSON in app-private storage. */
class UploadStore(context: Context) {
    private val file = File(context.filesDir, "uploads.json")
    private val gson = Gson()
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<UploadItem>> = _items

    private fun load(): List<UploadItem> = try {
        if (file.exists()) {
            val arr = gson.fromJson(file.readText(), Array<UploadItem>::class.java)
            (arr?.toList() ?: emptyList()).map {
                if (it.state == UploadState.UPLOADING) it.copy(state = UploadState.QUEUED, speedBps = 0, etaSec = -1) else it
            }
        } else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun persist() {
        synchronized(this) {
            try {
                file.writeText(gson.toJson(_items.value))
            } catch (e: Exception) {
            }
        }
    }

    fun get(id: String): UploadItem? = _items.value.firstOrNull { it.id == id }

    fun add(item: UploadItem) {
        _items.update { listOf(item) + it }
        persist()
    }

    /** Progress ticks pass persist=false so we don't rewrite the file hundreds of times. */
    fun update(id: String, persist: Boolean = true, transform: (UploadItem) -> UploadItem) {
        _items.update { list -> list.map { if (it.id == id) transform(it) else it } }
        if (persist) persist()
    }

    fun remove(id: String) {
        _items.update { list -> list.filterNot { it.id == id } }
        persist()
    }

    fun clearFinished() {
        _items.update { list ->
            list.filter { it.state == UploadState.QUEUED || it.state == UploadState.UPLOADING }
        }
        persist()
    }
}
