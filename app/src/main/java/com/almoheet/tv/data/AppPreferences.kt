package com.almoheet.tv.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import com.almoheet.tv.model.SubscriptionCode
import com.almoheet.tv.model.SubscriptionTier
import com.almoheet.tv.model.TierFeatures
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

class AppPreferences(private val appContext: Context) {

    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("almoheet_tv_prefs", Context.MODE_PRIVATE)

    init {
        val savedVersion = prefs.getInt(KEY_DB_VERSION, 1)
        if (savedVersion < CURRENT_DB_VERSION) {
            prefs.edit().remove(KEY_CACHED_GIST_JSON).putInt(KEY_DB_VERSION, CURRENT_DB_VERSION).apply()
        }

        // Anti-Clock-Rollback protection against system date tampering
        val now = System.currentTimeMillis()
        val lastTimestamp = prefs.getLong("key_last_app_timestamp", now)
        if (now < lastTimestamp - TimeUnit.HOURS.toMillis(2)) {
            prefs.edit().putLong(KEY_SUB_EXPIRY_MS, 0L).apply()
        }
        prefs.edit().putLong("key_last_app_timestamp", maxOf(now, lastTimestamp)).apply()
    }

    companion object {
        private const val KEY_DB_VERSION = "db_version_key"
        private const val CURRENT_DB_VERSION = 5
        private const val KEY_SUB_TYPE = "sub_type" // "NONE", "TRIAL", "VIP"
        private const val KEY_SUB_CODE = "sub_code"
        private const val KEY_SUB_PLAN_NAME = "sub_plan_name"
        private const val KEY_SUB_TIER = "sub_tier" // "NONE", "TRIAL", "BASIC", "GOLD", "ROYAL"
        private const val KEY_SUBSCRIBER_ID = "sub_subscriber_id"
        private const val KEY_SUB_EXPIRY_MS = "sub_expiry_ms"
        private const val KEY_TRIAL_USED = "trial_used"
        private const val KEY_REDEEMED_CODES_JSON = "redeemed_codes_history_json"
        private const val KEY_FAVORITES = "favorite_channel_ids"
        private const val KEY_LAST_CHANNEL_ID = "last_channel_id"
        private const val KEY_LAST_VOD_STREAM = "last_vod_stream_key"
        private const val KEY_LAST_VOD_UPDATED_AT = "last_vod_updated_at"
        private const val KEY_LAST_GIST_SYNC_AT = "last_gist_sync_at"
        private const val KEY_CACHED_GIST_JSON = "cached_gist_json"
        private const val KEY_CUSTOM_CITY = "custom_city_override"
        private const val KEY_DEVICE_ID_FALLBACK = "hardware_device_id_code"
        private const val KEY_LOCAL_CUSTOM_CHANNELS = "local_custom_channels_json"
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

        // User Settings Keys
        private const val KEY_VIDEO_RESIZE_MODE = "video_resize_mode" // 0=FIT, 3=FILL, 4=ZOOM
        private const val KEY_STREAM_QUALITY = "stream_quality" // "AUTO", "HIGH", "MEDIUM", "LOW"
        private const val KEY_BANNER_TIMEOUT_SEC = "banner_timeout_sec" // 0, 3, 5, 8
        private const val KEY_AUTO_PLAY_LAST_CHANNEL = "auto_play_last_channel"
        private const val KEY_TEMP_UNIT = "temp_unit" // "C" or "F"
        private const val KEY_TIME_FORMAT_24H = "time_format_24h" // false = 12h, true = 24h
        private const val KEY_HARDWARE_DECODING = "hardware_decoding_enabled"
        private const val KEY_BUFFER_MODE = "buffer_mode" // "FAST", "NORMAL", "STABLE"
        private const val KEY_PARENTAL_PIN = "parental_control_pin"

        // Developer-configured GitHub Gist URL (Pre-configured with ahmadhallak's Gist)
        private const val KEY_DEV_GIST_URL = "dev_gist_raw_url"
        private const val KEY_DEV_GITHUB_TOKEN = "dev_github_pat_token"
        private const val LEGACY_PLACEHOLDER_GIST_URL =
            "https://gist.githubusercontent.com/almoheet-tv/default/raw/almoheet_tv_db.json"

        const val DEFAULT_GIST_ID = "df278bb4a4820f5542b77933a75b0888"
        const val DEVELOPER_GIST_RAW_URL =
            "https://api.github.com/gists/df278bb4a4820f5542b77933a75b0888"
        const val DEVELOPER_GIST_CDN_FALLBACK_URL =
            "https://gist.githubusercontent.com/ahmadhallak/df278bb4a4820f5542b77933a75b0888/raw"
    }

