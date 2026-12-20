package com.swiperapp.controller

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodCall
import io.flutter.plugin.common.MethodChannel
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.UUID

class MainActivity : FlutterActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var pickerResult: MethodChannel.Result? = null
    private var pickerLimit = MAX_PICKED_IMAGES
    private var discoveryResult: MethodChannel.Result? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private val discovered = linkedMapOf<String, Map<String, Any?>>()

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, PLATFORM_CHANNEL)
            .setMethodCallHandler(::handleMethodCall)
    }

    override fun onDestroy() {
        finishDiscovery()
        super.onDestroy()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != LEGACY_PICKER_REQUEST) return
        val result = pickerResult ?: return
        val resultLimit = pickerLimit
        pickerResult = null
        pickerLimit = MAX_PICKED_IMAGES
        if (resultCode != Activity.RESULT_OK || data == null) {
            result.success(emptyList<Map<String, Any?>>())
            return
        }
        try {
            val uris = mutableListOf<Uri>()
            data.clipData?.let { clip ->
                for (index in 0 until clip.itemCount) uris += clip.getItemAt(index).uri
            } ?: data.data?.let { uris += it }
            val destination = File(filesDir, "selected-images").apply { mkdirs() }
            val selected =
                uris.take(resultLimit).mapIndexed { index, uri ->
                    val displayName = queryDisplayName(uri) ?: "image-${index + 1}"
                    val safeName = displayName.replace(Regex("[^A-Za-z0-9._-]"), "_")
                    val target = File(destination, "${UUID.randomUUID()}-$safeName")
                    contentResolver.openInputStream(uri).use { input ->
                        requireNotNull(input) { "Cannot open selected image" }
                        target.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
                    }
                    mapOf("path" to target.absolutePath, "name" to displayName, "size" to target.length())
                }
            result.success(selected)
        } catch (error: Exception) {
            result.error("PICK_FAILED", error.message, null)
        }
    }

    private fun handleMethodCall(call: MethodCall, result: MethodChannel.Result) {
        when (call.method) {
            "pickImagesWithSystemGallery" -> pickImagesWithSystemGallery(call, result)
            "isPhotoPickerAvailable" -> result.success(isPhotoPickerAvailable())
            "pickImagesWithDocumentPicker" -> pickImagesWithDocumentPicker(call, result)
            "discoverTvs" -> discoverTvs(result)
            "prepareUpdateDirectory" -> prepareUpdateDirectory(result)
            "installUpdate" -> installUpdate(call, result)
            else -> result.notImplemented()
        }
    }

    @Suppress("DEPRECATION")
    private fun isPhotoPickerAvailable(): Boolean {
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable()) return true

        val fallback =
            packageManager.resolveActivity(
                Intent(ActivityResultContracts.PickVisualMedia.ACTION_SYSTEM_FALLBACK_PICK_IMAGES),
                PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_SYSTEM_ONLY,
            ) ?: return false

        // The GMS activity can be advertised before its picker module is installed. Launching it
        // on devices without working Google Play connectivity opens a module-download error page.
        return fallback.activityInfo.packageName != GOOGLE_PLAY_SERVICES_PACKAGE
    }

    private fun pickImagesWithSystemGallery(call: MethodCall, result: MethodChannel.Result) {
        if (pickerResult != null) {
            result.error("PICK_IN_PROGRESS", "The image picker is already open", null)
            return
        }
        val intent = createSystemGalleryIntent()
        if (intent == null) {
            result.success(null)
            return
        }
        try {
            launchPicker(intent, requestedLimit(call), result)
        } catch (error: ActivityNotFoundException) {
            pickerResult = null
            result.success(null)
        }
    }

    private fun pickImagesWithDocumentPicker(call: MethodCall, result: MethodChannel.Result) {
        if (pickerResult != null) {
            result.error("PICK_IN_PROGRESS", "The image picker is already open", null)
            return
        }
        try {
            launchPicker(createDocumentPickerIntent(), requestedLimit(call), result)
        } catch (error: ActivityNotFoundException) {
            pickerResult = null
            result.error("PICK_UNAVAILABLE", error.message, null)
        }
    }

    private fun launchPicker(intent: Intent, limit: Int, result: MethodChannel.Result) {
        pickerResult = result
        pickerLimit = limit
        startActivityForResult(intent, LEGACY_PICKER_REQUEST)
    }

    private fun requestedLimit(call: MethodCall): Int =
        (call.argument<Int>("limit") ?: MAX_PICKED_IMAGES).coerceIn(1, MAX_PICKED_IMAGES)

    @Suppress("DEPRECATION")
    private fun createSystemGalleryIntent(): Intent? {
        val galleryPackages =
            packageManager
                .queryIntentActivities(
                    Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_GALLERY),
                    PackageManager.MATCH_DEFAULT_ONLY,
                ).mapTo(linkedSetOf()) { it.activityInfo.packageName }
        if (galleryPackages.isEmpty()) return null

        val intent = createGalleryPickerIntent()
        val packageName =
            packageManager
                .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .firstOrNull { candidate ->
                    val applicationInfo = candidate.activityInfo.applicationInfo
                    val systemFlags =
                        ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
                    candidate.activityInfo.packageName in galleryPackages &&
                        applicationInfo.flags and systemFlags != 0
                }?.activityInfo
                ?.packageName ?: return null
        return intent.setPackage(packageName)
    }

    private fun createGalleryPickerIntent() =
        Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }

    private fun createDocumentPickerIntent() =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "image/*"
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }

    private fun discoverTvs(result: MethodChannel.Result) {
        if (discoveryResult != null) {
            result.error("DISCOVERY_IN_PROGRESS", "TV discovery is already running", null)
            return
        }
        discoveryResult = result
        discovered.clear()
        val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        multicastLock = wifi.createMulticastLock("swiper-tv-discovery").apply {
            setReferenceCounted(false)
            acquire()
        }
        discoverViaUdp(wifi)
        val manager = getSystemService(Context.NSD_SERVICE) as NsdManager
        val listener =
            object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) = Unit

                override fun onServiceFound(service: NsdServiceInfo) {
                    if (!service.serviceType.startsWith(SERVICE_TYPE)) return
                    manager.resolveService(
                        service,
                        object : NsdManager.ResolveListener {
                            override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) = Unit

                            override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                                val host = serviceInfo.host?.hostAddress ?: return
                                val attributes =
                                    serviceInfo.attributes.mapValues { String(it.value, Charsets.UTF_8) }
                                val key = attributes["deviceId"] ?: "$host:${serviceInfo.port}"
                                discovered[key] =
                                    mapOf(
                                        "deviceId" to key,
                                        "name" to serviceInfo.serviceName,
                                        "host" to host,
                                        "port" to serviceInfo.port,
                                        "fingerprint" to attributes["fingerprint"],
                                    )
                            }
                        },
                    )
                }

                override fun onServiceLost(service: NsdServiceInfo) = Unit

                override fun onDiscoveryStopped(serviceType: String) = Unit

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    finishDiscovery("NSD start failed ($errorCode)")
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) = Unit
            }
        discoveryListener = listener
        manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        handler.postDelayed({ finishDiscovery() }, DISCOVERY_DURATION_MS)
    }

    private fun discoverViaUdp(wifi: WifiManager) {
        Thread(
                {
                    try {
                        DatagramSocket().use { socket ->
                            socket.broadcast = true
                            socket.soTimeout = UDP_RECEIVE_TIMEOUT_MS
                            val request = DISCOVERY_REQUEST.toByteArray(Charsets.UTF_8)
                            val targets =
                                linkedSetOf(
                                    InetAddress.getByName("255.255.255.255"),
                                    wifi.dhcpInfo?.let { dhcp ->
                                        val address =
                                            (dhcp.ipAddress and dhcp.netmask) or dhcp.netmask.inv()
                                        InetAddress.getByAddress(
                                            byteArrayOf(
                                                (address and 0xff).toByte(),
                                                (address shr 8 and 0xff).toByte(),
                                                (address shr 16 and 0xff).toByte(),
                                                (address shr 24 and 0xff).toByte(),
                                            ),
                                        )
                                    },
                                ).filterNotNull()
                            for (target in targets) {
                                socket.send(DatagramPacket(request, request.size, target, UDP_DISCOVERY_PORT))
                            }
                            val deadline = System.currentTimeMillis() + UDP_DISCOVERY_DURATION_MS
                            val buffer = ByteArray(UDP_MAX_PACKET_BYTES)
                            while (System.currentTimeMillis() < deadline) {
                                try {
                                    val response = DatagramPacket(buffer, buffer.size)
                                    socket.receive(response)
                                    val parts =
                                        String(response.data, 0, response.length, Charsets.UTF_8).split('|')
                                    if (parts.size != 5 || parts[0] != DISCOVERY_RESPONSE) continue
                                    val port = parts[3].toIntOrNull() ?: continue
                                    val fingerprint = parts[4]
                                    if (!fingerprint.matches(Regex("^[0-9a-f]{64}$"))) continue
                                    val entry =
                                        mapOf<String, Any?>(
                                            "deviceId" to parts[1],
                                            "name" to parts[2],
                                            "host" to response.address.hostAddress,
                                            "port" to port,
                                            "fingerprint" to fingerprint,
                                        )
                                    handler.post { discovered[parts[1]] = entry }
                                } catch (_: SocketTimeoutException) {
                                    // Retry until the bounded discovery window ends.
                                }
                            }
                        }
                    } catch (_: Exception) {
                        // Standard NSD remains active when UDP fallback is unavailable.
                    }
                },
                "swiper-udp-discovery",
            )
            .start()
    }

    private fun finishDiscovery(error: String? = null) {
        handler.removeCallbacksAndMessages(null)
        val result = discoveryResult
        discoveryResult = null
        val listener = discoveryListener
        discoveryListener = null
        if (listener != null) {
            try {
                (getSystemService(Context.NSD_SERVICE) as NsdManager).stopServiceDiscovery(listener)
            } catch (_: IllegalArgumentException) {
                // Discovery may already have stopped after a network transition.
            }
        }
        multicastLock?.let { if (it.isHeld) it.release() }
        multicastLock = null
        if (result != null) {
            if (error == null) result.success(discovered.values.toList())
            else result.error("DISCOVERY_FAILED", error, null)
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        var cursor: Cursor? = null
        return try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null && cursor.moveToFirst()) cursor.getString(0) else null
        } finally {
            cursor?.close()
        }
    }

    private fun prepareUpdateDirectory(result: MethodChannel.Result) {
        val directory = File(cacheDir, "updates")
        if (!directory.isDirectory && !directory.mkdirs()) {
            result.error("UPDATE_DIRECTORY_FAILED", "Cannot create update directory", null)
            return
        }
        result.success(directory.absolutePath)
    }

    private fun installUpdate(call: MethodCall, result: MethodChannel.Result) {
        val path = call.argument<String>("path")
        if (path.isNullOrBlank()) {
            result.error("INVALID_UPDATE", "Missing update package path", null)
            return
        }
        val updatesDirectory = File(cacheDir, "updates").canonicalFile
        val file = File(path).canonicalFile
        if (file.parentFile != updatesDirectory || !file.isFile || !file.name.endsWith(".apk")) {
            result.error("INVALID_UPDATE", "Invalid update package path", null)
            return
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            try {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:$packageName"),
                    ),
                )
                result.success("permission_required")
            } catch (error: Exception) {
                result.error("INSTALL_PERMISSION_FAILED", error.message, null)
            }
            return
        }
        try {
            val uri = UpdateFileProvider.uriFor(this, file)
            val intent =
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
            startActivity(intent)
            result.success("started")
        } catch (error: Exception) {
            result.error("INSTALL_FAILED", error.message, null)
        }
    }

    private companion object {
        const val PLATFORM_CHANNEL = "com.swiperapp.controller/platform"
        const val SERVICE_TYPE = "_swiper-tv._tcp."
        const val LEGACY_PICKER_REQUEST = 4101
        const val MAX_PICKED_IMAGES = 50
        const val GOOGLE_PLAY_SERVICES_PACKAGE = "com.google.android.gms"
        const val DISCOVERY_DURATION_MS = 5_000L
        const val UDP_DISCOVERY_DURATION_MS = 4_000L
        const val UDP_RECEIVE_TIMEOUT_MS = 500
        const val UDP_DISCOVERY_PORT = 39820
        const val UDP_MAX_PACKET_BYTES = 1024
        const val DISCOVERY_REQUEST = "SWIPER_DISCOVER_V1"
        const val DISCOVERY_RESPONSE = "SWIPER_TV_V1"
    }
}
