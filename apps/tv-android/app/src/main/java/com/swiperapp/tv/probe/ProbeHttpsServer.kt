package com.swiperapp.tv.probe

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.os.Build
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.nio.charset.Charset
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import org.json.JSONException

class ProbeHttpsServer(
    context: Context,
    private val sslContext: SSLContext,
    private val certificateSha256: String,
    private val onImageCommitted: (File, String) -> Unit,
    private val onPlaylistCommitted: (ProbePlaybackTask) -> Unit,
) {
    private val probeDirectory = File(context.filesDir, "probe").apply { mkdirs() }
    private val assetsDirectory = File(probeDirectory, ASSETS_DIRECTORY_NAME).apply { mkdirs() }
    private val taskStore = ProbeTaskStore(probeDirectory)
    private val workers: ExecutorService = Executors.newFixedThreadPool(MAX_CONNECTIONS)
    @Volatile private var running = false
    private var serverSocket: SSLServerSocket? = null
    private var acceptThread: Thread? = null

    val currentImage: File
        get() = File(probeDirectory, CURRENT_IMAGE_NAME)

    fun start(): Int {
        check(!running)
        val socket =
            sslContext.serverSocketFactory.createServerSocket(PORT) as SSLServerSocket
        socket.enabledProtocols = arrayOf("TLSv1.2")
        socket.soTimeout = ACCEPT_TIMEOUT_MS
        serverSocket = socket
        running = true
        acceptThread =
            Thread(
                    {
                        while (running) {
                            try {
                                val client = socket.accept() as SSLSocket
                                workers.execute { handle(client) }
                            } catch (_: SocketTimeoutException) {
                                // Re-check running periodically.
                            } catch (_: SocketException) {
                                if (running) throw IOException("TLS accept failed")
                            }
                        }
                    },
                    "swiper-probe-accept",
                )
                .apply { start() }
        writeStatusFile()
        return socket.localPort
    }

    fun stop() {
        running = false
        try {
            serverSocket?.close()
        } catch (_: IOException) {
            // Socket is already closed.
        }
        workers.shutdownNow()
        acceptThread = null
        serverSocket = null
    }

    private fun handle(socket: SSLSocket) {
        socket.use { client ->
            try {
                client.soTimeout = REQUEST_TIMEOUT_MS
                client.enabledProtocols = arrayOf("TLSv1.2")
                client.startHandshake()
                writeSessionFile(client)
                val input = BufferedInputStream(client.inputStream)
                val output = BufferedOutputStream(client.outputStream)
                val requestLine = readLine(input, MAX_REQUEST_LINE_BYTES) ?: return
                val requestParts = requestLine.split(' ')
                if (requestParts.size != 3 || requestParts[2] != "HTTP/1.1") {
                    respond(output, 400, errorJson("INVALID_REQUEST", "Malformed request line"))
                    return
                }
                val headers = readHeaders(input)
                val method = requestParts[0]
                val path = requestParts[1]
                when {
                    method == "GET" && path == "/v1/hello" -> respond(output, 200, helloJson())
                    method == "PUT" && path == "/v1/probe/image" -> receiveProbeImage(input, output, headers)
                    method == "PUT" && path.startsWith(ASSET_PATH_PREFIX) ->
                        receiveAsset(input, output, headers, path.removePrefix(ASSET_PATH_PREFIX))
                    method == "PUT" && path == PLAYLIST_PATH -> receivePlaylist(input, output, headers)
                    else -> respond(output, 404, errorJson("RESOURCE_NOT_FOUND", "Probe endpoint not found"))
                }
            } catch (_: SocketTimeoutException) {
                // The peer receives a closed connection and may retry with a fresh request.
            } catch (error: IOException) {
                Log.w(TAG, "TLS probe request failed", error)
            }
        }
    }

    private fun receiveProbeImage(
        input: BufferedInputStream,
        output: BufferedOutputStream,
        headers: Map<String, String>,
    ) {
        receiveImage(
            input = input,
            output = output,
            headers = headers,
            partial = File(probeDirectory, PARTIAL_IMAGE_NAME),
            target = currentImage,
            expectedAssetHash = null,
            onCommitted = onImageCommitted,
        )
    }

    private fun receiveAsset(
        input: BufferedInputStream,
        output: BufferedOutputStream,
        headers: Map<String, String>,
        assetHash: String,
    ) {
        if (!SHA_256_REGEX.matches(assetHash)) {
            respond(output, 400, errorJson("INVALID_REQUEST", "Asset path requires a SHA-256 hash"))
            return
        }
        receiveImage(
            input = input,
            output = output,
            headers = headers,
            partial = File(assetsDirectory, "$assetHash.part"),
            target = File(assetsDirectory, "$assetHash.image"),
            expectedAssetHash = assetHash,
            onCommitted = { _, _ -> },
        )
    }

    private fun receiveImage(
        input: BufferedInputStream,
        output: BufferedOutputStream,
        headers: Map<String, String>,
        partial: File,
        target: File,
        expectedAssetHash: String?,
        onCommitted: (File, String) -> Unit,
    ) {
        val contentLength = headers["content-length"]?.toLongOrNull()
        if (contentLength == null || contentLength <= 0) {
            respond(output, 400, errorJson("INVALID_REQUEST", "Content-Length is required"))
            return
        }
        if (contentLength > MAX_ASSET_BYTES) {
            respond(output, 413, errorJson("ASSET_TOO_LARGE", "Probe image exceeds 30 MiB"))
            return
        }
        val expectedHash = headers["x-content-sha256"]
        if (expectedHash == null || !SHA_256_REGEX.matches(expectedHash)) {
            respond(output, 400, errorJson("INVALID_REQUEST", "X-Content-SHA256 is required"))
            return
        }
        if (expectedAssetHash != null && expectedAssetHash != expectedHash) {
            respond(output, 422, errorJson("HASH_MISMATCH", "Asset path and content hash differ"))
            return
        }

        val digest = MessageDigest.getInstance("SHA-256")
        val startedAt = SystemClock.elapsedRealtime()
        var remaining = contentLength
        FileOutputStream(partial).use { fileOutput ->
            val buffer = ByteArray(STREAM_BUFFER_BYTES)
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) {
                    partial.delete()
                    respond(output, 400, errorJson("INVALID_REQUEST", "Request body ended early"))
                    return
                }
                fileOutput.write(buffer, 0, read)
                digest.update(buffer, 0, read)
                remaining -= read
            }
            fileOutput.fd.sync()
        }

        val actualDigest = digest.digest()
        if (!MessageDigest.isEqual(actualDigest, expectedHash.hexToBytes())) {
            partial.delete()
            respond(output, 422, errorJson("HASH_MISMATCH", "Probe image hash mismatch"))
            return
        }
        val bitmap = SampledImageDecoder.decode(partial, VERIFY_WIDTH, VERIFY_HEIGHT)
        if (bitmap == null) {
            partial.delete()
            respond(output, 422, errorJson("IMAGE_DECODE_FAILED", "Probe image cannot be decoded"))
            return
        }
        val decodedWidth = bitmap.width
        val decodedHeight = bitmap.height
        bitmap.recycle()

        if (!partial.renameTo(target)) {
            partial.delete()
            respond(output, 500, errorJson("INTERNAL_ERROR", "Cannot commit probe image"))
            return
        }
        val actualHash = actualDigest.toHex()
        val durationMs = maxOf(1L, SystemClock.elapsedRealtime() - startedAt)
        File(probeDirectory, UPLOAD_METRICS_FILE_NAME).writeText(
            "{\"receivedBytes\":$contentLength,\"sha256\":\"$actualHash\"," +
                "\"decodedWidth\":$decodedWidth,\"decodedHeight\":$decodedHeight," +
                "\"durationMs\":$durationMs}\n",
            Charsets.UTF_8,
        )
        onCommitted(target, actualHash)
        respond(
            output,
            200,
            "{\"state\":\"VERIFIED\",\"receivedBytes\":$contentLength," +
                "\"sha256\":\"$actualHash\",\"durationMs\":$durationMs," +
                "\"requestId\":\"req-probe-upload\"}",
        )
    }

    fun loadTasks(): List<ProbePlaybackTask> = taskStore.loadTasks()

    fun loadActiveTask(): ProbePlaybackTask? = taskStore.loadActiveTask()

    fun activateTask(taskId: String) = taskStore.setActive(taskId)

    fun setTaskUniformDuration(taskId: String, durationMs: Long): ProbePlaybackTask =
        taskStore.setUniformDuration(taskId, durationMs)

    fun deleteTask(taskId: String): Boolean = taskStore.delete(taskId)

    private fun receivePlaylist(
        input: BufferedInputStream,
        output: BufferedOutputStream,
        headers: Map<String, String>,
    ) {
        val contentLength = headers["content-length"]?.toIntOrNull()
        if (contentLength == null || contentLength <= 0 || contentLength > MAX_PLAYLIST_BYTES) {
            respond(output, 400, errorJson("INVALID_REQUEST", "Valid playlist Content-Length is required"))
            return
        }
        val bytes = ByteArray(contentLength)
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read < 0) {
                respond(output, 400, errorJson("INVALID_REQUEST", "Playlist body ended early"))
                return
            }
            offset += read
        }
        val body = bytes.toString(Charsets.UTF_8)
        val task =
            try {
                taskStore.create(body)
            } catch (error: JSONException) {
                respond(output, 422, errorJson("PLAYLIST_INVALID", error.message ?: "Invalid playlist"))
                return
            } catch (error: IllegalArgumentException) {
                respond(output, 422, errorJson("PLAYLIST_INVALID", error.message ?: "Invalid playlist"))
                return
            } catch (error: IllegalStateException) {
                respond(output, 500, errorJson("INTERNAL_ERROR", error.message ?: "Cannot save task"))
                return
            }
        onPlaylistCommitted(task)
        respond(
            output,
            200,
            "{\"state\":\"COMMITTED\",\"taskId\":\"${task.taskId}\"," +
                "\"itemCount\":${task.items.size}," +
                "\"requestId\":\"req-playlist-commit\"}",
        )
    }

    private fun readHeaders(input: BufferedInputStream): Map<String, String> {
        val headers = linkedMapOf<String, String>()
        var totalBytes = 0
        while (true) {
            val line = readLine(input, MAX_HEADER_LINE_BYTES) ?: throw IOException("Headers ended early")
            totalBytes += line.length + 2
            if (totalBytes > MAX_HEADER_BYTES) throw IOException("Headers too large")
            if (line.isEmpty()) return headers
            val separator = line.indexOf(':')
            if (separator <= 0) throw IOException("Malformed header")
            headers[line.substring(0, separator).trim().lowercase(Locale.US)] =
                line.substring(separator + 1).trim()
        }
    }

    private fun readLine(input: BufferedInputStream, maxBytes: Int): String? {
        val bytes = ArrayList<Byte>()
        while (bytes.size <= maxBytes) {
            val value = input.read()
            if (value < 0) return if (bytes.isEmpty()) null else throw IOException("Line ended early")
            if (value == '\n'.code) {
                if (bytes.isNotEmpty() && bytes.last() == '\r'.code.toByte()) bytes.removeAt(bytes.lastIndex)
                return bytes.toByteArray().toString(ASCII)
            }
            bytes.add(value.toByte())
        }
        throw IOException("Line too long")
    }

    private fun respond(output: BufferedOutputStream, status: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val reason =
            when (status) {
                200 -> "OK"
                400 -> "Bad Request"
                404 -> "Not Found"
                413 -> "Payload Too Large"
                422 -> "Unprocessable Entity"
                else -> "Internal Server Error"
            }
        val headers =
            "HTTP/1.1 $status $reason\r\n" +
                "Content-Type: application/json; charset=utf-8\r\n" +
                "Content-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n"
        output.write(headers.toByteArray(ASCII))
        output.write(bytes)
        output.flush()
    }

    private fun helloJson(): String =
        "{\"deviceId\":\"swiper-${certificateSha256.take(12)}\"," +
            "\"deviceName\":\"Swiper TV ${escapeJson(Build.MODEL)}\"," +
            "\"protocol\":{\"min\":1,\"max\":1},\"pairingEnabled\":false," +
            "\"authRequired\":true,\"certificateSha256\":\"$certificateSha256\"," +
            "\"requestId\":\"req-probe-hello\"}"

    private fun escapeJson(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"")

    private fun errorJson(code: String, message: String): String =
        "{\"requestId\":\"req-probe-error\",\"error\":{\"code\":\"$code\"," +
            "\"message\":\"$message\",\"retryable\":false,\"details\":{}}}"

    private fun writeStatusFile() {
        File(probeDirectory, STATUS_FILE_NAME).writeText(
            "{\"port\":$PORT,\"certificateSha256\":\"$certificateSha256\"," +
                "\"tls\":\"TLSv1.2\"}\n",
            Charsets.UTF_8,
        )
    }

    private fun writeSessionFile(socket: SSLSocket) {
        val session = socket.session
        File(probeDirectory, SESSION_FILE_NAME).writeText(
            "{\"protocol\":\"${session.protocol}\",\"cipherSuite\":\"${session.cipherSuite}\"}\n",
            Charsets.UTF_8,
        )
    }

    private fun String.hexToBytes(): ByteArray =
        ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(Locale.US, it) }

    private companion object {
        val ASCII: Charset = Charset.forName("US-ASCII")
        val SHA_256_REGEX = Regex("^[0-9a-f]{64}$")
        const val PORT = 39821
        const val MAX_CONNECTIONS = 2
        const val ACCEPT_TIMEOUT_MS = 1000
        const val REQUEST_TIMEOUT_MS = 60_000
        const val MAX_REQUEST_LINE_BYTES = 2048
        const val MAX_HEADER_LINE_BYTES = 4096
        const val MAX_HEADER_BYTES = 16 * 1024
        const val MAX_ASSET_BYTES = 30L * 1024 * 1024
        const val MAX_PLAYLIST_BYTES = 256 * 1024
        const val STREAM_BUFFER_BYTES = 16 * 1024
        const val VERIFY_WIDTH = 1280
        const val VERIFY_HEIGHT = 720
        const val TAG = "SwiperTlsProbe"
        const val CURRENT_IMAGE_NAME = "current-image"
        const val PARTIAL_IMAGE_NAME = "upload.part"
        const val STATUS_FILE_NAME = "status.json"
        const val SESSION_FILE_NAME = "last-session.json"
        const val UPLOAD_METRICS_FILE_NAME = "last-upload.json"
        const val ASSETS_DIRECTORY_NAME = "assets"
        const val ASSET_PATH_PREFIX = "/v1/assets/"
        const val PLAYLIST_PATH = "/v1/playlist"
    }
}