    fun getDeveloperGistUrl(): String {
        val saved = prefs.getString(KEY_DEV_GIST_URL, null)?.trim()
        if (saved.isNullOrEmpty() || saved == LEGACY_PLACEHOLDER_GIST_URL) {
            return DEVELOPER_GIST_RAW_URL
        }
        return saved
    }

    fun setDeveloperGistUrl(url: String) {
        prefs.edit().putString(KEY_DEV_GIST_URL, url.trim()).apply()
    }

    fun getDeveloperGithubToken(): String {
        return SecurityUtils.decryptFromStorage(prefs.getString(KEY_DEV_GITHUB_TOKEN, ""))
    }

    fun setDeveloperGithubToken(token: String) {
        prefs.edit().putString(KEY_DEV_GITHUB_TOKEN, SecurityUtils.encryptForStorage(token.trim())).apply()
    }

    /**
     * Generates a permanent, unique, human-readable TV Device ID (e.g., "TV-8F4A-92C1")
     * tied to the Android TV hardware ANDROID_ID and board signature.
     */
    @SuppressLint("HardwareIds")
    fun getDeviceId(): String {
        val rawAndroidId = runCatching {
            Settings.Secure.getString(appContext.contentResolver, Settings.Secure.ANDROID_ID)
        }.getOrNull().orEmpty()

        val hardwareSeed = if (rawAndroidId.length >= 8 && rawAndroidId != "9774d56d682e549c") {
            "$rawAndroidId|${Build.MODEL}|${Build.BRAND}"
        } else {
            val savedFallback = SecurityUtils.decryptFromStorage(prefs.getString(KEY_DEVICE_ID_FALLBACK, null))
            if (!savedFallback.isNullOrBlank()) return savedFallback
            "${Build.BOARD}|${Build.MODEL}|${Build.DEVICE}|${System.currentTimeMillis()}"
        }

        val digest = MessageDigest.getInstance("SHA-256")
            .digest(hardwareSeed.toByteArray(Charsets.UTF_8))
        val hex = digest.take(4).joinToString("") { "%02X".format(it) }
        val formattedId = "TV-${hex.substring(0, 4)}-${hex.substring(4, 8)}"

        if (prefs.getString(KEY_DEVICE_ID_FALLBACK, null) == null) {
            prefs.edit().putString(KEY_DEVICE_ID_FALLBACK, SecurityUtils.encryptForStorage(formattedId)).apply()
        }
        return formattedId
    }

    /**
     * Computes a deterministic 6-character signature binding a legacy subscription code to a specific TV Device ID.
     * Matches the legacy generator in admin_gist_panel.html.
     */
    fun computeDeviceSignature(deviceId: String, durationDays: Int): String {
        val normalizedId = deviceId.trim().uppercase()
        val payload = "ALMOHEET-2026|$normalizedId|$durationDays"
        return fnv1aHex6(payload)
    }

