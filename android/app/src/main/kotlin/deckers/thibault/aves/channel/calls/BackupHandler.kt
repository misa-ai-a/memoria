/*
 * Part of the Aves-based gallery fork.
 *
 * Cloud backup to a private Hugging Face dataset repo.
 *
 * The token never appears in a log line, an error message or a result payload:
 * every failure is reported as a request that failed, with the HTTP code and
 * the operation name only.
 *
 * Protocol per batch, from the Hub OpenAPI spec:
 *   1. POST /api/datasets/{repo}/preupload/main   -> per file: lfs or regular
 *   2. POST /datasets/{repo}.git/info/lfs/objects/batch -> per object: upload href
 *   3. PUT <href>                                  -> the bytes, streamed
 *   4. POST /api/datasets/{repo}/commit/main       -> one commit per batch
 *   5. POST /api/datasets/{repo}/paths-info/main   -> verify size and sha256
 */

package deckers.thibault.aves.channel.calls

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import deckers.thibault.aves.channel.calls.Coresult.Companion.safeSuspend
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

class BackupHandler(private val context: Context, messenger: BinaryMessenger) : MethodChannel.MethodCallHandler {
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        MethodChannel(messenger, CHANNEL).setMethodCallHandler(this)
    }

    override fun onMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "uploadBatch" -> ioScope.launch { safeSuspend(call, result, ::uploadBatch) }
            "whoami" -> ioScope.launch { safeSuspend(call, result, ::whoami) }
            "listMedia" -> ioScope.launch { safeSuspend(call, result, ::listMedia) }
            else -> result.notImplemented()
        }
    }

    /** Returns the account name the token belongs to, or an error with a stage only. */
    private suspend fun whoami(call: MethodCall, result: MethodChannel.Result) {
        val token = call.argument<String>("token")
        val base = call.argument<String>("baseUrl")?.trimEnd('/') ?: DEFAULT_BASE
        if (token.isNullOrBlank()) {
            result.error("backup-args", "missing token", null)
            return
        }
        try {
            val connection = URL("$base/api/whoami-v2").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "GET"
                connection.connectTimeout = 30000
                connection.readTimeout = 60000
                connection.setRequestProperty("Authorization", "Bearer $token")
                val code = connection.responseCode
                if (code !in 200..299) {
                    result.error("backup-failed", "http-$code", null)
                    return
                }
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                val name = JSONObject(text).optString("name")
                if (name.isBlank()) {
                    result.error("backup-failed", "no-account", null)
                } else {
                    result.success(name)
                }
            } finally {
                connection.disconnect()
            }
        } catch (e: Exception) {
            Log.w(LOG_TAG, "whoami failed")
            result.error("backup-failed", "request-failed", null)
        }
    }

    /** Every image and video MediaStore knows about, newest first. */
    private suspend fun listMedia(call: MethodCall, result: MethodChannel.Result) {
        val items = ArrayList<Map<String, Any?>>()
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DATA,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        try {
            for (collection in listOf(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            )) {
                context.contentResolver.query(collection, projection, null, null, "${MediaStore.MediaColumns.DATE_MODIFIED} DESC")?.use { cursor ->
                    val idColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val dataColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATA)
                    val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DISPLAY_NAME)
                    val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val takenColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_TAKEN)
                    val modifiedColumn = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.DATE_MODIFIED)
                    while (cursor.moveToNext()) {
                        val path = cursor.getString(dataColumn) ?: continue
                        val size = cursor.getLong(sizeColumn)
                        if (size <= 0) continue
                        val taken = cursor.getLong(takenColumn)
                        val modified = cursor.getLong(modifiedColumn) * 1000
                        val contentUri = android.content.ContentUris.withAppendedId(collection, cursor.getLong(idColumn))
                        items.add(
                            mapOf(
                                "contentUri" to contentUri.toString(),
                                "path" to path,
                                "name" to (cursor.getString(nameColumn) ?: File(path).name),
                                "size" to size,
                                "dateMs" to if (taken > 0) taken else modified,
                            )
                        )
                    }
                }
            }
            result.success(items)
        } catch (e: Exception) {
            Log.w(LOG_TAG, "listMedia failed")
            result.error("backup-list", "query-failed", null)
        }
    }

    private class RemoteFile(val remotePath: String, val uri: String, val size: Long, var oid: String? = null)

    private suspend fun uploadBatch(call: MethodCall, result: MethodChannel.Result) {
        val repo = call.argument<String>("repo")
        val token = call.argument<String>("token")
        val base = call.argument<String>("baseUrl")?.trimEnd('/') ?: DEFAULT_BASE
        val summary = call.argument<String>("summary") ?: "Backup"
        val rawFiles = call.argument<List<Map<String, Any?>>>("files")
        if (repo.isNullOrBlank() || token.isNullOrBlank() || rawFiles.isNullOrEmpty()) {
            result.error("backup-args", "missing repo, token or files", null)
            return
        }

        val files = rawFiles.mapNotNull { map ->
            val remote = map["path"] as? String
            val uri = map["contentUri"] as? String
            if (remote.isNullOrBlank() || uri.isNullOrBlank()) null
            else RemoteFile(remote, uri, (map["size"] as? Number)?.toLong() ?: -1L)
        }
        if (files.isEmpty()) {
            result.error("backup-args", "no readable files", null)
            return
        }

        try {
            // One unreadable file must not stop the pass: a photo moved to the
            // recycle bin can still be listed by MediaStore for a moment.
            val readable = ArrayList<RemoteFile>()
            val unreadable = ArrayList<String>()
            for (f in files) {
                try {
                    f.oid = sha256(f.uri)
                    readable.add(f)
                } catch (e: Exception) {
                    unreadable.add(f.remotePath)
                }
            }
            if (readable.isEmpty()) {
                result.success(
                    mapOf(
                        "uploaded" to emptyList<String>(),
                        "failed" to unreadable,
                        "bytes" to 0L,
                    )
                )
                return
            }
            val files = readable

            val preupload = JSONObject().apply {
                put("files", JSONArray().apply {
                    files.forEach { f ->
                        put(JSONObject().apply {
                            put("path", f.remotePath)
                            put("size", f.size)
                            put("sample", sample(f.uri))
                        })
                    }
                })
            }
            val preuploadResponse = postJson("$base/api/datasets/$repo/preupload/main", token, preupload)
            val modes = HashMap<String, String>()
            preuploadResponse.optJSONArray("files")?.let { array ->
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val path = item.optString("path")
                    modes[path] = item.optString("uploadMode", "regular")
                }
            }

            val lfsFiles = files.filter { modes[it.remotePath] == "lfs" }
            val regularFiles = files.filter { modes[it.remotePath] != "lfs" }

            if (lfsFiles.isNotEmpty()) {
                val batch = JSONObject().apply {
                    put("operation", "upload")
                    put("transfers", JSONArray().put("basic"))
                    put("objects", JSONArray().apply {
                        lfsFiles.forEach { f ->
                            put(JSONObject().apply {
                                put("oid", f.oid)
                                put("size", f.size)
                            })
                        }
                    })
                }
                val batchResponse = postJson("$base/datasets/$repo.git/info/lfs/objects/batch", token, batch)
                val objects = batchResponse.optJSONArray("objects")
                val uploads = HashMap<String, JSONObject>()
                if (objects != null) {
                    for (i in 0 until objects.length()) {
                        val item = objects.optJSONObject(i) ?: continue
                        val actions = item.optJSONObject("actions") ?: continue
                        val upload = actions.optJSONObject("upload") ?: continue
                        uploads[item.optString("oid")] = upload
                    }
                }
                for (f in lfsFiles) {
                    val upload = uploads[f.oid] ?: throw BackupException("batch-missing-object")
                    val href = upload.optString("href")
                    if (href.isBlank()) throw BackupException("batch-missing-href")
                    val headers = HashMap<String, String>()
                    upload.optJSONObject("header")?.let { h ->
                        h.keys().forEach { key -> headers[key] = h.optString(key) }
                    }
                    putStream(href, headers, f.uri, f.size)
                }
            }

            // Regular (non-LFS) files travel inline as base64 in the commit.
            val commit = JSONObject().apply {
                put("summary", summary)
                if (lfsFiles.isNotEmpty()) {
                    put("lfsFiles", JSONArray().apply {
                        lfsFiles.forEach { f ->
                            put(JSONObject().apply {
                                put("path", f.remotePath)
                                put("oid", f.oid)
                                put("size", f.size)
                            })
                        }
                    })
                }
                if (regularFiles.isNotEmpty()) {
                    put("files", JSONArray().apply {
                        regularFiles.forEach { f ->
                            put(JSONObject().apply {
                                put("path", f.remotePath)
                                put("content", base64(f.uri))
                                put("encoding", "base64")
                            })
                        }
                    })
                }
            }
            postJson("$base/api/datasets/$repo/commit/main", token, commit)

            // Never report a file as done on a 200 alone.
            val pathsInfo = JSONObject().apply {
                put("paths", JSONArray().apply { files.forEach { put(it.remotePath) } })
                put("expand", true)
            }
            val verified = postJson("$base/api/datasets/$repo/paths-info/main", token, pathsInfo)
            val okPaths = HashSet<String>()
            val failed = ArrayList<String>()
            val array = verified.optJSONArray("paths") ?: verified
            if (array is JSONArray) {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val path = item.optString("path")
                    val size = item.optLong("size", -1)
                    val oid = item.optJSONObject("lfs")?.optString("oid")
                    val match = files.firstOrNull { it.remotePath == path }
                    if (match != null && size == match.size && (oid == null || oid == match.oid)) {
                        okPaths.add(path)
                    } else if (match != null) {
                        failed.add(path)
                    }
                }
            }
            files.forEach { if (!okPaths.contains(it.remotePath) && !failed.contains(it.remotePath)) failed.add(it.remotePath) }
            failed.addAll(unreadable)

            result.success(
                mapOf(
                    "uploaded" to okPaths.toList(),
                    "failed" to failed,
                    "bytes" to files.sumOf { it.size },
                )
            )
        } catch (e: BackupException) {
            result.error("backup-failed", e.stage, null)
        } catch (e: Exception) {
            // The exception class is safe to report and is what tells a bad
            // path apart from a refused request. The message is not: it can
            // carry a URL or a token fragment, so it never leaves the device.
            Log.w(LOG_TAG, "upload batch failed: ${e.javaClass.simpleName}")
            result.error("backup-failed", "request-failed-${e.javaClass.simpleName}", null)
        }
    }

    private class BackupException(val stage: String) : Exception(stage)

    private fun sha256(uri: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
        openStream(uri).use { input ->
            val buffer = ByteArray(256 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun openStream(uri: String): java.io.InputStream {
        return context.contentResolver.openInputStream(android.net.Uri.parse(uri))
            ?: throw java.io.FileNotFoundException("cannot open $uri")
    }

    private fun sample(uri: String): String {
        val header = ByteArray(512)
        val read = openStream(uri).use { it.read(header) }
        val bytes = if (read > 0) header.copyOf(read) else ByteArray(0)
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }

    private fun base64(uri: String): String {
        val bytes = openStream(uri).use { it.readBytes() }
        if (bytes.size > MAX_INLINE_BYTES) throw BackupException("inline-too-large")
        return android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP)
    }

    private fun postJson(url: String, token: String, body: JSONObject): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 30000
            connection.readTimeout = 120000
            connection.doOutput = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Content-Type", "application/json")
            val payload = body.toString().toByteArray(Charsets.UTF_8)
            connection.setFixedLengthStreamingMode(payload.size)
            connection.outputStream.use { it.write(payload) }
            val code = connection.responseCode
            if (code !in 200..299) throw BackupException("http-$code")
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            return if (text.isBlank()) JSONObject() else JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun putStream(href: String, headers: Map<String, String>, uri: String, size: Long) {
        val connection = URL(href).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "PUT"
            connection.connectTimeout = 30000
            connection.readTimeout = 300000
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(size)
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            headers.forEach { (key, value) -> connection.setRequestProperty(key, value) }
            connection.outputStream.use { output: OutputStream ->
                openStream(uri).use { input ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            val code = connection.responseCode
            if (code !in 200..299) throw BackupException("put-$code")
        } finally {
            connection.disconnect()
        }
    }

    companion object {
        private const val CHANNEL = "deckers.thibault.aves/backup"
        private const val LOG_TAG = "AvesBackup"
        private const val MAX_INLINE_BYTES = 8L * 1024 * 1024
        private const val DEFAULT_BASE = "https://huggingface.co"
    }
}
