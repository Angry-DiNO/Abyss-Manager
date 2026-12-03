package com.abyss.manager.data

import android.content.Context
import android.net.Uri
import com.abyss.manager.data.local.AuthMode
import com.abyss.manager.data.local.SecureStore
import com.abyss.manager.data.local.SettingsStore
import com.abyss.manager.data.model.AboutInfo
import com.abyss.manager.data.model.FolderItem
import com.abyss.manager.data.model.RemoteImportInfo
import com.abyss.manager.data.model.ResourcePage
import com.abyss.manager.data.model.SubtitleItem
import com.abyss.manager.data.model.toAbout
import com.abyss.manager.data.model.toFolder
import com.abyss.manager.data.model.toFolders
import com.abyss.manager.data.model.toRemoteImport
import com.abyss.manager.data.model.toResourcePage
import com.abyss.manager.data.model.toSubtitles
import com.abyss.manager.data.network.AbyssApi
import com.abyss.manager.data.network.ApiClient
import com.abyss.manager.data.network.ApiException
import com.abyss.manager.data.network.ErrorKind
import com.abyss.manager.upload.StreamRequestBody
import com.abyss.manager.util.long
import com.abyss.manager.util.obj
import com.abyss.manager.util.str
import com.google.gson.JsonElement
import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.IOException

