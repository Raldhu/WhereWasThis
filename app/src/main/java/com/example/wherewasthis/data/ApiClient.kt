package com.example.wherewasthis.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class ApiException(message: String) : IOException(message)

class ApiClient(private val prefs: ServerPrefs, private val resolver: ContentResolver) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.MINUTES) // LLM on CPU can pause between tokens
        .writeTimeout(5, TimeUnit.MINUTES) // big uploads
        .build()

    private val base get() = prefs.baseUrl.value

    fun mediaFileUrl(id: Long) = "$base/media/$id/file"

    suspend fun listMedia(): List<Media> = get("/media") { JSONArray(it).mapObjects { o -> o.toMedia() } }

    suspend fun getMedia(id: Long): Media = get("/media/$id") { JSONObject(it).toMedia() }

    suspend fun transcript(id: Long): List<Segment> =
        get("/media/$id/transcript") { JSONArray(it).mapObjects { o -> o.toSegment() } }

    suspend fun search(q: String, mediaId: Long?, k: Int = 8): List<Hit> {
        val url = "$base/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("k", k.toString())
            .apply { mediaId?.let { addQueryParameter("media_id", it.toString()) } }
            .build()
        return call(Request.Builder().url(url).build()) { JSONArray(it).mapObjects { o -> o.toHit() } }
    }

    suspend fun delete(id: Long) {
        call(Request.Builder().url("$base/media/$id").delete().build()) { }
    }

    /** Streams the picked file straight from the ContentResolver (never loads it all into memory). */
    suspend fun upload(uri: Uri, onProgress: (Float) -> Unit): Long = withContext(Dispatchers.IO) {
        val (name, size) = queryNameAndSize(uri)
        val mime = resolver.getType(uri)
        val fileName = ensureExtension(name, mime)
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("title", fileName.substringBeforeLast('.'))
            .addFormDataPart("file", fileName, ProgressBody(uri, mime?.toMediaTypeOrNull(), size, onProgress))
            .build()
        call(Request.Builder().url("$base/media").post(body).build()) { JSONObject(it).getLong("id") }
    }

    /** POST /ask as a cold Flow of SSE events; cancelling the collector cancels the HTTP call. */
    fun ask(question: String, mediaId: Long?): Flow<AskEvent> = flow {
        val json = JSONObject().put("question", question).apply { mediaId?.let { put("media_id", it) } }
        val req = Request.Builder().url("$base/ask")
            .header("Accept", "text/event-stream")
            .post(json.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val call = http.newCall(req)
        try {
            call.execute().use { resp ->
                resp.ensureOk()
                val source = resp.body.source()
                val parser = SseParser()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = source.readUtf8Line() ?: break
                    parser.feed(line)?.let { emit(it) }
                }
            }
        } finally {
            call.cancel()
        }
    }.flowOn(Dispatchers.IO)

    // ---- helpers ----

    private suspend fun <T> get(path: String, parse: (String) -> T): T =
        call(Request.Builder().url(base + path).build(), parse)

    private suspend fun <T> call(req: Request, parse: (String) -> T): T = withContext(Dispatchers.IO) {
        http.newCall(req).execute().use { resp ->
            resp.ensureOk()
            parse(resp.body.string())
        }
    }

    private fun Response.ensureOk() {
        if (!isSuccessful) {
            val detail = runCatching { JSONObject(body.string()).optString("detail") }.getOrNull()
            throw ApiException("HTTP $code${if (!detail.isNullOrBlank()) ": $detail" else ""}")
        }
    }

    private fun queryNameAndSize(uri: Uri): Pair<String, Long> {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
            ?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0) ?: "upload"
                    val size = if (c.isNull(1)) -1L else c.getLong(1)
                    return name to size
                }
            }
        return "upload" to -1L
    }

    /** The backend validates by extension, and some providers give names without one. */
    private fun ensureExtension(name: String, mime: String?): String {
        if (name.contains('.')) return name
        val ext = mime?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) } ?: return name
        return "$name.$ext"
    }

    private inner class ProgressBody(
        private val uri: Uri,
        private val type: MediaType?,
        private val size: Long,
        private val onProgress: (Float) -> Unit,
    ) : RequestBody() {
        override fun contentType() = type
        override fun contentLength() = size

        override fun writeTo(sink: BufferedSink) {
            val input = resolver.openInputStream(uri) ?: throw ApiException("Cannot open file")
            input.source().use { src ->
                var sent = 0L
                while (true) {
                    val read = src.read(sink.buffer, 64 * 1024)
                    if (read == -1L) break
                    sink.emitCompleteSegments()
                    sent += read
                    if (size > 0) onProgress((sent.toFloat() / size).coerceAtMost(1f))
                }
            }
        }
    }
}