    /**
     * Computes a deterministic 6-character signature for the v2 Smart Device-Bound Code:
     * MHT-<TIER_CHAR>-<DAYS>-<NONCE4>-<SIG6>
     */
    fun computeSmartSignature(
        deviceId: String,
        tierShortCode: String,
        durationDays: Int,
        nonce: String
    ): String {
        val normalizedId = deviceId.trim().uppercase()
        val normalizedTier = tierShortCode.trim().uppercase()
        val normalizedNonce = nonce.trim().uppercase()
        val payload = "ALMOHEET-2026|$normalizedId|$normalizedTier|$durationDays|$normalizedNonce"
        return fnv1aHex6(payload)
    }

    private fun fnv1aHex6(payload: String): String {
        var hash = 0x811c9dc5L
        for (ch in payload) {
            hash = hash xor ch.code.toLong()
            hash = (hash * 0x01000193L) and 0xFFFFFFFFL
        }
        return "%06X".format(hash and 0xFFFFFFL)
    }

    private fun randomCodeSegment(length: Int): String {
        val rng = SecureRandom()
        return buildString(length) {
            repeat(length) {
                append(CODE_ALPHABET[rng.nextInt(CODE_ALPHABET.length)])
            }
        }
    }

    /**
     * Generates a unique, non-repeating Smart Device-Bound Code for a specific TV Device ID and tier.
     */
    fun generateSmartDeviceCode(
        deviceId: String,
        tier: SubscriptionTier,
        durationDays: Int = tier.defaultDays,
        existingCodes: Set<String> = emptySet()
    ): String {
        val normalizedExisting = existingCodes.map { it.trim().uppercase() }.toSet()
        repeat(32) {
            val nonce = randomCodeSegment(4)
            val sig = computeSmartSignature(deviceId, tier.shortCode, durationDays, nonce)
            val candidate = "MHT-${tier.shortCode}-$durationDays-$nonce-$sig"
            if (candidate !in normalizedExisting) return candidate
        }
        val fallbackNonce = randomCodeSegment(4)
        val sig = computeSmartSignature(deviceId, tier.shortCode, durationDays, fallbackNonce)
        return "MHT-${tier.shortCode}-$durationDays-$fallbackNonce-$sig"
    }

    /**
     * Generates a unique Cloud/Gist subscription code guaranteed not to collide with existingCodes.
     */
    fun generateUniqueCloudCode(
        tier: SubscriptionTier,
        existingCodes: Set<String>
    ): String {
        val normalizedExisting = existingCodes.map { it.trim().uppercase() }.toSet()
        repeat(64) {
            val part1 = randomCodeSegment(4)
            val part2 = randomCodeSegment(4)
            val candidate = "MHT${tier.shortCode}-$part1-$part2"
            if (candidate !in normalizedExisting) return candidate
        }
        return "MHT${tier.shortCode}-${randomCodeSegment(5)}-${randomCodeSegment(4)}"
    }

