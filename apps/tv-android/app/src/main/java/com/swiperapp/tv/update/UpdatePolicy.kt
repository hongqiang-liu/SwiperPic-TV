package com.swiperapp.tv.update

import java.io.File
import java.security.MessageDigest
import org.json.JSONObject

data class UpdateAsset(
    val fileName: String,
    val sha256: String,
    val sizeBytes: Long,
)

data class UpdateManifest(
    val version: String,
    val tag: String,
    val notes: String,
    val asset: UpdateAsset,
)

object UpdatePolicy {
    const val MAX_APK_BYTES = 200L * 1024L * 1024L
    private val VERSION_REGEX = Regex("^[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][0-9A-Za-z.-]+)?$")
    private val TAG_REGEX = Regex("^v[0-9A-Za-z][0-9A-Za-z._-]*$")
    private val FILE_NAME_REGEX = Regex("^[A-Za-z0-9][A-Za-z0-9._-]*\\.apk$")
    private val SHA_256_REGEX = Regex("^[0-9a-f]{64}$")

    fun parseManifest(body: String): UpdateManifest {
        val root = JSONObject(body)
        require(root.optInt("schemaVersion", -1) == 1) { "Unsupported update manifest version" }
        val version = root.getString("version")
        require(VERSION_REGEX.matches(version)) { "Invalid update version" }
        val tag = root.getString("tag")
        require(TAG_REGEX.matches(tag)) { "Invalid update tag" }
        val notes = root.optString("notes", "")
        val assetJson = root.getJSONObject("assets").getJSONObject("tvAndroid")
        val fileName = assetJson.getString("fileName")
        require(FILE_NAME_REGEX.matches(fileName) && !fileName.contains("..")) {
            "Invalid update file name"
        }
        val sha256 = assetJson.getString("sha256")
        require(SHA_256_REGEX.matches(sha256)) { "Invalid update sha256" }
        val sizeBytes = assetJson.getLong("sizeBytes")
        require(sizeBytes in 1..MAX_APK_BYTES) { "Invalid update size" }
        return UpdateManifest(
            version = version,
            tag = tag,
            notes = notes,
            asset = UpdateAsset(fileName = fileName, sha256 = sha256, sizeBytes = sizeBytes),
        )
    }

    fun isUpdateAvailable(candidate: String, current: String): Boolean =
        compareVersions(candidate, current) > 0

    fun compareVersions(left: String, right: String): Int {
        val leftParts = parseCore(left)
        val rightParts = parseCore(right)
        for (index in 0..2) {
            val difference = leftParts[index].compareTo(rightParts[index])
            if (difference != 0) return difference
        }
        val leftPrerelease = left.trim().contains('-')
        val rightPrerelease = right.trim().contains('-')
        return when {
            leftPrerelease == rightPrerelease -> 0
            leftPrerelease -> -1
            else -> 1
        }
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(32 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte ->
            (byte.toInt() and 0xff).toString(16).padStart(2, '0')
        }
    }

    private fun parseCore(version: String): List<Int> {
        val core = version.trim().substringBefore('-').substringBefore('+')
        val parts = core.split('.')
        require(parts.size == 3) { "Invalid version: $version" }
        return parts.map { part ->
            part.toIntOrNull() ?: throw IllegalArgumentException("Invalid version: $version")
        }
    }
}
