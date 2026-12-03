package com.abyss.manager.upload

import android.content.ContentResolver
import android.net.Uri
import java.io.IOException
import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.Buffer
import okio.source

/**
 * Streams a content:// Uri to the socket in 8 KB chunks. The file is never held in memory,
 * and the stream is re-opened on every writeTo so OkHttp may safely replay it.
 */
class StreamRequestBody(
    private val resolver: ContentResolver,
    private val uri: Uri,
    private val length: Long,
    private val type: MediaType?,
    private val onBytes: ((Long) -> Unit)? = null,
) : RequestBody() {

    override fun contentType(): MediaType? = type

    override fun contentLength(): Long = length

    override fun writeTo(sink: BufferedSink) {
        val input = resolver.openInputStream(uri) ?: throw IOException("Cannot open the selected file")
        input.use { stream ->
            val source = stream.source()
            val buffer = Buffer()
            var total = 0L
            while (true) {
                val read = source.read(buffer, 8192L)
                if (read == -1L) break
                sink.write(buffer, read)
                total += read
                onBytes?.invoke(total)
            }
        }
    }
}
