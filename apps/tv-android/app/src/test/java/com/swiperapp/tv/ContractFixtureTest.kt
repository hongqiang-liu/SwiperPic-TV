package com.swiperapp.tv

import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContractFixtureTest {
    private val fixtureRoot: File = findRepositoryRoot().resolve("contracts/fixtures")

    @Test
    fun allManifestPayloadsAreJsonWithDeclaredExpectations() {
        val manifest = readObject("manifest.json")
        val cases = manifest.getJSONArray("cases")

        assertEquals(17, cases.length())
        for (index in 0 until cases.length()) {
            val fixture = cases.getJSONObject(index)
            val path = fixture.getString("path")
            assertTrue(path, readObject(path).length() > 0)
            if (!fixture.getBoolean("valid")) {
                assertFalse(path, fixture.getString("expectedError").isBlank())
            }
        }
    }

    @Test
    fun sha256VectorsMatchExactUtf8Bytes() {
        val vectors = readObject("vectors/sha256.json").getJSONArray("vectors")

        for (index in 0 until vectors.length()) {
            val vector = vectors.getJSONObject(index)
            val bytes = vector.getString("inputHex").hexToBytes()
            assertEquals(vector.getString("inputUtf8"), bytes.toString(StandardCharsets.UTF_8))
            assertEquals(vector.getString("expectedHex"), sha256(bytes).toHex())
        }
    }

    @Test
    fun canonicalRequestAndHmacSha256VectorMatch() {
        val vector = readObject("vectors/hmac-sha256.json")
        val request = vector.getJSONObject("request")
        val sortedPath = request.getString("pathWithUnsortedQuery").canonicalPath()
        val canonical =
            listOf(
                    request.getString("method").uppercase(),
                    sortedPath,
                    request.getString("keyId"),
                    request.getLong("counter").toString(),
                    request.getString("nonce"),
                    request.getString("contentSha256"),
                )
                .joinToString("\n")

        assertEquals(vector.getString("canonicalString"), canonical)
        assertEquals(vector.getString("canonicalUtf8Hex"), canonical.toByteArray().toHex())

        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(Base64.getDecoder().decode(vector.getString("secretBase64")), "HmacSHA256"))
        val signature = Base64.getEncoder().encodeToString(mac.doFinal(canonical.toByteArray()))
        assertEquals(vector.getString("expectedSignatureBase64"), signature)
    }

    private fun readObject(relativePath: String): JSONObject =
        JSONObject(fixtureRoot.resolve(relativePath).readText(Charsets.UTF_8))

    private fun findRepositoryRoot(): File {
        var current = File(requireNotNull(System.getProperty("user.dir"))).absoluteFile
        while (true) {
            if (current.resolve("contracts/fixtures/manifest.json").isFile) return current
            current = current.parentFile ?: error("Cannot locate repository fixture root")
        }
    }

    private fun String.canonicalPath(): String {
        val parts = split("?", limit = 2)
        if (parts.size == 1) return this
        val query =
            parts[1]
                .split("&")
                .map { pair -> pair.split("=", limit = 2) }
                .sortedWith(compareBy<List<String>> { it[0] }.thenBy { it.getOrElse(1) { "" } })
                .joinToString("&") { it.joinToString("=") }
        return "${parts[0]}?$query"
    }

    private fun sha256(bytes: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.hexToBytes(): ByteArray {
        require(length % 2 == 0)
        return ByteArray(length / 2) { index -> substring(index * 2, index * 2 + 2).toInt(16).toByte() }
    }
}
