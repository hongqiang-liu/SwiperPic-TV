package com.swiperapp.tv

import com.swiperapp.tv.update.UpdatePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UpdatePolicyTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun parsesTvAssetAndComparesVersions() {
        val manifest =
            UpdatePolicy.parseManifest(
                """
                {
                  "schemaVersion": 1,
                  "version": "0.2.0",
                  "tag": "v0.2.0",
                  "notes": "更新说明",
                  "assets": {
                    "tvAndroid": {
                      "fileName": "SwiperApp-TV-Android-v0.2.0.apk",
                      "sha256": "${"a".repeat(64)}",
                      "sizeBytes": 4096
                    }
                  }
                }
                """.trimIndent(),
            )

        assertEquals("0.2.0", manifest.version)
        assertEquals("v0.2.0", manifest.tag)
        assertEquals("更新说明", manifest.notes)
        assertEquals("SwiperApp-TV-Android-v0.2.0.apk", manifest.asset.fileName)
        assertEquals(4096L, manifest.asset.sizeBytes)
        assertTrue(UpdatePolicy.isUpdateAvailable("0.2.0", "0.1.0"))
        assertFalse(UpdatePolicy.isUpdateAvailable("0.1.0", "0.1.0"))
        assertFalse(UpdatePolicy.isUpdateAvailable("0.9.9", "0.10.0"))
    }

    @Test
    fun rejectsUnsafeManifestValues() {
        val badName =
            """
            {
              "schemaVersion": 1,
              "version": "0.2.0",
              "tag": "v0.2.0",
              "assets": {
                "tvAndroid": {
                  "fileName": "../update.apk",
                  "sha256": "${"a".repeat(64)}",
                  "sizeBytes": 4096
                }
              }
            }
            """.trimIndent()
        val badHash =
            """
            {
              "schemaVersion": 1,
              "version": "0.2.0",
              "tag": "v0.2.0",
              "assets": {
                "tvAndroid": {
                  "fileName": "update.apk",
                  "sha256": "not-a-hash",
                  "sizeBytes": 4096
                }
              }
            }
            """.trimIndent()

        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.parseManifest(badName) }
        assertThrows(IllegalArgumentException::class.java) { UpdatePolicy.parseManifest(badHash) }
    }

    @Test
    fun computesFileSha256() {
        val file = temporaryFolder.newFile("payload.apk")
        file.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertEquals(
            "9f64a747e1b97f131fabb6b447296c9b6f0201e79fb3c5356e6c77e89b6a806a",
            UpdatePolicy.sha256Hex(file),
        )
    }
}
