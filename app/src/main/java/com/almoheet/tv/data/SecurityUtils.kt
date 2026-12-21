package com.almoheet.tv.data

import android.app.Activity
import android.content.Context
import android.util.Base64
import android.view.WindowManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Security & Anti-Piracy Suite for AL MOHEET TV.
 * Provides AES-128 Stream URL Encryption, FLAG_SECURE window recording protection,
 * and Hardware Anti-Share Device Locking.
 */
object SecurityUtils {

    private const val SECRET_KEY_SEED = "ALMOHEET_TV_SECURE_CRYPTO_SEED_2026"
    private const val IV_SEED = "ALMOHEET_TV_IV16"
    private const val STORAGE_KEY_ALIAS = "almoheet_secure_prefs_v1"

    private fun getSecretKey(): SecretKeySpec {
        val sha = MessageDigest.getInstance("SHA-256")
        val keyBytes = sha.digest(SECRET_KEY_SEED.toByteArray(Charsets.UTF_8)).copyOf(16)
        return SecretKeySpec(keyBytes, "AES")
    }

    private fun getIv(): IvParameterSpec {
        val ivBytes = IV_SEED.toByteArray(Charsets.UTF_8).copyOf(16)
        return IvParameterSpec(ivBytes)
    }

    private fun getStorageKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = keyStore.getKey(STORAGE_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                STORAGE_KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return generator.generateKey()
    }

    /** Encrypts small preference values with an Android Keystore-backed AES-GCM key. */
    fun encryptForStorage(value: String): String {
        if (value.isBlank()) return value
        return runCatching {
            val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getStorageKey(), GCMParameterSpec(128, iv))
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            "sec:" + Base64.encodeToString(iv + encrypted, Base64.NO_WRAP)
        }.getOrDefault(value)
    }

    /** Supports both newly encrypted values and legacy plaintext preferences. */
    fun decryptFromStorage(value: String?): String {
        if (value.isNullOrBlank() || !value.startsWith("sec:")) return value.orEmpty()
        return runCatching {
            val raw = Base64.decode(value.removePrefix("sec:"), Base64.NO_WRAP)
            val iv = raw.copyOfRange(0, 12)
            val encrypted = raw.copyOfRange(12, raw.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getStorageKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /**
     * Encrypts a stream URL or sensitive string using AES-128-CBC.
     */
    fun encryptUrl(plainText: String): String {
        if (plainText.isBlank()) return plainText
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, getSecretKey(), getIv())
            val encrypted = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            "enc:" + Base64.encodeToString(encrypted, Base64.NO_WRAP)
        } catch (e: Exception) {
            plainText
        }
    }

    /**
     * Decrypts an AES-128 encrypted stream URL or sensitive string.
     */
    fun decryptUrl(encryptedText: String): String {
        if (encryptedText.isBlank() || !encryptedText.startsWith("enc:")) return encryptedText
        return try {
            val raw = encryptedText.substringAfter("enc:")
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), getIv())
            val decodedBytes = Base64.decode(raw, Base64.NO_WRAP)
            String(cipher.doFinal(decodedBytes), Charsets.UTF_8)
        } catch (e: Exception) {
            encryptedText
        }
    }

    /**
     * Applies FLAG_SECURE window protection to an Activity to prevent screen recording,
     * screenshots, and HDMI capture sniffing.
     */
    fun applyWindowProtection(activity: Activity) {
        runCatching {
            activity.window.setFlags(
                WindowManager.LayoutParams.FLAG_SECURE,
                WindowManager.LayoutParams.FLAG_SECURE
            )
        }
    }

    /**
     * Validates that the active hardware device ID matches the bound subscription device ID.
     */
    fun isHardwareDeviceBound(context: Context, boundDeviceId: String): Boolean {
        if (boundDeviceId.isBlank()) return true
        val currentDeviceId = AppPreferences(context).getDeviceId()
        return currentDeviceId.equals(boundDeviceId.trim(), ignoreCase = true)
    }

    class RefererInterceptor : okhttp3.Interceptor {
        override fun intercept(chain: okhttp3.Interceptor.Chain): okhttp3.Response {
            val originalRequest = chain.request()
            val url = originalRequest.url.toString()

            val referer = when {
                url.contains("mangomolo.com") -> "https://www.mangomolo.com/"
                url.contains("itworkscdn.net") -> "https://www.itworkscdn.net/"
                url.contains("turknet.ercdn.net") -> "https://www.turknet.net/"
                url.contains("alkassdigital.net") -> "https://www.alkass.digital/"
                url.contains("hibridcdn.net") -> "https://www.hibridcdn.net/"
                url.contains("mgmlcdn.com") -> "https://www.omanpals.om/"
                url.contains("octivid.com") -> "https://www.alaraby.com/"
                url.contains("skynewsarabia.com") -> "https://www.skynewsarabia.com/"
                url.contains("alarabiya.net") -> "https://www.alarabiya.net/"
                url.contains("ksatv.sa") -> "https://www.ksatv.sa/"
                else -> "https://www.google.com/"
            }

            val newRequest = originalRequest.newBuilder()
                .header("Referer", referer)
                .header("Origin", referer.removeSuffix("/"))
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36")
                .build()

            return chain.proceed(newRequest)
        }
    }

    fun getUnsafeOkHttpClient(): OkHttpClient {
        return try {
            val trustAllCerts = arrayOf<javax.net.ssl.TrustManager>(object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                override fun checkServerTrusted(chain: Array<out java.security.cert.X509Certificate>?, authType: String?) {}
                override fun getAcceptedIssuers(): Array<java.security.cert.X509Certificate> = arrayOf()
            })
            val sslContext = javax.net.ssl.SSLContext.getInstance("TLS")
            sslContext.init(null, trustAllCerts, java.security.SecureRandom())
            OkHttpClient.Builder()
                .sslSocketFactory(sslContext.socketFactory, trustAllCerts[0] as javax.net.ssl.X509TrustManager)
                .hostnameVerifier { _, _ -> true }
                .addInterceptor(RefererInterceptor())
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()
        } catch (e: Exception) {
            OkHttpClient.Builder().addInterceptor(RefererInterceptor()).build()
        }
    }

}
