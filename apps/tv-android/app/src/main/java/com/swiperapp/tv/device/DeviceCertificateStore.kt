@file:Suppress("DEPRECATION")

package com.swiperapp.tv.device

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.security.KeyPairGeneratorSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.spec.ECGenParameterSpec
import java.util.Calendar
import java.util.Locale
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.security.auth.x500.X500Principal

class DeviceCertificateStore(private val context: Context) {
    data class DeviceTlsIdentity(
        val sslContext: SSLContext,
        val certificateSha256: String,
    )

    fun getOrCreate(): DeviceTlsIdentity {
        val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }
        val keyAlias =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) MODERN_KEY_ALIAS else LEGACY_KEY_ALIAS
        if (!keyStore.containsAlias(keyAlias)) {
            generateKeyPair(keyAlias)
            keyStore.load(null)
        }
        val certificate = requireNotNull(keyStore.getCertificate(keyAlias))
        val keyManagerFactory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keyManagerFactory.init(keyStore, null)
        val sslContext = SSLContext.getInstance("TLSv1.2")
        sslContext.init(keyManagerFactory.keyManagers, null, null)
        return DeviceTlsIdentity(
            sslContext = sslContext,
            certificateSha256 = sha256(certificate.encoded),
        )
    }

    @SuppressLint("NewApi")
    private fun generateKeyPair(keyAlias: String) {
        val start = Calendar.getInstance()
        val end = Calendar.getInstance().apply { add(Calendar.YEAR, CERTIFICATE_VALIDITY_YEARS) }
        val subject = X500Principal("CN=Swiper TV Device")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEY_STORE)
            generator.initialize(
                KeyGenParameterSpec.Builder(
                        keyAlias,
                        KeyProperties.PURPOSE_SIGN,
                    )
                    .setAlgorithmParameterSpec(ECGenParameterSpec(MODERN_EC_CURVE))
                    .setDigests(
                        KeyProperties.DIGEST_NONE,
                        KeyProperties.DIGEST_SHA256,
                        KeyProperties.DIGEST_SHA512,
                    )
                    .setUserAuthenticationRequired(false)
                    .setCertificateSubject(subject)
                    .setCertificateSerialNumber(CERTIFICATE_SERIAL)
                    .setCertificateNotBefore(start.time)
                    .setCertificateNotAfter(end.time)
                    .build(),
            )
            generator.generateKeyPair()
        } else {
            val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, ANDROID_KEY_STORE)
            @Suppress("DEPRECATION")
            val specification =
                KeyPairGeneratorSpec.Builder(context)
                    .setAlias(keyAlias)
                    .setKeySize(KEY_SIZE_BITS)
                    .setSubject(subject)
                    .setSerialNumber(CERTIFICATE_SERIAL)
                    .setStartDate(start.time)
                    .setEndDate(end.time)
                    .build()
            generator.initialize(specification)
            generator.generateKeyPair()
        }
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(Locale.US, it) }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val LEGACY_KEY_ALIAS = "swiper-device-tls-v2"
        const val MODERN_KEY_ALIAS = "swiper-device-tls-ec-v1"
        const val MODERN_EC_CURVE = "secp256r1"
        const val KEY_SIZE_BITS = 2048
        const val CERTIFICATE_VALIDITY_YEARS = 20
        val CERTIFICATE_SERIAL: BigInteger = BigInteger.valueOf(1L)
    }
}