    /**
     * Verifies if an entered code is a Smart Device-Bound Code:
     * - v2 format: MHT-<TIER_CHAR>-<DAYS>-<NONCE4>-<SIG6> (e.g., MHT-R-365-7K9P-A1B2C3)
     * - v1 legacy format: MHT-<DAYS>-<SIG6> (e.g., MHT-365-A1B2C3)
     * Returns Pair(SubscriptionCode?, isWrongDevice: Boolean)
     */
    fun verifySmartDeviceCode(inputCode: String): Pair<SubscriptionCode?, Boolean> {
        val normalized = inputCode.trim().uppercase()
        if (!normalized.startsWith("MHT-")) return Pair(null, false)
        val parts = normalized.split("-")
        val myDeviceId = getDeviceId()

        if (parts.size == 5) {
            val tierChar = parts[1]
            val days = parts[2].toIntOrNull() ?: return Pair(null, false)
            val nonce = parts[3]
            val enteredSig = parts[4]
            if (nonce.length < 3 || enteredSig.length != 6) return Pair(null, false)
            val tier = SubscriptionTier.fromIdOrDays(tierChar, days)
            val expectedSig = computeSmartSignature(myDeviceId, tier.shortCode, days, nonce)
            return if (enteredSig == expectedSig) {
                Pair(
                    SubscriptionCode(
                        code = normalized,
                        planName = "${tier.arabicName} ($days يوم - جهاز محمي)",
                        durationDays = days,
                        boundDeviceId = myDeviceId,
                        tier = tier.id,
                        subscriberId = computeSubscriberId(normalized, myDeviceId),
                        maxDevices = 1,
                        isActive = true
                    ),
                    false
                )
            } else {
                Pair(null, true)
            }
        }

        if (parts.size == 3) {
            val days = parts[1].toIntOrNull() ?: return Pair(null, false)
            val enteredSig = parts[2]
            val expectedSig = computeDeviceSignature(myDeviceId, days)
            return if (enteredSig == expectedSig) {
                val tier = SubscriptionTier.fromIdOrDays(null, days)
                val planLabel = when (days) {
                    365 -> "باقة المحيط الملكية VIP (سنة - جهاز محمي)"
                    180 -> "باقة النخبة الذهبية (6 أشهر - جهاز محمي)"
                    30 -> "الباقة الأساسية الشهرية (جهاز محمي)"
                    else -> "${tier.arabicName} ($days يوم - جهاز محمي)"
                }
                Pair(
                    SubscriptionCode(
                        code = normalized,
                        planName = planLabel,
                        durationDays = days,
                        boundDeviceId = myDeviceId,
                        tier = tier.id,
                        subscriberId = computeSubscriberId(normalized, myDeviceId),
                        maxDevices = 1,
                        isActive = true
                    ),
                    false
                )
            } else {
                Pair(null, true)
            }
        }

        return Pair(null, false)
    }

    fun computeSubscriberId(code: String, deviceId: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("${code.trim().uppercase()}|${deviceId.trim().uppercase()}".toByteArray(Charsets.UTF_8))
        val hex = digest.take(3).joinToString("") { "%02X".format(it) }
        return "SUB-$hex"
    }

    private fun getRedeemedCodesMap(): JSONObject {
        val raw = SecurityUtils.decryptFromStorage(prefs.getString(KEY_REDEEMED_CODES_JSON, null))
        if (raw.isBlank()) return JSONObject()
        return runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
    }

    private fun saveRedeemedCodesMap(map: JSONObject) {
        prefs.edit().putString(KEY_REDEEMED_CODES_JSON, SecurityUtils.encryptForStorage(map.toString())).apply()
    }

    fun isHardwareDecodingEnabled(): Boolean = prefs.getBoolean(KEY_HARDWARE_DECODING, true)
    fun setHardwareDecodingEnabled(enabled: Boolean) = prefs.edit().putBoolean(KEY_HARDWARE_DECODING, enabled).apply()

    fun getBufferMode(): String = prefs.getString(KEY_BUFFER_MODE, "FAST") ?: "FAST"
    fun setBufferMode(mode: String) = prefs.edit().putString(KEY_BUFFER_MODE, mode).apply()

    fun getParentalPin(): String = SecurityUtils.decryptFromStorage(prefs.getString(KEY_PARENTAL_PIN, ""))
    fun setParentalPin(pin: String) = prefs.edit().putString(KEY_PARENTAL_PIN, SecurityUtils.encryptForStorage(pin.trim())).apply()

    fun isCodeAlreadyExpiredLocally(code: String): Boolean {
        val normalized = code.trim().uppercase()
        if (normalized.isEmpty()) return false
        val entry = getRedeemedCodesMap().optJSONObject(normalized) ?: return false
        val expiryMs = entry.optLong("expiresAtMs", 0L)
        return expiryMs > 0L && expiryMs <= System.currentTimeMillis()
    }

    fun isSubscriptionActive(): Boolean {
        val expiry = prefs.getLong(KEY_SUB_EXPIRY_MS, 0L)
        return expiry > System.currentTimeMillis()
    }

