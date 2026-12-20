package com.swiperapp.tv.probe

import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import org.json.JSONObject

class ProbeTaskStore(private val probeDirectory: File) {
    private val assetsDirectory = File(probeDirectory, ASSETS_DIRECTORY_NAME).apply { mkdirs() }
    private val tasksDirectory = File(probeDirectory, TASKS_DIRECTORY_NAME).apply { mkdirs() }
    private val activeTaskFile = File(probeDirectory, ACTIVE_TASK_FILE_NAME)

    init {
        migrateLegacyPlaylist()
    }

    @Synchronized
    fun create(body: String): ProbePlaybackTask {
        val parsed = parse(body, null)
        var taskId = parsed.taskId
        var target = taskDirectory(taskId)
        if (target.exists()) {
            taskId = "${taskId}-${System.currentTimeMillis()}"
            target = taskDirectory(taskId)
        }
        check(target.mkdirs()) { "Cannot create task directory" }
        val taskBody =
            JSONObject(body)
                .put("taskId", taskId)
                .put("createdAtMs", System.currentTimeMillis())
                .toString()
        writeAtomically(File(target, PLAYLIST_FILE_NAME), taskBody.toByteArray(Charsets.UTF_8))
        val task = parse(taskBody, target)
        setActive(task.taskId)
        return task
    }

    @Synchronized
    fun loadTasks(): List<ProbePlaybackTask> =
        tasksDirectory
            .listFiles()
            .orEmpty()
            .filter { it.isDirectory && TASK_ID_REGEX.matches(it.name) }
            .mapNotNull { directory ->
                try {
                    val file = File(directory, PLAYLIST_FILE_NAME)
                    if (file.isFile) parse(file.readText(Charsets.UTF_8), directory) else null
                } catch (_: Exception) {
                    null
                }
            }
            .sortedByDescending { it.createdAtMs }

    @Synchronized
    fun loadActiveTask(): ProbePlaybackTask? {
        val taskId = activeTaskFile.takeIf { it.isFile }?.readText(Charsets.UTF_8)?.trim()
        val tasks = loadTasks()
        return tasks.firstOrNull { it.taskId == taskId } ?: tasks.firstOrNull()
    }

    @Synchronized
    fun setActive(taskId: String) {
        require(TASK_ID_REGEX.matches(taskId)) { "Invalid taskId" }
        require(taskDirectory(taskId).isDirectory) { "Task does not exist" }
        writeAtomically(activeTaskFile, taskId.toByteArray(Charsets.UTF_8))
    }

    @Synchronized
    fun setUniformDuration(taskId: String, durationMs: Long): ProbePlaybackTask {
        require(TASK_ID_REGEX.matches(taskId)) { "Invalid taskId" }
        require(durationMs in MIN_DURATION_MS..MAX_DURATION_MS) { "Invalid item duration" }
        val directory = taskDirectory(taskId)
        val playlistFile = File(directory, PLAYLIST_FILE_NAME)
        require(playlistFile.isFile) { "Task does not exist" }
        val root = JSONObject(playlistFile.readText(Charsets.UTF_8))
        val items = root.getJSONArray("items")
        for (index in 0 until items.length()) {
            items.getJSONObject(index).put("durationMs", durationMs)
        }
        val body = root.toString()
        writeAtomically(playlistFile, body.toByteArray(Charsets.UTF_8))
        return parse(body, directory)
    }

    @Synchronized
    fun delete(taskId: String): Boolean {
        require(TASK_ID_REGEX.matches(taskId)) { "Invalid taskId" }
        val target = taskDirectory(taskId)
        if (!target.isDirectory) return false
        check(target.deleteRecursively()) { "Cannot delete task" }
        if (activeTaskFile.isFile && activeTaskFile.readText(Charsets.UTF_8).trim() == taskId) {
            activeTaskFile.delete()
        }
        removeUnreferencedAssets()
        return true
    }

