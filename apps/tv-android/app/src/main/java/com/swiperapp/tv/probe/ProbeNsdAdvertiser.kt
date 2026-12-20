package com.swiperapp.tv.probe

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build

class ProbeNsdAdvertiser(context: Context) {
    private val manager = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private var listener: NsdManager.RegistrationListener? = null

    fun start(port: Int, certificateSha256: String, onResult: (String) -> Unit) {
        if (listener != null) return
        val registrationListener =
            object : NsdManager.RegistrationListener {
                override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {
                    onResult("NSD registered as ${serviceInfo.serviceName}")
                }

                override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    onResult("NSD registration failed ($errorCode)")
                }

                override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {
                    onResult("NSD stopped")
                }

                override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                    onResult("NSD stop failed ($errorCode)")
                }
            }
        listener = registrationListener
        val service =
            NsdServiceInfo().apply {
                serviceName = "Swiper TV ${Build.MODEL}"
                serviceType = SERVICE_TYPE
                setPort(port)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    setAttribute("fingerprint", certificateSha256)
                    setAttribute("deviceId", "swiper-${certificateSha256.take(12)}")
                }
            }
        manager.registerService(service, NsdManager.PROTOCOL_DNS_SD, registrationListener)
    }

    fun stop() {
        val current = listener ?: return
        listener = null
        try {
            manager.unregisterService(current)
        } catch (_: IllegalArgumentException) {
            // Some API 19 implementations discard registrations during network changes.
        }
    }

    private companion object {
        const val SERVICE_TYPE = "_swiper-tv._tcp."
    }
}