    fun getSubscriptionType(): String = prefs.getString(KEY_SUB_TYPE, "NONE") ?: "NONE"

    fun getSubscriptionCode(): String = SecurityUtils.decryptFromStorage(prefs.getString(KEY_SUB_CODE, ""))

    fun getMaskedSubscriptionCode(): String {
        val raw = getSubscriptionCode().trim()
        if (raw.isEmpty()) return "غير مفعل"
        if (raw == "TRIAL-3DAYS") return "TRIAL-3D"
        val parts = raw.split("-")
        if (parts.size >= 3) {
            return "${parts.first()}-****-${parts.last()}"
        }
        return if (raw.length <= 6) "****${raw.takeLast(2)}"
        else "${raw.take(3)}****${raw.takeLast(4)}"
    }

    fun getSubscriberId(): String = SecurityUtils.decryptFromStorage(prefs.getString(KEY_SUBSCRIBER_ID, ""))

    fun getSubscriptionPlanName(): String =
        prefs.getString(KEY_SUB_PLAN_NAME, "غير مشترك") ?: "غير مشترك"

    fun getCurrentTier(): SubscriptionTier {
        if (getSubscriptionType() == "TRIAL") return SubscriptionTier.TRIAL
        val savedTier = prefs.getString(KEY_SUB_TIER, null)
        return SubscriptionTier.fromIdOrDays(savedTier, 30, getSubscriptionPlanName())
    }

    fun getTierFeatures(): TierFeatures = getCurrentTier().features

    fun getExpiryTimeMillis(): Long = prefs.getLong(KEY_SUB_EXPIRY_MS, 0L)

    fun hasUsedFreeTrial(): Boolean = prefs.getBoolean(KEY_TRIAL_USED, false)

    fun activateFreeTrial(): Boolean {
        val threeDaysMillis = TimeUnit.DAYS.toMillis(3)
        val expiry = System.currentTimeMillis() + threeDaysMillis
        prefs.edit()
            .putString(KEY_SUB_TYPE, "TRIAL")
            .putString(KEY_SUB_CODE, SecurityUtils.encryptForStorage("TRIAL-3DAYS"))
            .putString(KEY_SUB_PLAN_NAME, SubscriptionTier.TRIAL.arabicName + " (3 أيام)")
            .putString(KEY_SUB_TIER, SubscriptionTier.TRIAL.id)
            .putString(KEY_SUBSCRIBER_ID, SecurityUtils.encryptForStorage("TRIAL-${getDeviceId().takeLast(4)}"))
            .putLong(KEY_SUB_EXPIRY_MS, expiry)
            .putBoolean(KEY_TRIAL_USED, true)
            .apply()
        return true
    }

    fun activateSubscriptionCode(sub: SubscriptionCode) {
        val now = System.currentTimeMillis()
        val normalizedCode = sub.code.trim().uppercase()
        val tier = sub.resolvedTier()
        val redeemedMap = getRedeemedCodesMap()
        val existingEntry = redeemedMap.optJSONObject(normalizedCode)

        val activatedAtMs = when {
            sub.activatedAtMs > 0L -> sub.activatedAtMs
            existingEntry != null && existingEntry.optLong("activatedAtMs", 0L) > 0L ->
                existingEntry.optLong("activatedAtMs")
            else -> now
        }

        val computedDefaultExpiry = activatedAtMs + TimeUnit.DAYS.toMillis(sub.durationDays.toLong())
        val expiry = when {
            sub.expiresAtMs > 0L && existingEntry != null && existingEntry.optLong("expiresAtMs", 0L) > 0L ->
                minOf(sub.expiresAtMs, existingEntry.optLong("expiresAtMs"))
            sub.expiresAtMs > 0L -> sub.expiresAtMs
            existingEntry != null && existingEntry.optLong("expiresAtMs", 0L) > 0L ->
                existingEntry.optLong("expiresAtMs")
            else -> computedDefaultExpiry
        }

        val newEntry = JSONObject().apply {
            put("activatedAtMs", activatedAtMs)
            put("expiresAtMs", expiry)
            put("deviceId", getDeviceId())
            put("tier", tier.id)
        }
        redeemedMap.put(normalizedCode, newEntry)
        saveRedeemedCodesMap(redeemedMap)

        val subscriberId = sub.subscriberId.ifBlank { computeSubscriberId(normalizedCode, getDeviceId()) }
        prefs.edit()
            .putString(KEY_SUB_TYPE, "VIP")
            .putString(KEY_SUB_CODE, SecurityUtils.encryptForStorage(normalizedCode))
            .putString(KEY_SUB_PLAN_NAME, sub.planName.ifBlank { tier.arabicName })
            .putString(KEY_SUB_TIER, tier.id)
            .putString(KEY_SUBSCRIBER_ID, SecurityUtils.encryptForStorage(subscriberId))
            .putLong(KEY_SUB_EXPIRY_MS, expiry)
            .apply()
    }

