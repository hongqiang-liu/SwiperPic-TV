package com.swiperapp.tv.probe

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketException
import java.nio.charset.Charset

class ProbeUdpDiscovery(
    private val deviceId: String,
    private val deviceName: String,
    private val httpsPort: Int,
    private val certificateSha256: String,
) {
    @Volatile private var running = false
    private var socket: DatagramSocket? = null
    private var thread: Thread? = null

    fun start() {
        if (running) return
        val discoverySocket = DatagramSocket(DISCOVERY_PORT).apply { broadcast = true }
        socket = discoverySocket
        running = true
        thread =
            Thread(
                    {
                        val buffer = ByteArray(MAX_PACKET_BYTES)
                        while (running) {
                            try {
                                val request = DatagramPacket(buffer, buffer.size)
                                discoverySocket.receive(request)
                                val message = String(request.data, 0, request.length, UTF_8)
                                if (message != DISCOVERY_REQUEST) continue
                                val response =
                                    listOf(
                                            DISCOVERY_RESPONSE,
                                            deviceId,
                                            deviceName.replace('|', '-'),
                                            httpsPort.toString(),
                                            certificateSha256,
                                        )
                                        .joinToString("|")
                                        .toByteArray(UTF_8)
                                discoverySocket.send(
                                    DatagramPacket(response, response.size, request.address, request.port),
                                )
                            } catch (_: SocketException) {
                                if (running) throw IllegalStateException("UDP discovery socket failed")
                            }
                        }
                    },
                    "swiper-udp-discovery",
                )
                .apply { start() }
    }

    fun stop() {
        running = false
        socket?.close()
        socket = null
        thread = null
    }

    private companion object {
        val UTF_8: Charset = Charset.forName("UTF-8")
        const val DISCOVERY_PORT = 39820
        const val DISCOVERY_REQUEST = "SWIPER_DISCOVER_V1"
        const val DISCOVERY_RESPONSE = "SWIPER_TV_V1"
        const val MAX_PACKET_BYTES = 1024
    }
}