    private fun parse(body: String, taskDirectory: File?): ProbePlaybackTask {
        val root = JSONObject(body)
        require(root.optInt("schemaVersion", -1) == 1) { "Unsupported schemaVersion" }
        val playlistId = root.getString("playlistId")
        require(PLAYLIST_ID_REGEX.matches(playlistId)) { "Invalid playlistId" }
        val taskId = root.optString("taskId", playlistId)
        require(TASK_ID_REGEX.matches(taskId)) { "Invalid taskId" }
        val name = root.optString("name", "播放任务").trim().ifEmpty { "播放任务" }
        require(name.length <= MAX_NAME_LENGTH) { "Task name is too long" }
        val sourceItems = root.getJSONArray("items")
        require(sourceItems.length() in 1..MAX_PLAYLIST_ITEMS) { "Playlist must contain 1–200 items" }
        val items = ArrayList<ProbePlaylistItem>(sourceItems.length())
        for (index in 0 until sourceItems.length()) {
            val source = sourceItems.getJSONObject(index)
            val assetId = source.getString("assetId")
            require(assetId.startsWith(ASSET_ID_PREFIX)) { "Invalid assetId" }
            val assetHash = assetId.removePrefix(ASSET_ID_PREFIX)
            require(SHA_256_REGEX.matches(assetHash)) { "Invalid assetId" }
            val file = File(assetsDirectory, "$assetHash.image")
            require(file.isFile) { "Missing asset $assetId" }
            val durationMs = source.getLong("durationMs")
            require(durationMs in MIN_DURATION_MS..MAX_DURATION_MS) { "Invalid item duration" }
            val fitMode = source.optString("fitMode", "FIT")
            require(fitMode == "FIT" || fitMode == "FILL") { "Invalid fit mode" }
            val transition = source.optJSONObject("transition")
            val transitionType = transition?.optString("type", "NONE") ?: "NONE"
            require(transitionType in TRANSITION_TYPES) { "Invalid transition type" }
            val transitionDurationMs = transition?.optLong("durationMs", 0L) ?: 0L
            require(transitionDurationMs in 0L..MAX_TRANSITION_DURATION_MS) {
                "Invalid transition duration"
            }
            items +=
                ProbePlaylistItem(
                    assetId,
                    file,
                    durationMs,
                    fitMode,
                    transitionType,
                    transitionDurationMs,
                )
        }
        val fallbackCreatedAt = taskDirectory?.lastModified()?.takeIf { it > 0 } ?: System.currentTimeMillis()
        return ProbePlaybackTask(
            taskId = taskId,
            name = name,
            createdAtMs = root.optLong("createdAtMs", fallbackCreatedAt),
            loop = root.optJSONObject("playback")?.optBoolean("loop", true) ?: true,
            items = items,
        )
    }

    private fun removeUnreferencedAssets() {
        val referenced =
            loadTasks()
                .flatMap { it.items }
                .map { it.assetId.removePrefix(ASSET_ID_PREFIX) }
                .toSet()
        assetsDirectory.listFiles().orEmpty().forEach { file ->
            val hash = file.name.removeSuffix(".image")
            val shouldDelete =
                file.isFile &&
                    (file.extension == "part" || (file.extension == "image" && hash !in referenced))
            check(!shouldDelete || file.delete()) { "Cannot remove unreferenced asset" }
        }
    }

    private fun migrateLegacyPlaylist() {
        val legacy = File(probeDirectory, PLAYLIST_FILE_NAME)
        if (!legacy.isFile || tasksDirectory.listFiles().orEmpty().isNotEmpty()) return
        try {
            create(legacy.readText(Charsets.UTF_8))
            legacy.delete()
        } catch (_: Exception) {
            // Keep the legacy file for diagnostics if migration cannot complete.
        }
    }

    private fun taskDirectory(taskId: String): File = File(tasksDirectory, taskId.lowercase(Locale.US))

    private fun writeAtomically(target: File, bytes: ByteArray) {
        val temporary = File(target.parentFile, "${target.name}.part")
        FileOutputStream(temporary).use { output ->
            output.write(bytes)
            output.fd.sync()
        }
        if (target.exists() && !target.delete()) {
            temporary.delete()
            throw IllegalStateException("Cannot replace ${target.name}")
        }
        if (!temporary.renameTo(target)) {
            temporary.delete()
            throw IllegalStateException("Cannot commit ${target.name}")
        }
    }

    companion object {
        val SHA_256_REGEX = Regex("^[0-9a-f]{64}$")
        val PLAYLIST_ID_REGEX = Regex("^[A-Za-z0-9._-]{1,128}$")
        val TASK_ID_REGEX = Regex("^[A-Za-z0-9._-]{1,160}$")
        const val ASSETS_DIRECTORY_NAME = "assets"
        const val TASKS_DIRECTORY_NAME = "tasks"
        const val ACTIVE_TASK_FILE_NAME = "active-task-id"
        const val PLAYLIST_FILE_NAME = "playlist.json"
        const val ASSET_ID_PREFIX = "sha256-"
        const val MAX_PLAYLIST_ITEMS = 200
        const val MAX_NAME_LENGTH = 120
        const val MIN_DURATION_MS = 2_000L
        const val MAX_DURATION_MS = 43_200_000L
        const val MAX_TRANSITION_DURATION_MS = 3_000L
        val TRANSITION_TYPES = setOf("NONE", "FADE", "SLIDE_LEFT", "SLIDE_RIGHT", "KEN_BURNS")
    }
}