    fun logoutSubscription() {
        prefs.edit()
            .putString(KEY_SUB_TYPE, "NONE")
            .putString(KEY_SUB_CODE, "")
            .putString(KEY_SUB_PLAN_NAME, "غير مشترك")
            .putString(KEY_SUB_TIER, "NONE")
            .putString(KEY_SUBSCRIBER_ID, "")
            .putLong(KEY_SUB_EXPIRY_MS, 0L)
            .apply()
    }

    fun getFormattedExpiryDate(): String {
        val expiry = getExpiryTimeMillis()
        if (expiry <= 0L) return "غير مفعل"
        val sdf = SimpleDateFormat("yyyy/MM/dd - hh:mm a", Locale.forLanguageTag("ar"))
        return sdf.format(Date(expiry))
    }

    private fun getSubscriberScopeKey(): String {
        val subId = getSubscriberId().trim()
        if (subId.isNotEmpty()) return subId
        val code = getSubscriptionCode().trim()
        if (code.isEmpty()) return "guest"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(code.uppercase().toByteArray(Charsets.UTF_8))
        return digest.take(4).joinToString("") { "%02X".format(it) }
    }

    // Per-Subscriber Isolated Favorites Management
    private fun favoritesKey(): String = "${KEY_FAVORITES}_${getSubscriberScopeKey()}"

    fun getFavoriteChannelIds(): Set<String> {
        val scoped = prefs.getStringSet(favoritesKey(), null)
        if (scoped != null) return scoped.toSet()
        // One-time fallback to legacy global favorites only if scoped doesn't exist yet
        return prefs.getStringSet(KEY_FAVORITES, emptySet())?.toSet() ?: emptySet()
    }

    fun isFavorite(channelId: String): Boolean {
        return getFavoriteChannelIds().contains(channelId)
    }

    fun canAddFavorite(): Boolean {
        return getFavoriteChannelIds().size < getTierFeatures().maxFavorites
    }

    fun toggleFavorite(channelId: String): Boolean {
        val current = getFavoriteChannelIds().toMutableSet()
        val added = if (current.contains(channelId)) {
            current.remove(channelId)
            false
        } else {
            if (current.size >= getTierFeatures().maxFavorites) {
                return false
            }
            current.add(channelId)
            true
        }
        prefs.edit().putStringSet(favoritesKey(), current).apply()
        return added
    }

    fun clearAllFavorites() {
        prefs.edit().putStringSet(favoritesKey(), emptySet()).apply()
    }

    // Per-Subscriber Isolated Last Played Channel
    private fun lastChannelKey(): String = "${KEY_LAST_CHANNEL_ID}_${getSubscriberScopeKey()}"

    fun getLastChannelId(): String? =
        prefs.getString(lastChannelKey(), null) ?: prefs.getString(KEY_LAST_CHANNEL_ID, null)

