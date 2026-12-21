package com.almoheet.tv.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.almoheet.tv.BuildConfig
import com.almoheet.tv.model.Channel
import com.almoheet.tv.model.ChannelCategory
import com.almoheet.tv.model.DeveloperInfo
import com.almoheet.tv.model.GistDatabasePayload
import com.almoheet.tv.model.MediaItem
import com.almoheet.tv.model.SubscriptionCode
import okhttp3.CacheControl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

object GistRepository {

    private const val SYNC_COOLDOWN_MS = 30_000L

    private val executor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    private val tlsSpec = okhttp3.ConnectionSpec.Builder(okhttp3.ConnectionSpec.MODERN_TLS)
        .tlsVersions(okhttp3.TlsVersion.TLS_1_2, okhttp3.TlsVersion.TLS_1_3)
        .build()

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .connectionSpecs(listOf(tlsSpec, okhttp3.ConnectionSpec.COMPATIBLE_TLS))
        .build()

    @Volatile
    private var cachedPayload: GistDatabasePayload? = null

    fun getPayload(context: Context): GistDatabasePayload {
        cachedPayload?.let { return it }

        val prefs = AppPreferences(context)
        val cachedJson = prefs.getCachedGistJson()
        if (!cachedJson.isNullOrBlank()) {
            val cachedParsed = runCatching { parsePayloadJson(cachedJson) }.getOrNull()
            if (cachedParsed != null) {
                val finalPayload = mergeWithLocalCustomChannels(context, cachedParsed)
                cachedPayload = finalPayload
                return finalPayload
            }
        }

        val assetPayload = runCatching {
            parsePayloadJson(readDefaultAssetJson(context))
        }.getOrNull()

        val fallback = mergeWithLocalCustomChannels(context, assetPayload ?: parsePayloadJson(readDefaultAssetJson(context)))
        cachedPayload = fallback
        return fallback
    }

    /**
     * Syncs the database from the developer's GitHub Gist (bypasses CDN cache using GitHub API
     * and Cache-Control: no-cache so newly added channels appear immediately).
     */
    fun syncFromGist(
        context: Context,
        customUrl: String? = null,
        forceNetwork: Boolean = false,
        onComplete: (GistDatabasePayload) -> Unit
    ) {
        syncFromGistWithStatus(context, customUrl, forceNetwork = forceNetwork) { _, _, payload ->
            onComplete(payload)
        }
    }

    fun syncFromGistWithStatus(
        context: Context,
        customUrl: String? = null,
        forceNetwork: Boolean = false,
        onComplete: (Boolean, String, GistDatabasePayload) -> Unit
    ) {
        val prefs = AppPreferences(context)
        val rawInput = (customUrl ?: prefs.getDeveloperGistUrl()).trim()

        val now = System.currentTimeMillis()
        val cached = cachedPayload
        if (!forceNetwork && cached != null && now - prefs.getLastGistSyncAt() < SYNC_COOLDOWN_MS) {
            mainHandler.post {
                onComplete(true, "تم استخدام النسخة المخزنة مؤقتاً لتقليل استهلاك الشبكة.", cached)
            }
            return
        }

        executor.execute {
            if (rawInput.isEmpty()) {
                val localPayload = getPayload(context)
                mainHandler.post {
                    onComplete(
                        false,
                        "لم يتم تحديد رابط Gist.",
                        localPayload
                    )
                }
                return@execute
            }

            val token = sanitizeToken(prefs.getDeveloperGithubToken())
            val primaryJson = fetchGistBody(rawInput, token)

            if (primaryJson.isNullOrBlank()) {
                val fallbackPayload = getPayload(context)
                mainHandler.post {
                    onComplete(
                        false,
                        "تعذر جلب البيانات من رابط Gist.",
                        fallbackPayload
                    )
                }
                return@execute
            }

            val primaryParsed = runCatching { parsePayloadJson(primaryJson) }.getOrNull() ?: getPayload(context)

            val finalPayload = mergeWithLocalCustomChannels(context, primaryParsed)
            prefs.setCachedGistJson(serializePayloadToJson(finalPayload))
            prefs.setLastGistSyncAt(System.currentTimeMillis())
            cachedPayload = finalPayload

            mainHandler.post {
                onComplete(
                    true,
                    "تم تحديث البيانات من Gist بنجاح (${finalPayload.channels.size} قناة)",
                    finalPayload
                )
            }
        }
    }

