package com.swiperapp.tv

import com.swiperapp.tv.probe.ProbeTaskStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProbeTaskStoreTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    @Test
    fun tasksPersistAndDeletingCollectsOnlyUnreferencedAssets() {
        val root = temporaryFolder.newFolder("probe")
        val assets = File(root, "assets").apply { mkdirs() }
        val redHash = "a".repeat(64)
        val sharedHash = "b".repeat(64)
        File(assets, "$redHash.image").writeBytes(byteArrayOf(1))
        File(assets, "$sharedHash.image").writeBytes(byteArrayOf(2))
        val store = ProbeTaskStore(root)

        val first = store.create(playlist("playlist-first", "第一个任务", redHash, sharedHash))
        val second = store.create(playlist("playlist-second", "第二个任务", sharedHash))

        assertEquals(2, store.loadTasks().size)
        assertFalse(first.loop)
        assertEquals("SLIDE_LEFT", first.items.first().transitionType)
        assertEquals(500L, first.items.first().transitionDurationMs)
        assertEquals(second.taskId, store.loadActiveTask()?.taskId)
        store.setActive(first.taskId)
        assertEquals(first.taskId, store.loadActiveTask()?.taskId)

        val updated = store.setUniformDuration(first.taskId, 7_000L)
        assertEquals(listOf(7_000L, 7_000L), updated.items.map { it.durationMs })
        assertEquals(
            listOf(7_000L, 7_000L),
            store.loadTasks().single { it.taskId == first.taskId }.items.map { it.durationMs },
        )
        assertEquals("SLIDE_LEFT", updated.items.first().transitionType)

        assertTrue(store.delete(first.taskId))
        assertFalse(File(assets, "$redHash.image").exists())
        assertTrue(File(assets, "$sharedHash.image").exists())
        assertEquals(listOf(second.taskId), store.loadTasks().map { it.taskId })

        assertTrue(store.delete(second.taskId))
        assertFalse(File(assets, "$sharedHash.image").exists())
        assertTrue(store.loadTasks().isEmpty())
    }

    @Test
    fun uniformDurationReplacesDifferentPerImageDurations() {
        val root = temporaryFolder.newFolder("uniform-duration")
        val assets = File(root, "assets").apply { mkdirs() }
        val hashes = (0 until 4).map { index -> ('c'.code + index).toChar().toString().repeat(64) }
        hashes.forEachIndexed { index, hash ->
            File(assets, "$hash.image").writeBytes(byteArrayOf(index.toByte()))
        }
        val store = ProbeTaskStore(root)
        val task = store.create(playlist("playlist-varied", "不同播放时长", *hashes.toTypedArray()))

        assertEquals(listOf(5_000L, 10_000L, 15_000L, 20_000L), task.items.map { it.durationMs })
        val updated = store.setUniformDuration(task.taskId, 12_000L)

        assertEquals(List(4) { 12_000L }, updated.items.map { it.durationMs })
        assertEquals(List(4) { 12_000L }, store.loadActiveTask()?.items?.map { it.durationMs })

        val maximum = store.setUniformDuration(task.taskId, 43_200_000L)
        assertEquals(List(4) { 43_200_000L }, maximum.items.map { it.durationMs })
        assertEquals(List(4) { 43_200_000L }, store.loadActiveTask()?.items?.map { it.durationMs })
    }

    private fun playlist(id: String, name: String, vararg hashes: String): String =
        """{
            "schemaVersion":1,
            "playlistId":"$id",
            "name":"$name",
            "items":[${hashes.mapIndexed { index, hash -> item(index, hash) }.joinToString(",")}],
            "playback":{"loop":false,"order":"SEQUENTIAL","backgroundColor":"#000000"}
        }""".trimIndent()

    private fun item(index: Int, hash: String): String =
        """{"itemId":"item-$index","assetId":"sha256-$hash","durationMs":${(index + 1) * 5000},"fitMode":"FIT","transition":{"type":"SLIDE_LEFT","durationMs":500}}"""
}