    fun setLastChannelId(channelId: String) {
        prefs.edit().putString(lastChannelKey(), channelId).apply()
    }

    // Cached Gist JSON (internal background cache)
    fun getCachedGistJson(): String? =
        SecurityUtils.decryptFromStorage(prefs.getString(KEY_CACHED_GIST_JSON, null)).ifBlank { null }

    fun setCachedGistJson(json: String) {
        prefs.edit().putString(KEY_CACHED_GIST_JSON, SecurityUtils.encryptForStorage(json)).apply()
    }

    fun getLastGistSyncAt(): Long = prefs.getLong(KEY_LAST_GIST_SYNC_AT, 0L)

    fun setLastGistSyncAt(timestampMs: Long) {
        prefs.edit().putLong(KEY_LAST_GIST_SYNC_AT, timestampMs).apply()
    }

    fun getLocalCustomChannelsJson(): String? =
        SecurityUtils.decryptFromStorage(prefs.getString(KEY_LOCAL_CUSTOM_CHANNELS, null)).ifBlank { null }

    fun setLocalCustomChannelsJson(json: String?) {
        prefs.edit().putString(KEY_LOCAL_CUSTOM_CHANNELS, json?.let { SecurityUtils.encryptForStorage(it) }).apply()
    }

    // Weather & City
    fun getCustomCity(): String = prefs.getString(KEY_CUSTOM_CITY, "") ?: ""

    fun setCustomCity(city: String) {
        prefs.edit().putString(KEY_CUSTOM_CITY, city.trim()).apply()
    }

    // User Player & Display Settings
    fun getVideoResizeMode(): Int = prefs.getInt(KEY_VIDEO_RESIZE_MODE, 0) // 0=FIT, 3=FILL, 4=ZOOM

    fun setVideoResizeMode(mode: Int) {
        prefs.edit().putInt(KEY_VIDEO_RESIZE_MODE, mode).apply()
    }

    fun getVideoResizeModeLabel(): String {
        return when (getVideoResizeMode()) {
            3 -> "ملء الشاشة الكامل (Stretch)"
            4 -> "تكبير سينمائي (Zoom)"
            else -> "أصلي متناسق (Fit)"
        }
    }

    fun getStreamQuality(): String = prefs.getString(KEY_STREAM_QUALITY, "AUTO") ?: "AUTO"

    fun getEffectiveStreamQuality(): String {
        val requested = getStreamQuality()
        val maxAllowed = getTierFeatures().maxQuality
        return when (maxAllowed) {
            "MEDIUM" -> if (requested == "LOW") "LOW" else "MEDIUM"
            "HIGH" -> if (requested == "AUTO") "HIGH" else requested
            else -> requested
        }
    }

    fun setStreamQuality(quality: String) {
        prefs.edit().putString(KEY_STREAM_QUALITY, quality).apply()
    }

    fun getStreamQualityLabel(): String {
        return when (getEffectiveStreamQuality()) {
            "HIGH" -> "فائقة (FHD 1080p)"
            "MEDIUM" -> "متوسطة (HD 720p)"
            "LOW" -> "توفير البيانات (SD 480p)"
            else -> "تلقائي حسب سرعة الإنترنت"
        }
    }

    fun getBannerTimeoutSeconds(): Int = prefs.getInt(KEY_BANNER_TIMEOUT_SEC, 4)

    fun setBannerTimeoutSeconds(seconds: Int) {
        prefs.edit().putInt(KEY_BANNER_TIMEOUT_SEC, seconds).apply()
    }

    fun getBannerTimeoutLabel(): String {
        val sec = getBannerTimeoutSeconds()
        return if (sec <= 0) "مخفي دائماً" else "$sec ثوانٍ"
    }

    fun isAutoPlayLastChannel(): Boolean = prefs.getBoolean(KEY_AUTO_PLAY_LAST_CHANNEL, false)

