package com.swiperapp.tv.update

import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext

class UpdateManager(
    private val manifestUrl: String = DEFAULT_MANIFEST_URL,
    private val downloadBaseUrl: String = DEFAULT_DOWNLOAD_BASE_URL,
) {
    fun fetchLatest(): UpdateManifest {
        val connection = open(manifestUrl)
        try {
            val code = connection.responseCode
            require(code == HttpURLConnection.HTTP_OK) { "HTTP $code" }
            val text =
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                    val builder = StringBuilder()
                    val buffer = CharArray(4096)
                    while (true) {
                        val read = reader.read(buffer)
                        if (read < 0) break
                        builder.append(buffer, 0, read)
                        require(builder.length <= MAX_MANIFEST_CHARS) { "Update manifest too large" }
                    }
                    builder.toString()
                }
            return UpdatePolicy.parseManifest(text)
        } finally {
            connection.disconnect()
        }
    }

    fun download(
        asset: UpdateAsset,
        directory: File,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): File {
        require(directory.isDirectory || directory.mkdirs()) { "Cannot create update directory" }
        val target = File(directory, asset.fileName)
        val partial = File(directory, "${asset.fileName}.part")
        val connection = open(downloadBaseUrl + asset.fileName)
        try {
            val code = connection.responseCode
            require(code == HttpURLConnection.HTTP_OK) { "HTTP $code" }
            val digest = MessageDigest.getInstance("SHA-256")
            var downloaded = 0L
            connection.inputStream.use { input ->
                FileOutputStream(partial).use { output ->
                    val buffer = ByteArray(32 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        downloaded += read
                        require(downloaded <= asset.sizeBytes) { "Update package exceeds declared size" }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        onProgress(downloaded, asset.sizeBytes)
                    }
                    output.flush()
                    output.fd.sync()
                }
            }
            require(downloaded == asset.sizeBytes) { "Update package size mismatch" }
            val actual =
                digest.digest().joinToString("") { byte ->
                    (byte.toInt() and 0xff).toString(16).padStart(2, '0')
                }
            require(actual == asset.sha256) { "Update package SHA-256 mismatch" }
            if (target.exists() && !target.delete()) error("Cannot replace previous update package")
            if (!partial.renameTo(target)) error("Cannot save update package")
            return target
        } catch (error: Exception) {
            partial.delete()
            throw error
        } finally {
            connection.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.instanceFollowRedirects = true
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("User-Agent", "SwiperTV")
        if (connection is HttpsURLConnection) {
            val sslContext = SSLContext.getInstance("TLSv1.2")
            sslContext.init(null, null, null)
            connection.sslSocketFactory = sslContext.socketFactory
        }
        return connection
    }

    companion object {
        const val DEFAULT_MANIFEST_URL =
            "https://github.com/hongqiang-liu/SwiperPic-TV/releases/latest/download/latest.json"
        const val DEFAULT_DOWNLOAD_BASE_URL =
            "https://github.com/hongqiang-liu/SwiperPic-TV/releases/latest/download/"
        private const val MAX_MANIFEST_CHARS = 256 * 1024
    }
}