    private fun fetchGistBody(rawInput: String, token: String): String? {
        val candidateUrls = buildCandidateUrls(rawInput)
        for (url in candidateUrls) {
            try {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .cacheControl(CacheControl.FORCE_NETWORK)
                    .header("Cache-Control", "no-cache, no-store, must-revalidate")
                    .header("Pragma", "no-cache")
                    .header("Accept", "application/json")

                if (token.isNotEmpty() && url.contains("api.github.com")) {
                    reqBuilder.header("Authorization", "Bearer $token")
                }

                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    if (response.code == 401 && token.isNotEmpty() && url.contains("api.github.com")) {
                        val unauthReq = Request.Builder()
                            .url(url)
                            .cacheControl(CacheControl.FORCE_NETWORK)
                            .header("Cache-Control", "no-cache, no-store, must-revalidate")
                            .header("Pragma", "no-cache")
                            .header("Accept", "application/json")
                            .build()
                        httpClient.newCall(unauthReq).execute().use { retryResp ->
                            if (retryResp.isSuccessful) {
                                val bodyStr = retryResp.body?.string() ?: ""
                                return extractJsonFromGistResponse(bodyStr)
                            }
                        }
                    }
                    if (response.isSuccessful) {
                        val bodyStr = response.body?.string() ?: ""
                        return extractJsonFromGistResponse(bodyStr)
                    }
                }
            } catch (_: Exception) {}
        }
        return null
    }

    private fun mergeGistPayloads(primary: GistDatabasePayload, secondary: GistDatabasePayload): GistDatabasePayload {
        val mergedCategories = (primary.categories + secondary.categories).distinctBy { it.id }

        val primaryNumbers = primary.channels.map { it.number }.toSet()
        val primaryIds = primary.channels.map { it.id }.toSet()
        var maxNum = (primary.channels.maxOfOrNull { it.number } ?: 190).coerceAtLeast(190)

        val mergedChannels = primary.channels.toMutableList()
        for (ch in secondary.channels) {
            if (ch.id in primaryIds) continue
            val num = if (ch.number in primaryNumbers || ch.number <= 0) {
                maxNum++
                maxNum
            } else {
                ch.number
            }
            mergedChannels.add(ch.copy(number = num))
        }

        val mergedSubs = (primary.subscriptionCodes + secondary.subscriptionCodes)
            .distinctBy { it.code.trim().uppercase() }
        val mergedMedia = (primary.mediaItems + secondary.mediaItems).distinctBy { it.id }

        return primary.copy(
            categories = mergedCategories,
            channels = mergedChannels.sortedBy { it.number },
            subscriptionCodes = mergedSubs,
            mediaItems = mergedMedia
        )
    }

    /**
     * Builds candidate URLs so whether the developer enters:
     * - A bare Gist ID: "df278bb4a4820f5542b77933a75b0888"
     * - An embed script tag: <script src="https://gist.github.com/ahmadhallak/df278bb4a4820f5542b77933a75b0888.js"></script>
     * - A browser Gist URL: "https://gist.github.com/ahmadhallak/df278bb4a4820f5542b77933a75b0888"
     * - A Raw Gist URL: "https://gist.githubusercontent.com/ahmadhallak/df278bb4a4820f5542b77933a75b0888/raw/..."
     * It first queries the un-cached GitHub API endpoint (`https://api.github.com/gists/{id}?t=...`)
     * so changes appear immediately, with automatic fallback to the Raw URL.
     */
    private fun buildCandidateUrls(rawInput: String): List<String> {
        val urls = mutableListOf<String>()
        val timestamp = System.currentTimeMillis()
        val gistId = extractGistId(rawInput) ?: AppPreferences.DEFAULT_GIST_ID

        // 1. Primary: GitHub REST API endpoint (Always instant, never stale-cached by Fastly CDN)
        urls.add("https://api.github.com/gists/$gistId?t=$timestamp")

        // 2. Secondary: gist.github.com/raw redirects (302) to the exact latest commit SHA (Zero rate limit & zero stale cache)
        urls.add("https://gist.github.com/ahmadhallak/$gistId/raw?t=$timestamp")
        urls.add("https://gist.githubusercontent.com/ahmadhallak/$gistId/raw?t=$timestamp")

        // 3. Custom direct URL if the developer entered another HTTP JSON endpoint
        if ((rawInput.startsWith("http://") || rawInput.startsWith("https://")) && !rawInput.endsWith(".js")) {
            val separator = if (rawInput.contains("?")) "&" else "?"
            if (!rawInput.contains("gist.github.com/") || rawInput.contains("/raw")) {
                urls.add("${rawInput}${separator}t=$timestamp")
            } else {
                urls.add("${rawInput.trimEnd('/')}/raw?t=$timestamp")
            }
        }

        return urls.distinct()
    }

    private fun mergeWithLocalCustomChannels(context: Context, remotePayload: GistDatabasePayload): GistDatabasePayload {
        val prefs = AppPreferences(context)

        // Collect channels from local custom channels added dynamically by the user
        val customChannels = runCatching {
            val customJsonStr = prefs.getLocalCustomChannelsJson() ?: "[]"
            val arr = JSONArray(customJsonStr)
            val list = mutableListOf<Channel>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Channel(
                        id = o.optString("id"),
                        number = o.optInt("number"),
                        name = o.optString("name"),
                        categoryId = o.optString("categoryId", "general"),
                        logoUrl = o.optString("logoUrl"),
                        streamUrl = o.optString("streamUrl"),
                        quality = o.optString("quality", "FHD 1080p"),
                        currentProgram = o.optString("currentProgram", "بث مباشر")
                    )
                )
            }
            list
        }.getOrNull().orEmpty()

        if (customChannels.isEmpty()) {
            return remotePayload
        }

        val existingIds = remotePayload.channels.map { it.id }.toSet()
        val existingNums = remotePayload.channels.map { it.number }.toSet()
        val missingToAdd = customChannels.filter { it.id !in existingIds && it.number !in existingNums }

        val mergedChannels = if (missingToAdd.isEmpty()) {
            remotePayload.channels
        } else {
            (remotePayload.channels + missingToAdd).sortedBy { it.number }
        }

        return remotePayload.copy(channels = mergedChannels)
    }

    private fun sanitizeToken(raw: String): String {
        return raw
            .replace(Regex("[\u200B-\u200F\u202A-\u202E\u2060-\u206F\uFEFF]"), "")
            .replace(Regex("^(Bearer|token)\\s+", RegexOption.IGNORE_CASE), "")
            .replace(Regex("['\"\\s]+"), "")
            .trim()
    }

    fun uploadDatabaseToGist(
        context: Context,
        githubToken: String,
        existingGistIdOrUrl: String,
        onResult: (Boolean, String, String?) -> Unit
    ) {
        executor.execute {
            val payload = getPayload(context)
            val rawJsonContent = serializePayloadToJson(payload)
            val cleanedToken = sanitizeToken(githubToken)

            if (cleanedToken.isBlank()) {
                mainHandler.post {
                    onResult(
                        false,
                        "يرجى إدخال رمز GitHub Personal Access Token (بصلاحية gist) لرفع البيانات مباشرة.",
                        rawJsonContent
                    )
                }
                return@execute
            }

            try {
                val gistId = extractGistId(existingGistIdOrUrl) ?: AppPreferences.DEFAULT_GIST_ID
                var targetFileName = "almoheet_tv_db.json"

                // Check existing filename in the Gist so we update the same file even if named differently
                if (gistId.isNotEmpty()) {
                    runCatching {
                        val checkReq = Request.Builder()
                            .url("https://api.github.com/gists/$gistId")
                            .header("Accept", "application/vnd.github+json")
                            .build()
                        httpClient.newCall(checkReq).execute().use { checkResp ->
                            if (checkResp.isSuccessful) {
                                val checkJson = JSONObject(checkResp.body?.string() ?: "{}")
                                val existingFiles = checkJson.optJSONObject("files")
                                val firstKey = existingFiles?.keys()?.takeIf { it.hasNext() }?.next()
                                if (!firstKey.isNullOrBlank()) {
                                    targetFileName = firstKey
                                }
                            }
                        }
                    }
                }

                val filesObj = JSONObject().apply {
                    put(targetFileName, JSONObject().apply {
                        put("content", rawJsonContent)
                    })
                }
                val requestJson = JSONObject().apply {
                    put("description", "AL MOHEET TV - Channels & Subscriptions Database")
                    put("public", true)
                    put("files", filesObj)
                }

                val apiUrl = if (gistId.isNotEmpty()) {
                    "https://api.github.com/gists/$gistId"
                } else {
                    "https://api.github.com/gists"
                }

                val mediaType = "application/json; charset=utf-8".toMediaType()
                val body = requestJson.toString().toRequestBody(mediaType)

                fun buildUploadRequest(authScheme: String): Request {
                    val reqBuilder = Request.Builder()
                        .url(apiUrl)
                        .header("Authorization", "$authScheme $cleanedToken")
                        .header("Accept", "application/vnd.github+json")
                        .header("X-GitHub-Api-Version", "2022-11-28")
                    return if (gistId.isNotEmpty()) {
                        reqBuilder.patch(body).build()
                    } else {
                        reqBuilder.post(body).build()
                    }
                }

                var finalCode = 0
                var respStr = ""
                var isSuccess = false

                httpClient.newCall(buildUploadRequest("Bearer")).execute().use { response ->
                    finalCode = response.code
                    isSuccess = response.isSuccessful
                    respStr = response.body?.string() ?: ""
                }

                if (finalCode == 401) {
                    httpClient.newCall(buildUploadRequest("token")).execute().use { retryResp ->
                        finalCode = retryResp.code
                        isSuccess = retryResp.isSuccessful
                        respStr = retryResp.body?.string() ?: ""
                    }
                }

                if (isSuccess) {
                    val respJson = JSONObject(respStr)
                    val createdGistId = respJson.optString("id", gistId)
                    val apiGistUrl = if (createdGistId.isNotEmpty()) {
                        "https://api.github.com/gists/$createdGistId"
                    } else {
                        respJson.optJSONObject("files")
                            ?.optJSONObject(targetFileName)
                            ?.optString("raw_url") ?: ""
                    }

                    val prefs = AppPreferences(context)
                    if (apiGistUrl.isNotBlank()) {
                        prefs.setDeveloperGistUrl(apiGistUrl)
                    }
                    prefs.setDeveloperGithubToken(cleanedToken)

                    mainHandler.post {
                        onResult(
                            true,
                            "تم رفع وتحديث البيانات على GitHub Gist بنجاح! (Gist ID: $createdGistId)",
                            apiGistUrl
                        )
                    }
                } else {
                    val errDetail = if (finalCode == 401) {
                        "فشل الرفع (HTTP 401): الرمز (Token) منتهي الصلاحية أو تم إلغاؤه من GitHub. يرجى توليد Token جديد بصلاحية gist."
                    } else {
                        "فشل الرفع إلى GitHub Gist (رمز الحالة: $finalCode). تأكد من صلاحية Gist في الـ Token."
                    }
                    mainHandler.post {
                        onResult(false, errDetail, null)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    onResult(
                        false,
                        "خطأ أثناء الاتصال بـ GitHub: ${e.localizedMessage ?: "تحقق من الإنترنت"}",
                        null
                    )
                }
            }
        }
    }

    fun upsertChannel(context: Context, channel: Channel): GistDatabasePayload {
        val current = getPayload(context)
        val updatedList = current.channels
            .filter { it.id != channel.id && it.number != channel.number } + channel
        val updatedPayload = current.copy(channels = updatedList.sortedBy { it.number })
        savePayloadLocally(context, updatedPayload)

        // Persist locally added/edited channels so Gist sync never wipes them out
        val prefs = AppPreferences(context)
        val existingCustom = runCatching {
            val jsonStr = prefs.getLocalCustomChannelsJson() ?: "[]"
            val arr = JSONArray(jsonStr)
            val list = mutableListOf<Channel>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                list.add(
                    Channel(
                        id = o.optString("id"),
                        number = o.optInt("number"),
                        name = o.optString("name"),
                        categoryId = o.optString("categoryId"),
                        logoUrl = o.optString("logoUrl"),
                        streamUrl = o.optString("streamUrl"),
                        quality = o.optString("quality", "FHD 1080p"),
                        currentProgram = o.optString("currentProgram", "بث مباشر")
                    )
                )
            }
            list
        }.getOrNull().orEmpty().filter { it.id != channel.id && it.number != channel.number } + channel

        val customArr = JSONArray()
        for (c in existingCustom) {
            customArr.put(JSONObject().apply {
                put("id", c.id)
                put("number", c.number)
                put("name", c.name)
                put("categoryId", c.categoryId)
                put("logoUrl", c.logoUrl)
                put("streamUrl", c.streamUrl)
                put("quality", c.quality)
                put("currentProgram", c.currentProgram)
            })
        }
        prefs.setLocalCustomChannelsJson(customArr.toString())

        return updatedPayload
    }

    fun deleteChannel(context: Context, channelId: String): GistDatabasePayload {
        val current = getPayload(context)
        val updatedPayload = current.copy(
            channels = current.channels.filter { it.id != channelId }
        )
        savePayloadLocally(context, updatedPayload)

        val prefs = AppPreferences(context)
        runCatching {
            val jsonStr = prefs.getLocalCustomChannelsJson() ?: "[]"
            val arr = JSONArray(jsonStr)
            val customArr = JSONArray()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                if (o.optString("id") != channelId) {
                    customArr.put(o)
                }
            }
            prefs.setLocalCustomChannelsJson(customArr.toString())
        }

        return updatedPayload
    }

    fun upsertSubscriptionCode(context: Context, sub: SubscriptionCode): GistDatabasePayload {
        val current = getPayload(context)
        val normalized = sub.copy(
            code = sub.code.trim().uppercase(),
            boundDeviceId = sub.boundDeviceId.trim().uppercase(),
            maxDevices = 1
        )
        val updatedSubs = current.subscriptionCodes
            .filter { !it.code.equals(normalized.code, ignoreCase = true) } + normalized
        val updatedPayload = current.copy(subscriptionCodes = updatedSubs)
        savePayloadLocally(context, updatedPayload)
        return updatedPayload
    }

    /**
     * Adds a new subscription code ONLY if it does not already exist (prevents duplicate codes).
     */
    fun addUniqueSubscriptionCode(context: Context, sub: SubscriptionCode): Pair<Boolean, String> {
        val current = getPayload(context)
        val normalizedCode = sub.code.trim().uppercase()
        if (normalizedCode.isEmpty()) return Pair(false, "رمز الاشتراك فارغ")
        if (current.subscriptionCodes.any { it.code.equals(normalizedCode, ignoreCase = true) }) {
            return Pair(false, "⚠️ رمز الاشتراك ($normalizedCode) موجود مسبقاً ولا يمكن تكراره!")
        }
        upsertSubscriptionCode(context, sub)
        return Pair(true, "✅ تمت إضافة الرمز ($normalizedCode) بنجاح.")
    }

    /**
     * Binds an unbound subscription code to this single TV Device ID on first login (TOFU)
     * and records its activation/expiry timestamps. If a GitHub token is configured, syncs to Gist.
     */
    fun claimSubscriptionOnDevice(
        context: Context,
        sub: SubscriptionCode,
        deviceId: String
    ): SubscriptionCode {
        val now = System.currentTimeMillis()
        val normalizedDevice = deviceId.trim().uppercase()
        val prefs = AppPreferences(context)
        val activatedAt = if (sub.activatedAtMs > 0L) sub.activatedAtMs else now
        val expiresAt = if (sub.expiresAtMs > 0L) {
            sub.expiresAtMs
        } else {
            activatedAt + TimeUnit.DAYS.toMillis(sub.durationDays.toLong())
        }
        val claimed = sub.copy(
            code = sub.code.trim().uppercase(),
            boundDeviceId = sub.boundDeviceId.trim().ifEmpty { normalizedDevice }.uppercase(),
            tier = sub.resolvedTier().id,
            subscriberId = sub.subscriberId.ifBlank { prefs.computeSubscriberId(sub.code, normalizedDevice) },
            maxDevices = 1,
            activatedAtMs = activatedAt,
            expiresAtMs = expiresAt
        )
        upsertSubscriptionCode(context, claimed)
        val token = prefs.getDeveloperGithubToken()
        if (token.isNotBlank()) {
            uploadDatabaseToGist(context, token, prefs.getDeveloperGistUrl()) { _, _, _ -> }
        }
        return claimed
    }

    fun deleteSubscriptionCode(context: Context, code: String): GistDatabasePayload {
        val current = getPayload(context)
        val updatedSubs = current.subscriptionCodes
            .filter { !it.code.equals(code, ignoreCase = true) }
        val updatedPayload = current.copy(subscriptionCodes = updatedSubs)
        savePayloadLocally(context, updatedPayload)
        return updatedPayload
    }

    fun updateDeveloperInfo(context: Context, devInfo: DeveloperInfo): GistDatabasePayload {
        val current = getPayload(context)
        val updatedPayload = current.copy(developerInfo = devInfo)
        savePayloadLocally(context, updatedPayload)
        return updatedPayload
    }

    fun updateAppUpdateInfo(context: Context, updateInfo: com.almoheet.tv.model.AppUpdateInfo): GistDatabasePayload {
        val current = getPayload(context)
        val updatedPayload = current.copy(appUpdateInfo = updateInfo)
        savePayloadLocally(context, updatedPayload)
        return updatedPayload
    }

    private fun savePayloadLocally(context: Context, payload: GistDatabasePayload) {
        cachedPayload = payload
        AppPreferences(context).setCachedGistJson(serializePayloadToJson(payload))
    }

    fun findSubscriptionCode(context: Context, inputCode: String): SubscriptionCode? {
        val normalized = inputCode.trim().uppercase()
        if (normalized.isEmpty()) return null
        val payload = getPayload(context)
        return payload.subscriptionCodes.firstOrNull {
            it.code.trim().uppercase() == normalized
        }
    }

    /**
     * Strict single-device check:
     * - Code must be active (not revoked) and not expired.
     * - If boundDeviceId is empty, it is unbound and will be claimed exclusively by this device on login.
     * - If boundDeviceId is set, it MUST match currentDeviceId exactly (maxDevices = 1; no multi-device sharing).
     */
    fun isSubscriptionAllowedOnDevice(sub: SubscriptionCode, currentDeviceId: String): Boolean {
        if (!sub.isActive) return false
        if (sub.expiresAtMs > 0L && sub.expiresAtMs <= System.currentTimeMillis()) return false
        val bound = sub.boundDeviceId.trim().uppercase()
        if (bound.isEmpty()) return true
        if (bound == "*" || bound == "ANY") return false
        return bound == currentDeviceId.trim().uppercase()
    }

    private fun extractGistId(urlOrId: String): String? {
        val trimmed = urlOrId.trim()
        if (trimmed.isEmpty()) return null
        // Match 20 to 32 character hex Gist ID from URL, script tag, or raw string
        val regex = Regex("([a-fA-F0-9]{20,32})")
        return regex.find(trimmed)?.value
    }

    private fun sanitizeJsonString(raw: String): String {
        // Remove UTF-8 BOM if present and strip trailing commas before } or ]
        return raw.trim()
            .removePrefix("\uFEFF")
            .replace(Regex(",\\s*([}\\]])"), "$1")
    }

    private fun extractJsonFromGistResponse(responseBody: String): String {
        val trimmed = sanitizeJsonString(responseBody)
        if (trimmed.startsWith("[")) {
            // In case the Gist file is a direct JSON array of channels
            return JSONObject().put("channels", JSONArray(trimmed)).toString()
        }
        val root = JSONObject(trimmed)
        if (root.has("files") && !root.has("channels")) {
            val filesObj = root.getJSONObject("files")
            val validFileContents = mutableListOf<String>()

            val keys = filesObj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val fileItem = filesObj.optJSONObject(key) ?: continue
                var content = sanitizeJsonString(fileItem.optString("content"))
                val isTruncated = fileItem.optBoolean("truncated", false)
                val rawFileUrl = fileItem.optString("raw_url")

                var isValid = false
                if (content.isNotBlank() && !isTruncated) {
                    isValid = runCatching {
                        if (content.startsWith("[")) JSONArray(content) else JSONObject(content)
                        true
                    }.getOrDefault(false)
                }

                if (!isValid && rawFileUrl.isNotBlank()) {
                    runCatching {
                        val rawReq = Request.Builder()
                            .url("$rawFileUrl?t=${System.currentTimeMillis()}")
                            .cacheControl(CacheControl.FORCE_NETWORK)
                            .build()
                        httpClient.newCall(rawReq).execute().use { rawResp ->
                            if (rawResp.isSuccessful) {
                                content = sanitizeJsonString(rawResp.body?.string().orEmpty())
                            }
                        }
                    }
                }

                if (content.isNotBlank()) {
                    validFileContents.add(content)
                }
            }

            if (validFileContents.size == 1) {
                return validFileContents.first()
            } else if (validFileContents.size > 1) {
                // If multiple files exist in the Gist, merge their channels so updated streamUrls always take effect
                var baseObj: JSONObject? = null
                val mergedChannelsByNum = linkedMapOf<Int, JSONObject>()
                val defaultDemoStreams = setOf(
                    "https://live-hls-web-aja.getaj.net/AJA/index.m3u8",
                    "https://live.alarabiya.net/alarabiapublish/alarabiya.smil/playlist.m3u8",
                    "https://stream.skynewsarabia.com/hls/sna.m3u8",
                    "https://cph-p2p-msl.akamaized.net/hls/live/2000341/test/master.m3u8",
                    "https://devstreaming-cdn.apple.com/videos/streaming/examples/img_bipbop_adv_example_fmp4/master.m3u8",
                    "https://demo.unified-streaming.com/k8s/features/stable/video/tears-of-steel/tears-of-steel.ism/.m3u8",
                    "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
                )

                for (fileContent in validFileContents) {
                    runCatching {
                        val obj = if (fileContent.startsWith("[")) {
                            JSONObject().put("channels", JSONArray(fileContent))
                        } else {
                            JSONObject(fileContent)
                        }
                        if (baseObj == null || obj.has("categories")) {
                            baseObj = obj
                        }
                        val chArr = obj.optJSONArray("channels")
                            ?: obj.optJSONArray("playlists")
                            ?: obj.optJSONArray("stations")
                            ?: JSONArray()
                        for (i in 0 until chArr.length()) {
                            val ch = chArr.optJSONObject(i) ?: continue
                            val num = ch.optString("number").trim().toIntOrNull() ?: ch.optInt("number", i + 101)
                            val newStream = ch.optString("streamUrl")
                                .ifBlank { ch.optString("playlistUrl") }
                                .ifBlank { ch.optString("url", "") }
                                .trim()
                            val existing = mergedChannelsByNum[num]
                            if (existing == null) {
                                mergedChannelsByNum[num] = ch
                            } else {
                                val existingStream = existing.optString("streamUrl").ifBlank { existing.optString("url", "") }.trim()
                                // Prefer custom (non-default) stream URL if one file was edited by the developer
                                if (newStream.isNotEmpty() && (existingStream in defaultDemoStreams || newStream !in defaultDemoStreams)) {
                                    mergedChannelsByNum[num] = ch
                                }
                            }
                        }
                    }
                }

                if (baseObj != null && mergedChannelsByNum.isNotEmpty()) {
                    val finalArr = JSONArray()
                    mergedChannelsByNum.values.forEach { finalArr.put(it) }
                    baseObj!!.put("channels", finalArr)
                    return baseObj!!.toString()
                }
                return validFileContents.first()
            }
        }
        return trimmed
    }

    private fun readDefaultAssetJson(context: Context): String {
        context.assets.open("default_gist_db.json").use { inputStream ->
            BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).use { reader ->
                return reader.readText()
            }
        }
    }

    fun serializePayloadToJson(payload: GistDatabasePayload): String {
        val root = JSONObject()

        val devObj = JSONObject().apply {
            put("name", payload.developerInfo.name)
            put("phone", payload.developerInfo.phone)
            put("whatsapp", payload.developerInfo.whatsapp)
            put("telegram", payload.developerInfo.telegram)
            put("note", payload.developerInfo.note)
        }
        root.put("developer", devObj)

        val subsArr = JSONArray()
        for (sub in payload.subscriptionCodes) {
            subsArr.put(JSONObject().apply {
                put("code", sub.code.trim().uppercase())
                put("planName", sub.planName)
                put("durationDays", sub.durationDays)
                put("boundDeviceId", sub.boundDeviceId.trim().uppercase())
                put("tier", sub.resolvedTier().id)
                if (sub.subscriberId.isNotBlank()) put("subscriberId", sub.subscriberId)
                if (sub.subscriberName.isNotBlank()) put("subscriberName", sub.subscriberName)
                put("maxDevices", 1)
                put("isActive", sub.isActive)
                if (sub.activatedAtMs > 0L) put("activatedAtMs", sub.activatedAtMs)
                if (sub.expiresAtMs > 0L) put("expiresAtMs", sub.expiresAtMs)
            })
        }
        root.put("subscriptions", subsArr)

        val catArr = JSONArray()
        for (cat in payload.categories) {
            catArr.put(JSONObject().apply {
                put("id", cat.id)
                put("name", cat.name)
                put("icon", cat.icon)
            })
        }
        root.put("categories", catArr)

        val chArr = JSONArray()
        for (ch in payload.channels) {
            chArr.put(JSONObject().apply {
                put("id", ch.id)
                put("number", ch.number)
                put("name", ch.name)
                put("categoryId", ch.categoryId)
                put("logoUrl", ch.logoUrl)
                put("streamUrl", ch.streamUrl)
                put("quality", ch.quality)
                put("currentProgram", ch.currentProgram)
                if (ch.backupStreamUrl.isNotBlank()) {
                    put("backupStreamUrl", ch.backupStreamUrl)
                }
            })
        }
        root.put("channels", chArr)

        val mediaArr = JSONArray()
        for (item in payload.mediaItems) {
            mediaArr.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("section", item.section)
                put("badge", item.badge)
                put("rating", item.rating)
                put("year", item.year)
                put("description", item.description)
                put("posterUrl", item.posterUrl)
                put("streamUrl", item.streamUrl)
            })
        }
        root.put("mediaItems", mediaArr)

        val updateObj = JSONObject().apply {
            put("latestVersionCode", payload.appUpdateInfo.latestVersionCode)
            put("latestVersionName", payload.appUpdateInfo.latestVersionName)
            put("apkUrl", payload.appUpdateInfo.apkUrl)
            put("releaseNotes", payload.appUpdateInfo.releaseNotes)
            put("minimumSupportedVersionCode", payload.appUpdateInfo.minimumSupportedVersionCode)
            put("forceUpdate", payload.appUpdateInfo.forceUpdate)
        }
        root.put("appUpdate", updateObj)

        return root.toString(2)
    }

    private fun parsePayloadJson(jsonString: String): GistDatabasePayload {
        val cleaned = sanitizeJsonString(jsonString)
        val root = if (cleaned.startsWith("[")) {
            JSONObject().put("channels", JSONArray(cleaned))
        } else {
            JSONObject(cleaned)
        }

        val devJson = root.optJSONObject("developer") ?: JSONObject()
        val devInfo = DeveloperInfo(
            name = devJson.optString("name", "فريق تطوير المحيط TV"),
            phone = devJson.optString("phone", "+966 50 123 4567"),
            whatsapp = devJson.optString("whatsapp", "+966 50 123 4567"),
            telegram = devJson.optString("telegram", "@AlMoheetTV_Support"),
            note = devJson.optString("note", "")
        )

        val subsList = mutableListOf<SubscriptionCode>()
        val seenCodes = HashSet<String>()
        val subsArr = root.optJSONArray("subscriptions") ?: JSONArray()
        for (i in 0 until subsArr.length()) {
            val item = subsArr.optJSONObject(i) ?: continue
            val code = item.optString("code", "MOHEET-2026").trim().uppercase()
            if (code.isEmpty() || !seenCodes.add(code)) continue
            val durationDays = item.optInt("durationDays", 365)
            val planName = item.optString("planName", "باقة VIP")
            val tierStr = item.optString("tier", "").trim()
            subsList.add(
                SubscriptionCode(
                    code = code,
                    planName = planName,
                    durationDays = durationDays,
                    boundDeviceId = item.optString("boundDeviceId")
                        .ifBlank { item.optString("deviceId", "") }
                        .trim()
                        .uppercase(),
                    tier = tierStr,
                    subscriberId = item.optString("subscriberId", "").trim(),
                    subscriberName = item.optString("subscriberName", "").trim(),
                    maxDevices = 1,
                    isActive = item.optBoolean("isActive", true),
                    activatedAtMs = item.optLong("activatedAtMs", 0L),
                    expiresAtMs = item.optLong("expiresAtMs", 0L)
                )
            )
        }

        val catList = mutableListOf<ChannelCategory>()
        val catArr = root.optJSONArray("categories") ?: JSONArray()
        for (i in 0 until catArr.length()) {
            val item = catArr.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            val name = item.optString("name").trim()
            if (id.isNotEmpty() && name.isNotEmpty()) {
                catList.add(
                    ChannelCategory(
                        id = id,
                        name = name,
                        icon = item.optString("icon", "📺")
                    )
                )
            }
        }
        if (catList.none { it.id == "all" }) {
            catList.add(0, ChannelCategory("all", "جميع القنوات", "🌐"))
        }
        if (catList.none { it.id == "favorites" }) {
            catList.add(1, ChannelCategory("favorites", "المفضلة ★", "⭐"))
        }

        val channelList = mutableListOf<Channel>()
        val combinedItems = mutableListOf<JSONObject>()

        val directChannels = root.optJSONArray("channels")
        if (directChannels != null) {
            for (i in 0 until directChannels.length()) {
                directChannels.optJSONObject(i)?.let { combinedItems.add(it) }
            }
        }
        val playlists = root.optJSONArray("playlists")
        if (playlists != null) {
            for (i in 0 until playlists.length()) {
                playlists.optJSONObject(i)?.let { combinedItems.add(it) }
            }
        }
        val stations = root.optJSONArray("stations")
        if (stations != null) {
            for (i in 0 until stations.length()) {
                stations.optJSONObject(i)?.let { combinedItems.add(it) }
            }
        }
        if (combinedItems.isEmpty()) {
            val fallbackArr = root.optJSONArray("items") ?: root.optJSONArray("data")
            if (fallbackArr != null) {
                for (i in 0 until fallbackArr.length()) {
                    fallbackArr.optJSONObject(i)?.let { combinedItems.add(it) }
                }
            }
        }

        var autoNumCounter = 200
        for ((i, item) in combinedItems.withIndex()) {
            val parsedStream = item.optString("streamUrl")
                .ifBlank { item.optString("playlistUrl") }
                .ifBlank { item.optString("stremUrl") }
                .ifBlank { item.optString("stream_url") }
                .ifBlank { item.optString("url", item.optString("stream", "")) }
                .trim()

            if (parsedStream.isBlank()) continue

            var parsedNum = item.optString("number").trim().toIntOrNull()
                ?: item.optInt("number", 0)
            if (parsedNum <= 0) {
                autoNumCounter++
                parsedNum = autoNumCounter
            }

            val parsedName = item.optString("name")
                .ifBlank { item.optString("title", "قناة $parsedNum") }
                .trim()

            val rawCategory = item.optString("categoryId")
                .ifBlank { item.optString("category", "general") }
                .trim()
                .ifEmpty { "general" }

            val categoryId = when {
                rawCategory.contains("مسلسلات") || rawCategory.contains("دراما") || rawCategory.equals("movies", ignoreCase = true) -> "movies"
                rawCategory.contains("أغاني") || rawCategory.contains("طرب") || rawCategory.equals("music", ignoreCase = true) -> "music"
                rawCategory.contains("رياض") || rawCategory.equals("sports", ignoreCase = true) -> "sports"
                rawCategory.contains("أخبار") || rawCategory.equals("news", ignoreCase = true) -> "news"
                rawCategory.contains("أطفال") || rawCategory.equals("kids", ignoreCase = true) -> "kids"
                rawCategory.contains("إسلام") || rawCategory.contains("قرآن") || rawCategory.equals("islamic", ignoreCase = true) -> "islamic"
                rawCategory.contains("وثائق") || rawCategory.equals("doc", ignoreCase = true) -> "doc"
                else -> rawCategory
            }

            // Auto-register category if the channel uses a categoryId not yet in categories
            if (catList.none { it.id.equals(categoryId, ignoreCase = true) }) {
                val catDisplayName = when (categoryId) {
                    "movies" -> "قنوات الأفلام والدراما"
                    "music" -> "المسلسلات والأغاني 24/7"
                    else -> rawCategory
                }
                val catIcon = when (categoryId) {
                    "movies" -> "🎬"
                    "music" -> "🎵"
                    "syria" -> "🇸🇾"
                    else -> "📺"
                }
                catList.add(
                    ChannelCategory(
                        id = categoryId,
                        name = catDisplayName,
                        icon = catIcon
                    )
                )
            }

            var parsedLogo = item.optString("logoUrl")
                .ifBlank { item.optString("logo", item.optString("image", item.optString("icon", ""))) }

            val isYt = YouTubeChannelEngine.isYouTubeUrl(parsedStream)
            if (parsedLogo.isBlank() && isYt) {
                val videoId = YouTubeChannelEngine.extractVideoId(parsedStream)
                parsedLogo = if (!videoId.isNullOrBlank()) {
                    "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
                } else {
                    "https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?w=300&auto=format&fit=crop&q=80"
                }
            }

            val qualityStr = if (isYt) "FHD • 24/7" else item.optString("quality", "FHD 1080p")
            val programStr = if (isYt) "بث متواصل 24 ساعة" else item.optString("currentProgram", "بث مباشر")
            val backupStr = item.optString("backupStreamUrl").trim()

            channelList.add(
                Channel(
                    id = item.optString("id").ifBlank { "ch_${parsedNum}_$i" },
                    number = parsedNum,
                    name = parsedName,
                    categoryId = categoryId,
                    logoUrl = parsedLogo,
                    streamUrl = parsedStream,
                    quality = qualityStr,
                    currentProgram = programStr,
                    backupStreamUrl = backupStr
                )
            )
        }

        val mediaList = mutableListOf<MediaItem>()
        val mediaArr = root.optJSONArray("mediaItems") ?: JSONArray()
        for (i in 0 until mediaArr.length()) {
            val item = mediaArr.optJSONObject(i) ?: continue
            mediaList.add(
                MediaItem(
                    id = item.optString("id", "media_$i"),
                    title = item.optString("title", item.optString("name", "")),
                    section = item.optString("section", "movies"),
                    badge = item.optString("badge", item.optString("quality", "FHD")),
                    rating = item.optString("rating", "9.0 ★"),
                    year = item.optString("year", "2026"),
                    description = item.optString("description", ""),
                    posterUrl = item.optString("posterUrl", item.optString("logoUrl", "")),
                    streamUrl = item.optString("streamUrl", item.optString("url", ""))
                )
            )
        }

        // Also support separate top-level arrays: "series", "movies", "sports", "kids"
        val sectionKeys = listOf("series", "movies", "sports", "kids")
        for (secKey in sectionKeys) {
            val secArr = root.optJSONArray(secKey) ?: continue
            for (i in 0 until secArr.length()) {
                val item = secArr.optJSONObject(i) ?: continue
                mediaList.add(
                    MediaItem(
                        id = item.optString("id", "${secKey}_$i"),
                        title = item.optString("title", item.optString("name", "")),
                        section = secKey,
                        badge = item.optString("badge", item.optString("quality", "FHD")),
                        rating = item.optString("rating", "9.0 ★"),
                        year = item.optString("year", "2026"),
                        description = item.optString("description", ""),
                        posterUrl = item.optString("posterUrl", item.optString("logoUrl", "")),
                        streamUrl = item.optString("streamUrl", item.optString("url", ""))
                    )
                )
            }
        }

        val updateJson = root.optJSONObject("appUpdate") ?: root.optJSONObject("appUpdateInfo") ?: JSONObject()
        val updateInfo = com.almoheet.tv.model.AppUpdateInfo(
            latestVersionCode = updateJson.optInt("latestVersionCode", BuildConfig.VERSION_CODE),
            latestVersionName = updateJson.optString("latestVersionName", BuildConfig.VERSION_NAME),
            apkUrl = updateJson.optString("apkUrl", ""),
            releaseNotes = updateJson.optString("releaseNotes", ""),
            minimumSupportedVersionCode = updateJson.optInt(
                "minimumSupportedVersionCode",
                BuildConfig.VERSION_CODE
            ),
            forceUpdate = updateJson.optBoolean("forceUpdate", false)
        )

        return GistDatabasePayload(
            developerInfo = devInfo,
            subscriptionCodes = subsList,
            categories = catList,
            channels = channelList.sortedBy { it.number },
            mediaItems = mediaList,
            appUpdateInfo = updateInfo
        )
    }
}