class AbyssRepository(
    private val context: Context,
    private val client: ApiClient,
    private val settings: SettingsStore,
    private val secure: SecureStore,
) {
    private var aboutCache: AboutInfo? = null
    private var aboutAt = 0L

    private fun api(): AbyssApi = client.api()

    fun isAuthenticated(): Boolean = when (settings.current.authMode) {
        AuthMode.API_KEY -> !secure.apiKey.isNullOrBlank()
        AuthMode.PROXY_JWT -> !secure.jwt.isNullOrBlank()
    }

    private fun requireAuth() {
        if (!isAuthenticated()) {
            throw ApiException(
                ErrorKind.NOT_CONFIGURED,
                "You are not connected yet. Add your API key or sign in under Settings."
            )
        }
    }

    /** Single choke point: executes a Retrofit call, maps HTTP + IO errors to [ApiException]. */
    private suspend fun call(
        auth: Boolean = true,
        block: suspend () -> Response<ResponseBody>,
    ): JsonElement? = withContext(Dispatchers.IO) {
        try {
            if (auth) requireAuth()
            val r = block()
            val text = if (r.isSuccessful) r.body()?.string() else r.errorBody()?.string()
            if (!r.isSuccessful) throw ApiException.fromHttp(r.code(), text)
            if (text.isNullOrBlank()) null
            else try {
                JsonParser.parseString(text)
            } catch (e: Exception) {
                null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw ApiException.from(e)
        }
    }

    // ---------------------------------------------------------------- auth

    suspend fun login(email: String, password: String) {
        val body = JsonObject().apply {
            addProperty("email", email)
            addProperty("password", password)
        }
        val json = call(auth = false) { api().login(body) }.obj()
            ?: throw ApiException(ErrorKind.UNKNOWN, "The server did not return a token.")
        val token = json.str("token")
            ?: throw ApiException(ErrorKind.UNKNOWN, "The server did not return a token.")
        val expires = json.long("expiresIn") ?: 3600L
        secure.setJwt(token, expires, email)
    }

    fun saveApiKey(key: String) = secure.setApiKey(key)

    fun logout() {
        secure.clearAll()
        aboutCache = null
    }

    val accountEmail: String? get() = secure.email

    // ---------------------------------------------------------------- about

    suspend fun about(forceRefresh: Boolean = false): AboutInfo {
        val cached = aboutCache
        if (!forceRefresh && cached != null && System.currentTimeMillis() - aboutAt < 30_000) return cached
        val info = call { api().about() }.toAbout()
        aboutCache = info
        aboutAt = System.currentTimeMillis()
        return info
    }

    fun invalidateAbout() {
        aboutCache = null
    }

    // ---------------------------------------------------------------- files

    suspend fun resources(
        folderId: String? = null,
        query: String? = null,
        pageToken: String? = null,
        maxResults: Int = 100,
    ): ResourcePage {
        val q = linkedMapOf<String, String>()
        q["maxResults"] = maxResults.coerceIn(1, 100).toString()
        if (!folderId.isNullOrBlank()) q["folderId"] = folderId
        if (!query.isNullOrBlank()) q["q"] = query
        if (!pageToken.isNullOrBlank()) q["pageToken"] = pageToken
        return call { api().resources(q) }.toResourcePage()
    }

    suspend fun fileInfo(id: String): JsonObject =
        call { api().file(id) }.obj() ?: throw ApiException(ErrorKind.NOT_FOUND, "File details unavailable.")

    suspend fun renameFile(id: String, name: String) {
        call { api().renameFile(id, JsonObject().apply { addProperty("name", name) }) }
    }

    suspend fun moveFile(id: String, folderId: String?) {
        call { api().moveFile(id, parentBody(folderId)) }
    }

    suspend fun deleteFile(id: String) {
        call { api().deleteFile(id) }
    }

    private fun parentBody(folderId: String?) = JsonObject().apply {
        if (folderId == null) add("parentId", JsonNull.INSTANCE) else addProperty("parentId", folderId)
    }

    // ---------------------------------------------------------------- folders

    suspend fun folders(parentId: String? = null): List<FolderItem> {
        val q = linkedMapOf<String, String>()
        if (!parentId.isNullOrBlank()) q["parentId"] = parentId
        return call { api().listFolders(q) }.toFolders()
    }

    suspend fun folderInfo(id: String): FolderItem? = call { api().folder(id) }.obj()?.toFolder()

    suspend fun createFolder(name: String, parentId: String?): FolderItem? {
        val body = JsonObject().apply {
            addProperty("name", name)
            if (!parentId.isNullOrBlank()) addProperty("parentId", parentId)
        }
        return call { api().createFolder(body) }.obj()?.toFolder()
    }

    suspend fun renameFolder(id: String, name: String) {
        call { api().renameFolder(id, JsonObject().apply { addProperty("name", name) }) }
    }

    suspend fun moveFolder(id: String, parentId: String?) {
        call { api().moveFolder(id, parentBody(parentId)) }
    }

    suspend fun deleteFolder(id: String) {
        call { api().deleteFolder(id) }
    }

    // ---------------------------------------------------------------- remote import

    suspend fun importFromDrive(rawInput: String, folderId: String?): RemoteImportInfo {
        val id = extractDriveId(rawInput)
            ?: throw ApiException(
                ErrorKind.REMOTE_IMPORT,
                "That is not a valid Google Drive file ID or file URL."
            )
        val json = call {
            if (folderId.isNullOrBlank()) api().remoteImport(id)
            else api().remoteImportToFolder(id, JsonObject().apply { addProperty("folderId", folderId) })
        }.obj() ?: throw ApiException(ErrorKind.REMOTE_IMPORT, "Import started but the server returned no details.")
        return json.toRemoteImport() ?: RemoteImportInfo(id, null, null, json.str("status"), null)
    }

    /** Status of an imported file via the documented GET /v1/files/{id}. */
    suspend fun importStatus(fileId: String): RemoteImportInfo {
        val o = fileInfo(fileId)
        return o.toRemoteImport() ?: RemoteImportInfo(fileId, null, null, o.str("status", "state"), null)
    }

    // ---------------------------------------------------------------- subtitles

    suspend fun subtitles(fileId: String): List<SubtitleItem> = call { api().subtitles(fileId) }.toSubtitles()

    suspend fun uploadSubtitle(fileId: String, uri: Uri, language: String, filename: String) {
        val resolver = context.contentResolver
        var length = -1L
        try {
            resolver.openAssetFileDescriptor(uri, "r")?.use { length = it.length }
        } catch (e: Exception) {
            // unknown length -> chunked
        }
        val body = StreamRequestBody(resolver, uri, length, "application/octet-stream".toMediaType())
        call { api().uploadSubtitle(fileId, language, filename, body) }
    }

    suspend fun deleteSubtitle(subtitleId: String) {
        call { api().deleteSubtitle(subtitleId) }
    }

    // ---------------------------------------------------------------- playback

    /**
     * Abyss.to playback URLs are not covered by the documentation supplied with the brief, so we
     * never invent one. We use a URL returned by GET /v1/files/{id} if present, otherwise the
     * user-configured template (Settings > Playback URL template, with an {id} placeholder).
     */
    fun resolvePlaybackUrl(file: JsonObject?, id: String): String? {
        val fromApi = file?.str(
            "hls", "m3u8", "playbackUrl", "playback_url", "streamUrl", "stream_url", "videoUrl", "video_url"
        )
        if (fromApi != null && fromApi.toHttpUrlOrNull() != null) return fromApi
        val tpl = settings.current.playbackTemplate
        if (tpl.contains("{id}")) {
            val url = tpl.replace("{id}", id)
            if (url.toHttpUrlOrNull() != null) return url
        }
        return null
    }

    // ---------------------------------------------------------------- upload

    private fun uploadUrl() = run {
        val s = settings.current
        val base = s.uploadBase.trim().trimEnd('/').let {
            if (it.startsWith("http")) it else "https://$it"
        }
        val url = base.toHttpUrlOrNull()
            ?: throw ApiException(ErrorKind.UNKNOWN, "The upload URL in Settings is not valid.")
        if (s.authMode == AuthMode.API_KEY) {
            val key = secure.apiKey
            if (key.isNullOrBlank()) throw ApiException(ErrorKind.NOT_CONFIGURED, "Add your API key first.")
            url.newBuilder().addPathSegment(key).build()
        } else url
    }

    /**
     * Streaming multipart upload (field name "file"). OkHttp generates the boundary and sets the
     * multipart Content-Type itself; the file is streamed from the Uri and never buffered in RAM.
     * [onProgress] receives (bytesSent, bytesPerSecond, etaSeconds or -1).
     */
    suspend fun uploadVideo(
        uri: Uri,
        name: String,
        size: Long,
        onProgress: (Long, Long, Long) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        requireAuth()
        val mime = (context.contentResolver.getType(uri) ?: "application/octet-stream").toMediaType()
        val startNs = System.nanoTime()
        var lastNs = startNs
        var lastBytes = 0L
        var speed = 0.0

        val fileBody = StreamRequestBody(context.contentResolver, uri, size, mime) { total ->
            val now = System.nanoTime()
            if (now - lastNs >= 500_000_000L) {
                val inst = (total - lastBytes) / ((now - lastNs) / 1e9)
                speed = if (speed == 0.0) inst else speed * 0.7 + inst * 0.3
                lastNs = now
                lastBytes = total
                val eta = if (size > 0 && speed > 1) ((size - total) / speed).toLong() else -1L
                onProgress(total, speed.toLong(), eta)
            }
        }
        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", name, fileBody)
            .build()
        val builder = Request.Builder().url(uploadUrl()).post(multipart)
        if (settings.current.authMode == AuthMode.PROXY_JWT) {
            val token = secure.jwt
            if (secure.jwtExpired()) throw ApiException(ErrorKind.SESSION_EXPIRED, "Your session expired. Please sign in again.")
            if (!token.isNullOrBlank()) builder.header("Authorization", "Bearer $token")
        }
        val okCall = client.uploadClient.newCall(builder.build())
        val response = try {
            okCall.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw ApiException.from(e)
        }
        response.use { r ->
            val text = r.body?.string()
            if (!r.isSuccessful) throw ApiException.fromHttp(r.code, text)
            val slug = try {
                JsonParser.parseString(text ?: "").obj()?.str("slug")
            } catch (e: Exception) {
                null
            }
            slug ?: throw ApiException(
                ErrorKind.UNKNOWN,
                "Upload finished but the server did not return a file ID (slug)."
            )
        }
    }

    private suspend fun Call.await(): okhttp3.Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (cont.isActive) cont.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: okhttp3.Response) {
                cont.resume(response)
            }
        })
    }

    companion object {
        private val ID_PATH = Regex("/d/([A-Za-z0-9_-]{10,})")
        private val ID_QUERY = Regex("[?&]id=([A-Za-z0-9_-]{10,})")
        private val ID_RAW = Regex("^[A-Za-z0-9_-]{10,}$")

        /** Accepts a bare Drive file ID or a /file/d/<id>/... or ?id=<id> URL. Folder URLs are rejected. */
        fun extractDriveId(input: String): String? {
            val s = input.trim()
            if (s.isEmpty() || s.contains("/folders/")) return null
            ID_PATH.find(s)?.let { return it.groupValues[1] }
            ID_QUERY.find(s)?.let { return it.groupValues[1] }
            return if (ID_RAW.matches(s)) s else null
        }
    }
}
