package com.abyss.manager.data.model

import com.abyss.manager.util.arr
import com.abyss.manager.util.long
import com.abyss.manager.util.obj
import com.abyss.manager.util.str
import com.abyss.manager.util.sub
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import java.time.Instant

data class AboutInfo(
    val storageLimit: Long?,
    val storageActual: Long?,
    val storageUsage: Long?,
    val dailyQuota: Long?,
    val dailyUsed: Long?,
    val dailyRemaining: Long?,
    val maxUploadSize: Long?,
)

data class VideoFile(
    val id: String,
    val name: String,
    val size: Long?,
    val status: String?,
    val createdAt: String?,
    val thumbnail: String?,
    val resolutions: List<String>,
    val parentId: String?,
    val raw: JsonObject,
)

data class FolderItem(
    val id: String,
    val name: String,
    val parentId: String?,
    val createdAt: String?,
)

data class ResourcePage(
    val files: List<VideoFile>,
    val folders: List<FolderItem>,
    val nextPageToken: String?,
)

data class SubtitleItem(
    val id: String,
    val language: String?,
    val filename: String?,
    val url: String?,
)

data class RemoteImportInfo(
    val id: String,
    val name: String?,
    val size: Long?,
    val status: String?,
    val createdAt: String?,
)

enum class ImportPhase { WAITING, PROCESSING, SUCCESS, FAILED }

/** Heuristic mapping of the provider's free-form status string to a UI phase. */
fun phaseOf(status: String?): ImportPhase {
    val s = status?.lowercase().orEmpty()
    return when {
        s.isBlank() -> ImportPhase.WAITING
        s.contains("fail") || s.contains("error") || s.contains("cancel") || s.contains("reject") -> ImportPhase.FAILED
        s.contains("wait") || s.contains("queue") || s.contains("pend") -> ImportPhase.WAITING
        s.contains("process") || s.contains("transcod") || s.contains("download") ||
            s.contains("import") || s.contains("encod") || s.contains("upload") -> ImportPhase.PROCESSING
        else -> ImportPhase.SUCCESS
    }
}

fun JsonElement?.toAbout(): AboutInfo {
    val o = this.obj()
    val sq = o?.sub("storageQuota")
    val uq = o?.sub("uploadQuota")
    return AboutInfo(
        storageLimit = sq?.long("limit"),
        storageActual = sq?.long("actual"),
        storageUsage = sq?.long("usage"),
        dailyQuota = uq?.long("dailyUploadQuota"),
        dailyUsed = uq?.long("dailyUploadUsed"),
        dailyRemaining = uq?.long("dailyUploadRemaining"),
        maxUploadSize = o?.long("maxUploadSize"),
    )
}

private fun JsonObject.isFolderLike(): Boolean {
    val t = str("type", "kind", "resourceType")?.lowercase()
    if (t == "folder" || t == "directory") return true
    val f = get("isFolder")
    return f != null && f.isJsonPrimitive && f.asString.equals("true", ignoreCase = true)
}

fun JsonObject.toVideoFile(): VideoFile? {
    val id = str("id", "slug", "fileId", "_id") ?: return null
    val res = mutableListOf<String>()
    arr("resolutions", "qualities")?.forEach { e ->
        if (e.isJsonPrimitive) {
            res.add(e.asString)
        } else if (e.isJsonObject) {
            e.asJsonObject.str("label", "name", "resolution", "height")?.let { res.add(it) }
        }
    }
    return VideoFile(
        id = id,
        name = str("name", "title", "filename", "fileName") ?: id,
        size = long("size", "fileSize"),
        status = str("status", "state"),
        createdAt = str("createdAt", "created_at", "uploadedAt", "date"),
        thumbnail = str("thumbnail", "thumbnailUrl", "thumb", "poster", "cover"),
        resolutions = res,
        parentId = str("parentId", "folderId", "parent"),
        raw = this,
    )
}

fun JsonObject.toFolder(): FolderItem? {
    val id = str("id", "slug", "folderId", "_id") ?: return null
    return FolderItem(
        id = id,
        name = str("name", "title") ?: id,
        parentId = str("parentId", "parent"),
        createdAt = str("createdAt", "created_at"),
    )
}

private fun JsonElement?.listOrNull(vararg keys: String): JsonArray? {
    if (this == null || isJsonNull) return null
    if (isJsonArray) return asJsonArray
    if (isJsonObject) return asJsonObject.arr(*keys)
    return null
}

fun JsonElement?.toResourcePage(): ResourcePage {
    val files = mutableListOf<VideoFile>()
    val folders = mutableListOf<FolderItem>()
    var next: String? = null
    val o = this.obj()
    if (o != null) {
        next = o.str("nextPageToken", "next_page_token", "nextToken", "pageToken")
        o.arr("folders")?.forEach { e -> e.obj()?.toFolder()?.let { folders.add(it) } }
    }
    this.listOrNull("items", "resources", "files", "data", "results")?.forEach { e ->
        val item = e.obj() ?: return@forEach
        if (item.isFolderLike()) {
            item.toFolder()?.let { folders.add(it) }
        } else {
            item.toVideoFile()?.let { files.add(it) }
        }
    }
    return ResourcePage(files, folders, next)
}

fun JsonElement?.toFolders(): List<FolderItem> {
    val out = mutableListOf<FolderItem>()
    this.listOrNull("items", "folders", "data", "results")?.forEach { e ->
        e.obj()?.toFolder()?.let { out.add(it) }
    }
    return out
}

fun JsonElement?.toSubtitles(): List<SubtitleItem> {
    val out = mutableListOf<SubtitleItem>()
    this.listOrNull("items", "subtitles", "data", "results")?.forEach { e ->
        val o = e.obj() ?: return@forEach
        val id = o.str("id", "slug", "subtitleId", "_id") ?: return@forEach
        out.add(
            SubtitleItem(
                id = id,
                language = o.str("language", "lang", "name"),
                filename = o.str("filename", "fileName", "file_name"),
                url = o.str("url", "src", "link", "file"),
            )
        )
    }
    return out
}

fun JsonObject.toRemoteImport(): RemoteImportInfo? {
    val id = str("id", "slug", "fileId") ?: return null
    return RemoteImportInfo(
        id = id,
        name = str("name", "title", "filename"),
        size = long("size", "fileSize"),
        status = str("status", "state"),
        createdAt = str("createdAt", "created_at"),
    )
}

/** Sort key for a createdAt value: ISO-8601 instant or epoch (s/ms). */
fun sortKeyOf(createdAt: String?): Long {
    if (createdAt.isNullOrBlank()) return 0L
    createdAt.toLongOrNull()?.let { return if (it < 100_000_000_000L) it * 1000 else it }
    return try {
        Instant.parse(createdAt).toEpochMilli()
    } catch (e: Exception) {
        0L
    }
}
