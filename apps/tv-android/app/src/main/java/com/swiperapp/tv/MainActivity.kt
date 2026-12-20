package com.swiperapp.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import android.widget.Toast
import android.window.OnBackInvokedDispatcher
import com.swiperapp.tv.device.DeviceCertificateStore
import com.swiperapp.tv.probe.ProbeHttpsServer
import com.swiperapp.tv.probe.ProbeNsdAdvertiser
import com.swiperapp.tv.probe.ProbePlaybackTask
import com.swiperapp.tv.probe.ProbePlaylistItem
import com.swiperapp.tv.probe.ProbeTaskStore
import com.swiperapp.tv.probe.SampledImageDecoder
import com.swiperapp.tv.probe.ProbeUdpDiscovery
import com.swiperapp.tv.update.UpdateFileProvider
import com.swiperapp.tv.update.UpdateManager
import com.swiperapp.tv.update.UpdateManifest
import com.swiperapp.tv.update.UpdatePolicy
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var imageView: ImageView
    private lateinit var statusPanel: View
    private lateinit var taskLibraryButton: Button
    private lateinit var taskPanel: View
    private lateinit var taskList: LinearLayout
    private lateinit var taskEmpty: TextView
    private lateinit var taskLoading: View
    private lateinit var taskCount: TextView
    private lateinit var closeTasksButton: Button
    private lateinit var checkUpdateButton: Button
    private lateinit var checkUpdateTasksButton: Button
    private var updateTaskRunning = false
    private var awaitingInstallPermission = false
    private var pendingUpdateFile: File? = null
    private val updateManager = UpdateManager()
    private var displayedBitmap: Bitmap? = null
    private val thumbnailBitmaps = mutableListOf<Bitmap>()
    private var server: ProbeHttpsServer? = null
    private var advertiser: ProbeNsdAdvertiser? = null
    private var udpDiscovery: ProbeUdpDiscovery? = null
    private val playbackHandler = Handler(Looper.getMainLooper())
    private var playlist: List<ProbePlaylistItem> = emptyList()
    private var playlistIndex = 0
    private var playlistLoop = true
    private var activeTaskId: String? = null
    private var taskDataGeneration = 0
    private var lastBackPressedAt = 0L
    private var lastHiddenConfirmPressedAt = 0L
    private val hidePlaybackControls = Runnable {
        if (playlist.isNotEmpty() && taskPanel.visibility != View.VISIBLE) {
            taskLibraryButton.visibility = View.GONE
            lastHiddenConfirmPressedAt = 0L
        }
    }
    private val advancePlayback = Runnable {
        if (playlist.isNotEmpty()) {
            if (playlistIndex + 1 < playlist.size) {
                playlistIndex += 1
                renderCurrentPlaylistItem(animate = true)
            } else if (playlistLoop) {
                playlistIndex = 0
                renderCurrentPlaylistItem(animate = true)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        statusView = findViewById(R.id.probe_status)
        imageView = findViewById(R.id.probe_image)
        statusPanel = findViewById(R.id.status_panel)
        taskLibraryButton = findViewById(R.id.task_library_button)
        taskPanel = findViewById(R.id.task_panel)
        taskList = findViewById(R.id.task_list)
        taskEmpty = findViewById(R.id.task_empty)
        taskLoading = findViewById(R.id.task_loading)
        taskCount = findViewById(R.id.task_count)
        closeTasksButton = findViewById(R.id.close_tasks)
        checkUpdateButton = findViewById(R.id.check_update)
        checkUpdateTasksButton = findViewById(R.id.check_update_tasks)
        taskLibraryButton.setOnClickListener { showTaskLibrary() }
        configureTaskButton(taskLibraryButton, R.drawable.playback_control_button, FOCUS_SCALE_SMALL)
        closeTasksButton.setOnClickListener { hideTaskLibrary() }
        configureTaskButton(closeTasksButton, R.drawable.task_action_close_button)
        checkUpdateButton.setOnClickListener { checkForUpdates(checkUpdateButton) }
        checkUpdateTasksButton.setOnClickListener { checkForUpdates(checkUpdateTasksButton) }
        configureTaskButton(checkUpdateTasksButton, R.drawable.task_action_update_button)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                ::handleBackPressed,
            )
        }
        applyImmersiveMode()
        findViewById<Button>(R.id.open_settings).requestFocus()
        if (BuildConfig.ENABLE_DIAGNOSTIC_LOGS) {
            startProbe()
        } else {
            statusView.text = getString(R.string.waiting_message)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersiveMode()
    }

    override fun onResume() {
        super.onResume()
        if (awaitingInstallPermission) {
            awaitingInstallPermission = false
            val file = pendingUpdateFile
            pendingUpdateFile = null
            val permissionGranted =
                Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    packageManager.canRequestPackageInstalls()
            if (file != null && file.isFile && permissionGranted) {
                val anchor =
                    if (taskPanel.visibility == View.VISIBLE) checkUpdateTasksButton else checkUpdateButton
                openUpdateInstaller(file, anchor)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isConfirmKey =
            event.keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                event.keyCode == KeyEvent.KEYCODE_ENTER ||
                event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (
            playlist.isNotEmpty() &&
                taskPanel.visibility != View.VISIBLE &&
                taskLibraryButton.visibility != View.VISIBLE &&
                isConfirmKey
        ) {
            if (event.action == KeyEvent.ACTION_UP) {
                val now = SystemClock.elapsedRealtime()
                if (now - lastHiddenConfirmPressedAt <= CONTROL_REVEAL_DOUBLE_PRESS_MS) {
                    showPlaybackControls()
                } else {
                    lastHiddenConfirmPressedAt = now
                }
            }
            return true
        }
        if (
            event.action == KeyEvent.ACTION_DOWN &&
                playlist.isNotEmpty() &&
                taskPanel.visibility != View.VISIBLE &&
                taskLibraryButton.visibility == View.VISIBLE
        ) {
            schedulePlaybackControlsHide()
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        advertiser?.stop()
        udpDiscovery?.stop()
        server?.stop()
        playbackHandler.removeCallbacksAndMessages(null)
        displayedBitmap?.recycle()
        displayedBitmap = null
        recycleThumbnailBitmaps()
        super.onDestroy()
    }

    private fun startProbe() {
        try {
            val identity = DeviceCertificateStore(this).getOrCreate()
            val probeServer =
                ProbeHttpsServer(
                    this,
                    identity.sslContext,
                    identity.certificateSha256,
                    onImageCommitted = { file, hash ->
                    runOnUiThread {
                        showImage(file)
                        statusView.text = getString(R.string.probe_image_verified, hash.take(16))
                    }
                    },
                    onPlaylistCommitted = { task ->
                        runOnUiThread {
                            startTask(task)
                            refreshTaskLibrary()
                        }
                    },
                )
            val port = probeServer.start()
            server = probeServer
            val restoredTask = probeServer.loadActiveTask()
            if (restoredTask != null) {
                imageView.post {
                    if (!isFinishing && !isDestroyed) startTask(restoredTask)
                }
            } else {
                showImage(probeServer.currentImage)
            }
            refreshTaskLibrary()
            statusView.text =
                getString(R.string.probe_ready, port, identity.certificateSha256.chunked(4).joinToString(" "))
            advertiser =
                ProbeNsdAdvertiser(this).also { nsd ->
                    nsd.start(port, identity.certificateSha256) { result ->
                        runOnUiThread { statusView.append("\n$result") }
                    }
                }
            udpDiscovery =
                ProbeUdpDiscovery(
                        deviceId = "swiper-${identity.certificateSha256.take(12)}",
                        deviceName = "Swiper TV ${Build.MODEL}",
                        httpsPort = port,
                        certificateSha256 = identity.certificateSha256,
                    )
                    .also { it.start() }
        } catch (error: Exception) {
            statusView.text = getString(R.string.probe_failed, error.javaClass.simpleName)
        }
    }

    private fun showImage(file: File) {
        if (!file.isFile) return
        val width = imageView.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
        val height = imageView.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val bitmap = SampledImageDecoder.decode(file, width, height) ?: return
        val previous = displayedBitmap
        displayedBitmap = bitmap
        imageView.setImageBitmap(bitmap)
        previous?.recycle()
    }

    private fun startTask(task: ProbePlaybackTask) {
        server?.activateTask(task.taskId)
        activeTaskId = task.taskId
        playlistLoop = task.loop
        startPlaylist(task.items)
    }

    private fun startPlaylist(items: List<ProbePlaylistItem>) {
        playbackHandler.removeCallbacks(advancePlayback)
        playlist = items
        playlistIndex = 0
        statusPanel.visibility = View.GONE
        taskLibraryButton.visibility = View.VISIBLE
        taskLibraryButton.requestFocus()
        renderCurrentPlaylistItem(animate = false)
        schedulePlaybackControlsHide()
    }

    private fun renderCurrentPlaylistItem(animate: Boolean) {
        val item = playlist.getOrNull(playlistIndex) ?: return
        imageView.scaleType =
            if (item.fitMode == "FILL") ImageView.ScaleType.CENTER_CROP else ImageView.ScaleType.FIT_CENTER
        showImage(item.file)
        applyTransition(item, animate)
        File(filesDir, "probe/playback-state.json").writeText(
            "{\"taskId\":\"${activeTaskId.orEmpty()}\",\"index\":$playlistIndex," +
                "\"assetId\":\"${item.assetId}\"," +
                "\"durationMs\":${item.durationMs},\"updatedAt\":${System.currentTimeMillis()}}\n",
            Charsets.UTF_8,
        )
        playbackHandler.removeCallbacks(advancePlayback)
        if (playlistLoop || playlistIndex < playlist.lastIndex) {
            playbackHandler.postDelayed(advancePlayback, item.durationMs)
        }
    }

    private fun applyTransition(item: ProbePlaylistItem, animate: Boolean) {
        imageView.animate().cancel()
        imageView.alpha = 1f
        imageView.translationX = 0f
        imageView.scaleX = 1f
        imageView.scaleY = 1f
        if (!animate || item.transitionType == "NONE" || item.transitionDurationMs == 0L) return
        val animation = imageView.animate().setDuration(item.transitionDurationMs)
        when (item.transitionType) {
            "FADE" -> {
                imageView.alpha = 0f
                animation.alpha(1f)
            }
            "SLIDE_LEFT" -> {
                imageView.alpha = 0.4f
                imageView.translationX = imageView.width * 0.15f
                animation.alpha(1f).translationX(0f)
            }
            "SLIDE_RIGHT" -> {
                imageView.alpha = 0.4f
                imageView.translationX = imageView.width * -0.15f
                animation.alpha(1f).translationX(0f)
            }
            "KEN_BURNS" -> {
                imageView.alpha = 0.5f
                imageView.scaleX = 0.9f
                imageView.scaleY = 0.9f
                animation.alpha(1f).scaleX(1f).scaleY(1f)
            }
        }
        animation.start()
    }

    private fun showTaskLibrary() {
        playbackHandler.removeCallbacks(hidePlaybackControls)
        taskLibraryButton.visibility = View.GONE
        taskPanel.visibility = View.VISIBLE
        showTaskLibraryLoading()
        closeTasksButton.requestFocus()
        refreshTaskLibrary(TASK_PANEL_FIRST_PAINT_DELAY_MS)
    }

    private fun hideTaskLibrary() {
        taskDataGeneration += 1
        taskPanel.visibility = View.GONE
        taskLoading.visibility = View.GONE
        taskLibraryButton.visibility = View.VISIBLE
        taskLibraryButton.requestFocus()
        schedulePlaybackControlsHide()
    }

    private fun refreshTaskLibrary(delayMs: Long = 0L) {
        val generation = ++taskDataGeneration
        if (taskPanel.visibility != View.VISIBLE) {
            loadTaskCount(generation)
            return
        }
        showTaskLibraryLoading()
        val targetSize = (96 * resources.displayMetrics.density).toInt()
        val load = Runnable {
            if (generation != taskDataGeneration || taskPanel.visibility != View.VISIBLE) return@Runnable
            Thread {
                    val result =
                        runCatching {
                            server.orThrow().loadTasks().map { task ->
                                LoadedTaskRow(
                                    task = task,
                                    thumbnails =
                                        List(MAX_TASK_THUMBNAILS) { index ->
                                            task.items.getOrNull(index)?.let { item ->
                                                SampledImageDecoder.decode(item.file, targetSize, targetSize)
                                            }
                                        },
                                )
                            }
                        }
                    runOnUiThread { applyLoadedTaskRows(generation, result) }
                }
                .start()
        }
        if (delayMs > 0L) {
            taskPanel.postDelayed(load, delayMs)
        } else {
            load.run()
        }
    }

    private fun loadTaskCount(generation: Int) {
        Thread {
                val count = runCatching { server.orThrow().loadTasks().size }.getOrNull()
                runOnUiThread {
                    if (isFinishing || isDestroyed || generation != taskDataGeneration || count == null) {
                        return@runOnUiThread
                    }
                    taskLibraryButton.text = getString(R.string.task_library_with_count, count)
                    taskCount.text = getString(R.string.task_count, count)
                }
            }
            .start()
    }

    private fun applyLoadedTaskRows(
        generation: Int,
        result: Result<List<LoadedTaskRow>>,
    ) {
        val rows = result.getOrNull()
        if (
            isFinishing ||
                isDestroyed ||
                generation != taskDataGeneration ||
                taskPanel.visibility != View.VISIBLE
        ) {
            rows?.recycleThumbnails()
            return
        }
        taskLoading.visibility = View.GONE
        recycleThumbnailBitmaps()
        taskList.removeAllViews()
        if (rows == null) {
            taskList.visibility = View.GONE
            taskEmpty.text = getString(R.string.task_library_load_failed)
            taskEmpty.visibility = View.VISIBLE
            closeTasksButton.requestFocus()
            return
        }
        taskLibraryButton.text = getString(R.string.task_library_with_count, rows.size)
        taskCount.text = getString(R.string.task_count, rows.size)
        taskEmpty.text = getString(R.string.task_library_empty)
        taskEmpty.visibility = if (rows.isEmpty()) View.VISIBLE else View.GONE
        taskList.visibility = View.VISIBLE
        rows.forEach { row ->
            thumbnailBitmaps += row.thumbnails.filterNotNull()
            taskList.addView(createTaskRow(row.task, row.thumbnails))
        }
        if (rows.isNotEmpty()) {
            taskList.findViewWithTag<Button>(PLAY_TASK_TAG)?.requestFocus()
                ?: closeTasksButton.requestFocus()
        }
    }

    private fun showTaskLibraryLoading() {
        taskEmpty.visibility = View.GONE
        taskList.visibility = View.GONE
        taskLoading.visibility = View.VISIBLE
    }

    private fun createTaskRow(task: ProbePlaybackTask, thumbnailImages: List<Bitmap?>): View {
        val density = resources.displayMetrics.density
        val horizontalFocusInset = (TASK_CARD_HORIZONTAL_INSET_DP * density).toInt()
        val container =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                setBackgroundResource(R.drawable.task_card_background)
                setPadding(
                    horizontalFocusInset,
                    (12 * density).toInt(),
                    horizontalFocusInset,
                    (12 * density).toInt(),
                )
                layoutParams =
                    LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { bottomMargin = (TASK_CARD_SPACING_DP * density).toInt() }
            }
        val title =
            TextView(this).apply {
                text = if (task.taskId == activeTaskId) "▶ ${task.name}" else task.name
                setTextColor(Color.WHITE)
                textSize = 18f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }
        val formattedTime =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date(task.createdAtMs))
        val summary =
            TextView(this).apply {
                text = getString(R.string.task_summary, task.items.size, formattedTime)
                setTextColor(Color.LTGRAY)
                textSize = 14f
            }
        val thumbnails = createTaskThumbnails(task, thumbnailImages)
        val uniformDurationMs = task.items.map { it.durationMs }.distinct().singleOrNull()
        val duration =
            Button(this).apply {
                text =
                    if (uniformDurationMs != null) {
                        getString(
                            R.string.task_uniform_duration,
                            formatPlaybackDuration(uniformDurationMs),
                        )
                    } else {
                        getString(R.string.task_uniform_duration_mixed)
                    }
                isFocusable = true
                setOnClickListener { showUniformDurationDialog(task, this) }
                configureTaskButton(this, R.drawable.task_action_duration_button, FOCUS_SCALE_SMALL)
            }
        val actions =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                clipChildren = false
            }
        val play =
            Button(this).apply {
                text = getString(R.string.play_task)
                tag = PLAY_TASK_TAG
                isFocusable = true
                configureTaskButton(this, R.drawable.task_action_play_button)
                setOnClickListener {
                    startTask(task)
                    hideTaskLibrary()
                }
            }
        val delete =
            Button(this).apply {
                text = getString(R.string.delete_task)
                isFocusable = true
                configureTaskButton(this, R.drawable.task_action_delete_button)
                setOnClickListener { confirmDeleteTask(task, this) }
            }
        val actionSpacing = (8 * density).toInt()
        actions.addView(
            play,
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = actionSpacing
            },
        )
        actions.addView(delete, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        container.addView(title)
        container.addView(summary)
        container.addView(thumbnails)
        container.addView(
            duration,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { bottomMargin = (8 * density).toInt() },
        )
        container.addView(actions)
        return container
    }

    private fun createTaskThumbnails(task: ProbePlaybackTask, thumbnailImages: List<Bitmap?>): View {
        val density = resources.displayMetrics.density
        val spacing = (4 * density).toInt()
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            weightSum = MAX_TASK_THUMBNAILS.toFloat()
            setPadding(0, (8 * density).toInt(), 0, (8 * density).toInt())
            repeat(MAX_TASK_THUMBNAILS) { index ->
                val thumbnail =
                    SquareThumbnailView(this@MainActivity).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setBackgroundColor(Color.rgb(36, 40, 49))
                        contentDescription =
                            if (index < task.items.size) {
                                getString(R.string.task_thumbnail_description, index + 1)
                            } else {
                                null
                            }
                    }
                if (index < task.items.size) {
                    thumbnailImages.getOrNull(index)?.let(thumbnail::setImageBitmap)
                } else {
                    thumbnail.visibility = View.INVISIBLE
                }
                addView(
                    thumbnail,
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (index < MAX_TASK_THUMBNAILS - 1) marginEnd = spacing
                    },
                )
            }
        }
    }

    private fun recycleThumbnailBitmaps() {
        thumbnailBitmaps.forEach { bitmap ->
            if (!bitmap.isRecycled) bitmap.recycle()
        }
        thumbnailBitmaps.clear()
    }

    private fun showUniformDurationDialog(task: ProbePlaybackTask, durationButton: Button) {
        val density = resources.displayMetrics.density
        val durations = task.items.map { it.durationMs }.distinct()
        val initialSeconds = ((durations.singleOrNull() ?: task.items.first().durationMs) / 1000).toInt()
        val picker =
            NumberPicker(this).apply {
                minValue = 0
                maxValue = DURATION_SECONDS.lastIndex
                displayedValues = DURATION_LABELS
                value = nearestDurationIndex(initialSeconds)
                wrapSelectorWheel = false
                isFocusable = true
                isFocusableInTouchMode = true
                descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
                setOnLongPressUpdateInterval(DURATION_LONG_PRESS_INTERVAL_MS)
            }
        val pickerRow =
            LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER
                addView(picker)
            }
        val content =
            LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                val horizontalPadding = (24 * density).toInt()
                setPadding(horizontalPadding, 0, horizontalPadding, 0)
                addView(
                    TextView(this@MainActivity).apply {
                        text = getString(R.string.set_task_duration_message)
                        setTextColor(Color.LTGRAY)
                        textSize = 16f
                    },
                )
                addView(pickerRow)
            }
        val dialog =
            AlertDialog.Builder(this)
            .setTitle(getString(R.string.set_task_duration_title, task.name))
            .setView(content)
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.save) { _, _ ->
                updateTaskUniformDuration(task, DURATION_SECONDS[picker.value], durationButton)
            }
            .create()
        dialog.setOnKeyListener { target, keyCode, event ->
            val isConfirmKey =
                keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    keyCode == KeyEvent.KEYCODE_ENTER ||
                    keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER
            val isDurationKey =
                keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
            val focusedView = dialog.currentFocus
            val dialogButtonHasFocus =
                focusedView == dialog.getButton(AlertDialog.BUTTON_NEGATIVE) ||
                    focusedView == dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            when {
                isDurationKey &&
                    focusedView == picker &&
                    event.action == KeyEvent.ACTION_DOWN &&
                    event.repeatCount > 0 -> {
                    val direction = if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                    picker.value =
                        (picker.value + direction * DURATION_LONG_PRESS_STEP).coerceIn(
                            picker.minValue,
                            picker.maxValue,
                        )
                    true
                }
                isConfirmKey && dialogButtonHasFocus -> false
                isConfirmKey -> {
                    if (event.action == KeyEvent.ACTION_UP) {
                        val seconds = DURATION_SECONDS[picker.value]
                        target.dismiss()
                        updateTaskUniformDuration(task, seconds, durationButton)
                    }
                    true
                }
                else -> false
            }
        }
        dialog.setOnShowListener { picker.requestFocus() }
        dialog.setOnDismissListener {
            if (durationButton.isAttachedToWindow && durationButton.isClickable) {
                durationButton.requestFocus()
            }
        }
        dialog.show()
    }

    private fun nearestDurationIndex(seconds: Int): Int =
        DURATION_SECONDS.indices.minByOrNull { index -> abs(DURATION_SECONDS[index] - seconds) } ?: 0

    private fun formatPlaybackDuration(durationMs: Long): String {
        val seconds = (durationMs / 1000).toInt()
        val fixedIndex = DURATION_SECONDS.indexOf(seconds)
        if (fixedIndex >= 0) return DURATION_LABELS[fixedIndex]
        return when {
            seconds % 3600 == 0 -> getString(R.string.duration_hours, seconds / 3600)
            seconds % 60 == 0 -> getString(R.string.duration_minutes, seconds / 60)
            else -> getString(R.string.duration_seconds, seconds)
        }
    }

    private fun updateTaskUniformDuration(
        task: ProbePlaybackTask,
        seconds: Int,
        durationButton: Button,
    ) {
        val previousText = durationButton.text
        durationButton.text = getString(R.string.task_duration_saving)
        durationButton.isClickable = false
        durationButton.requestFocus()
        Thread {
                val result =
                    runCatching {
                        server.orThrow().setTaskUniformDuration(task.taskId, seconds * 1000L)
                    }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    val updated = result.getOrNull()
                    if (updated != null) {
                        if (activeTaskId == updated.taskId) {
                            playlist = updated.items
                            playlistLoop = updated.loop
                            playlistIndex = playlistIndex.coerceAtMost(playlist.lastIndex)
                            renderCurrentPlaylistItem(animate = false)
                        }
                        durationButton.text =
                            getString(
                                R.string.task_uniform_duration,
                                formatPlaybackDuration(seconds * 1000L),
                            )
                        Toast.makeText(
                                this,
                                getString(
                                    R.string.task_duration_updated,
                                    formatPlaybackDuration(seconds * 1000L),
                                ),
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    } else {
                        durationButton.text = previousText
                        Toast.makeText(this, R.string.task_duration_update_failed, Toast.LENGTH_SHORT).show()
                    }
                    durationButton.isClickable = true
                    if (durationButton.isAttachedToWindow) durationButton.requestFocus()
                }
            }
            .start()
    }

    private fun configureTaskButton(
        button: Button,
        backgroundResource: Int,
        focusedScale: Float = FOCUS_SCALE,
    ) {
        button.setBackgroundResource(backgroundResource)
        button.setTextColor(Color.WHITE)
        button.isAllCaps = false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            button.stateListAnimator = null
        }
        button.setOnFocusChangeListener { view, hasFocus ->
            view.animate().cancel()
            val scale = if (hasFocus) focusedScale else 1f
            view.animate().scaleX(scale).scaleY(scale).setDuration(FOCUS_ANIMATION_MS).start()
        }
    }

    private fun confirmDeleteTask(task: ProbePlaybackTask, deleteButton: Button) {
        val dialog =
            AlertDialog.Builder(this)
            .setTitle(R.string.delete_task_title)
            .setMessage(getString(R.string.delete_task_message, task.name))
            .setNegativeButton(R.string.cancel, null)
            .setPositiveButton(R.string.delete_task) { _, _ -> deleteTask(task, deleteButton) }
            .create()
        dialog.setOnDismissListener {
            if (deleteButton.isAttachedToWindow && deleteButton.isClickable) deleteButton.requestFocus()
        }
        dialog.show()
    }

    private fun checkForUpdates(anchor: Button) {
        if (updateTaskRunning) return
        updateTaskRunning = true
        setUpdateButtonsEnabled(false)
        val previousStatus = statusView.text
        val checkingStatus = getString(R.string.checking_update)
        if (statusPanel.visibility == View.VISIBLE) {
            statusView.text = checkingStatus
        }
        Thread {
                val result =
                    runCatching {
                        val manifest = updateManager.fetchLatest()
                        val available =
                            UpdatePolicy.isUpdateAvailable(manifest.version, BuildConfig.VERSION_NAME)
                        Pair(manifest, available)
                    }
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    updateTaskRunning = false
                    setUpdateButtonsEnabled(true)
                    if (statusPanel.visibility == View.VISIBLE && statusView.text == checkingStatus) {
                        statusView.text = previousStatus
                    }
                    result
                        .onSuccess { (manifest, available) ->
                            if (!available) {
                                showUpdateDialog(
                                    title = getString(R.string.update_title),
                                    message = getString(R.string.update_latest, currentVersionLabel()),
                                    positive = getString(R.string.confirm),
                                    onPositive = null,
                                    anchor = anchor,
                                )
                            } else {
                                val notes =
                                    manifest.notes.ifBlank { getString(R.string.update_no_notes) }
                                showUpdateDialog(
                                    title =
                                        getString(R.string.update_available_title, manifest.version),
                                    message =
                                        getString(
                                            R.string.update_available_message,
                                            currentVersionLabel(),
                                            formatFileSize(manifest.asset.sizeBytes),
                                            notes,
                                        ),
                                    positive = getString(R.string.update_now),
                                    negative = getString(R.string.update_later),
                                    onPositive = { downloadUpdate(anchor, manifest) },
                                    anchor = anchor,
                                )
                            }
                        }
                        .onFailure { error ->
                            showUpdateDialog(
                                title = getString(R.string.update_title),
                                message =
                                    getString(
                                        R.string.update_check_failed,
                                        error.message ?: error.javaClass.simpleName,
                                    ),
                                positive = getString(R.string.confirm),
                                onPositive = null,
                                anchor = anchor,
                            )
                        }
                }
            }
            .start()
    }

    private fun downloadUpdate(anchor: Button, manifest: UpdateManifest) {
        if (updateTaskRunning) return
        updateTaskRunning = true
        setUpdateButtonsEnabled(false)
        val dialog =
            AlertDialog.Builder(this)
                .setTitle(R.string.update_download_title)
                .setMessage(getString(R.string.update_downloading, 0))
                .setCancelable(false)
                .create()
        dialog.show()
        val directory = File(cacheDir, "updates").apply { mkdirs() }
        directory.listFiles().orEmpty().forEach { file ->
            if (file.isFile && (file.extension == "part" || file.extension == "apk")) file.delete()
        }
        var lastPercent = -1
        Thread {
                val result =
                    runCatching {
                        updateManager.download(manifest.asset, directory) { downloaded, total ->
                            if (total <= 0L) return@download
                            val percent =
                                ((downloaded * 100) / total).toInt().coerceIn(0, 100)
                            if (
                                percent != lastPercent &&
                                    (percent == 0 || percent == 100 || percent - lastPercent >= 5)
                            ) {
                                lastPercent = percent
                                runOnUiThread {
                                    if (!isFinishing && !isDestroyed && dialog.isShowing) {
                                        dialog.setMessage(
                                            getString(R.string.update_downloading, percent),
                                        )
                                    }
                                }
                            }
                        }
                    }
                runOnUiThread {
                    if (dialog.isShowing) dialog.dismiss()
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    updateTaskRunning = false
                    setUpdateButtonsEnabled(true)
                    result
                        .onSuccess { file -> installUpdatePackage(file, anchor) }
                        .onFailure { error ->
                            showUpdateDialog(
                                title = getString(R.string.update_title),
                                message =
                                    getString(
                                        R.string.update_download_failed,
                                        error.message ?: error.javaClass.simpleName,
                                    ),
                                positive = getString(R.string.confirm),
                                onPositive = null,
                                anchor = anchor,
                            )
                        }
                }
            }
            .start()
    }

    private fun installUpdatePackage(file: File, anchor: Button) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            pendingUpdateFile = file
            awaitingInstallPermission = true
            Toast.makeText(this, R.string.update_install_permission, Toast.LENGTH_LONG).show()
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    ),
                )
            } catch (error: Exception) {
                awaitingInstallPermission = false
                pendingUpdateFile = null
                showUpdateDialog(
                    title = getString(R.string.update_title),
                    message = getString(R.string.update_install_failed),
                    positive = getString(R.string.confirm),
                    onPositive = null,
                    anchor = anchor,
                )
            }
            return
        }
        openUpdateInstaller(file, anchor)
    }

    private fun openUpdateInstaller(file: File, anchor: Button) {
        try {
            val uri = UpdateFileProvider.uriFor(this, file)
            val intent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            startActivity(intent)
            Toast.makeText(this, R.string.update_install_opened, Toast.LENGTH_LONG).show()
        } catch (error: Exception) {
            showUpdateDialog(
                title = getString(R.string.update_title),
                message = getString(R.string.update_install_failed),
                positive = getString(R.string.confirm),
                onPositive = null,
                anchor = anchor,
            )
        }
    }

    private fun showUpdateDialog(
        title: String,
        message: String,
        positive: String,
        onPositive: (() -> Unit)?,
        anchor: Button,
        negative: String? = null,
    ) {
        val builder =
            AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton(positive) { _, _ -> onPositive?.invoke() }
        if (negative != null) {
            builder.setNegativeButton(negative, null)
        }
        val dialog = builder.create()
        dialog.setOnDismissListener {
            if (anchor.isAttachedToWindow && anchor.isClickable) anchor.requestFocus()
        }
        dialog.show()
    }

    private fun setUpdateButtonsEnabled(enabled: Boolean) {
        checkUpdateButton.isEnabled = enabled
        checkUpdateTasksButton.isEnabled = enabled
    }

    private fun currentVersionLabel(): String = BuildConfig.VERSION_NAME.removeSuffix("-debug")

    private fun formatFileSize(bytes: Long): String =
        when {
            bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }

    private fun deleteTask(task: ProbePlaybackTask, deleteButton: Button) {
        val previousText = deleteButton.text
        val deletingActiveTask = activeTaskId == task.taskId
        val loadingStartedAt = SystemClock.elapsedRealtime()
        deleteButton.text = getString(R.string.task_deleting)
        deleteButton.isClickable = false
        deleteButton.requestFocus()
        Thread {
                val result =
                    runCatching {
                        val deleted = server.orThrow().deleteTask(task.taskId)
                        val nextTask =
                            if (deleted && deletingActiveTask) {
                                server.orThrow().loadTasks().firstOrNull()
                            } else {
                                null
                            }
                        DeleteTaskResult(deleted, nextTask)
                    }
                val loadingElapsed = SystemClock.elapsedRealtime() - loadingStartedAt
                val remainingLoadingTime = (DELETE_LOADING_MIN_DURATION_MS - loadingElapsed).coerceAtLeast(0L)
                playbackHandler.postDelayed(deleteResult@{
                    if (isFinishing || isDestroyed) return@deleteResult
                    val deleted = result.getOrNull()
                    if (deleted?.deleted == true) {
                        if (deletingActiveTask) {
                            stopPlayback()
                            if (deleted.nextTask != null) {
                                startTask(deleted.nextTask)
                            } else {
                                statusPanel.visibility = View.VISIBLE
                                statusView.text = getString(R.string.waiting_message)
                            }
                        }
                        refreshTaskLibrary()
                    } else {
                        deleteButton.text = previousText
                        deleteButton.isClickable = true
                        if (deleteButton.isAttachedToWindow) deleteButton.requestFocus()
                        Toast.makeText(this, R.string.task_delete_failed, Toast.LENGTH_SHORT).show()
                    }
                }, remainingLoadingTime)
            }
            .start()
    }

    private fun stopPlayback() {
        playbackHandler.removeCallbacks(advancePlayback)
        playbackHandler.removeCallbacks(hidePlaybackControls)
        playlist = emptyList()
        playlistIndex = 0
        playlistLoop = true
        activeTaskId = null
        imageView.setImageDrawable(null)
        displayedBitmap?.recycle()
        displayedBitmap = null
        taskLibraryButton.visibility = View.VISIBLE
        File(filesDir, "probe/playback-state.json").delete()
    }

    private fun ProbeHttpsServer?.orThrow(): ProbeHttpsServer =
        this ?: throw IllegalStateException("Probe server is not running")

    private fun showPlaybackControls() {
        lastHiddenConfirmPressedAt = 0L
        taskLibraryButton.visibility = View.VISIBLE
        taskLibraryButton.requestFocus()
        schedulePlaybackControlsHide()
    }

    private fun schedulePlaybackControlsHide() {
        playbackHandler.removeCallbacks(hidePlaybackControls)
        if (playlist.isNotEmpty() && taskPanel.visibility != View.VISIBLE) {
            playbackHandler.postDelayed(hidePlaybackControls, PLAYBACK_CONTROLS_TIMEOUT_MS)
        }
    }

    @SuppressLint("GestureBackNavigation")
    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        handleBackPressed()
    }

    private fun handleBackPressed() {
        if (taskPanel.visibility == View.VISIBLE) {
            hideTaskLibrary()
            lastBackPressedAt = 0L
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (now - lastBackPressedAt <= BACK_EXIT_WINDOW_MS) {
            finish()
            return
        }
        lastBackPressedAt = now
        Toast.makeText(this, R.string.press_back_again_to_exit, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val PLAY_TASK_TAG = "play-task"
        const val BACK_EXIT_WINDOW_MS = 2_000L
        const val CONTROL_REVEAL_DOUBLE_PRESS_MS = 2_000L
        const val PLAYBACK_CONTROLS_TIMEOUT_MS = 10_000L
        const val MAX_TASK_THUMBNAILS = 4
        const val TASK_CARD_HORIZONTAL_INSET_DP = 10
        const val TASK_CARD_SPACING_DP = 8
        const val FOCUS_SCALE = 1.06f
        const val FOCUS_SCALE_SMALL = 1.03f
        const val FOCUS_ANIMATION_MS = 120L
        const val DURATION_LONG_PRESS_INTERVAL_MS = 40L
        const val DURATION_LONG_PRESS_STEP = 2
        const val TASK_PANEL_FIRST_PAINT_DELAY_MS = 50L
        const val DELETE_LOADING_MIN_DURATION_MS = 350L
        val DURATION_SECONDS =
            intArrayOf(
                10,
                20,
                30,
                40,
                50,
                60,
                120,
                180,
                300,
                600,
                900,
                1_200,
                1_800,
                3_600,
                7_200,
                10_800,
                14_400,
                18_000,
                21_600,
                25_200,
                28_800,
                32_400,
                36_000,
                39_600,
                43_200,
            )
        val DURATION_LABELS =
            arrayOf(
                "10秒",
                "20秒",
                "30秒",
                "40秒",
                "50秒",
                "1分钟",
                "2分钟",
                "3分钟",
                "5分钟",
                "10分钟",
                "15分钟",
                "20分钟",
                "30分钟",
                "1小时",
                "2小时",
                "3小时",
                "4小时",
                "5小时",
                "6小时",
                "7小时",
                "8小时",
                "9小时",
                "10小时",
                "11小时",
                "12小时",
            )
    }

    @Suppress("DEPRECATION")
    private fun applyImmersiveMode() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}

private data class LoadedTaskRow(
    val task: ProbePlaybackTask,
    val thumbnails: List<Bitmap?>,
)

private fun List<LoadedTaskRow>.recycleThumbnails() {
    flatMap { it.thumbnails }.filterNotNull().forEach { bitmap ->
        if (!bitmap.isRecycled) bitmap.recycle()
    }
}

private data class DeleteTaskResult(
    val deleted: Boolean,
    val nextTask: ProbePlaybackTask?,
)

private class SquareThumbnailView(context: android.content.Context) : ImageView(context) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, widthMeasureSpec)
        setMeasuredDimension(measuredWidth, measuredWidth)
    }
}