    fun setAutoPlayLastChannel(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_PLAY_LAST_CHANNEL, enabled).apply()
    }

    fun getTempUnit(): String = prefs.getString(KEY_TEMP_UNIT, "C") ?: "C"

    fun setTempUnit(unit: String) {
        prefs.edit().putString(KEY_TEMP_UNIT, unit).apply()
    }

    fun is24HourFormat(): Boolean = prefs.getBoolean(KEY_TIME_FORMAT_24H, false)

    fun set24HourFormat(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_TIME_FORMAT_24H, enabled).apply()
    }

    // Per-Subscriber Isolated VOD Resume Watching Progress
    private fun vodPrefix(): String = "vod_${getSubscriberScopeKey()}_"

    fun saveVodProgress(streamKey: String, episodeIndex: Int, positionMs: Long, durationMs: Long = 0L) {
        if (streamKey.isBlank()) return
        val hash = streamKey.trim().hashCode().toString()
        val p = vodPrefix()
        val editor = prefs.edit()
            .putInt("${p}ep_$hash", episodeIndex.coerceAtLeast(0))
            .putLong("${p}pos_$hash", positionMs.coerceAtLeast(0L))
        if (durationMs > 0L) {
            editor.putLong("${p}dur_$hash", durationMs)
        }
        editor
            .putString("${KEY_LAST_VOD_STREAM}_${getSubscriberScopeKey()}", streamKey.trim())
            .putLong("${KEY_LAST_VOD_UPDATED_AT}_${getSubscriberScopeKey()}", System.currentTimeMillis())
        editor.apply()
    }

    fun getLastVodStreamKey(): String =
        prefs.getString("${KEY_LAST_VOD_STREAM}_${getSubscriberScopeKey()}", "").orEmpty()

    fun getLastVodUpdatedAt(): Long =
        prefs.getLong("${KEY_LAST_VOD_UPDATED_AT}_${getSubscriberScopeKey()}", 0L)

    fun getVodProgress(streamKey: String): Pair<Int, Long> {
        if (streamKey.isBlank()) return Pair(0, 0L)
        val hash = streamKey.trim().hashCode().toString()
        val p = vodPrefix()
        val ep = prefs.getInt("${p}ep_$hash", 0).coerceAtLeast(0)
        val pos = prefs.getLong("${p}pos_$hash", 0L).coerceAtLeast(0L)
        return Pair(ep, pos)
    }

    fun getVodDurationMs(streamKey: String): Long {
        if (streamKey.isBlank()) return 0L
        val hash = streamKey.trim().hashCode().toString()
        val p = vodPrefix()
        return prefs.getLong("${p}dur_$hash", 0L).coerceAtLeast(0L)
    }

    fun getLastCategoryId(): String =
        prefs.getString("last_live_category_id_${getSubscriberScopeKey()}", "all") ?: "all"

    fun setLastCategoryId(categoryId: String) {
        prefs.edit().putString("last_live_category_id_${getSubscriberScopeKey()}", categoryId).apply()
    }

    fun hasVodProgress(streamKey: String): Boolean {
        val (ep, pos) = getVodProgress(streamKey)
        return ep > 0 || pos > 0L
    }

    fun clearAllVodProgress() {
        val p = vodPrefix()
        val editor = prefs.edit()
        for (key in prefs.all.keys) {
            if (key.startsWith(p) || key.startsWith("vod_ep_") || key.startsWith("vod_pos_")) {
                editor.remove(key)
            }
        }
        editor.apply()
    }

    fun clearCurrentSubscriberPrivateData() {
        clearAllFavorites()
        clearAllVodProgress()
        val scope = getSubscriberScopeKey()
        prefs.edit()
            .remove("${KEY_LAST_CHANNEL_ID}_$scope")
            .remove("last_live_category_id_$scope")
            .remove("${KEY_LAST_VOD_STREAM}_$scope")
            .remove("${KEY_LAST_VOD_UPDATED_AT}_$scope")
            .apply()
    }
}
