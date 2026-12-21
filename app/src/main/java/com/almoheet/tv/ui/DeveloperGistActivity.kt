package com.almoheet.tv.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.almoheet.tv.BuildConfig
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository
import com.almoheet.tv.data.YouTubeChannelEngine
import com.almoheet.tv.model.Channel
import com.almoheet.tv.model.DeveloperInfo
import com.almoheet.tv.model.AppUpdateInfo
import com.almoheet.tv.model.SubscriptionCode
import com.google.firebase.crashlytics.FirebaseCrashlytics

class DeveloperGistActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences

    private lateinit var btnBackFromDev: Button
    private lateinit var tvDevSummaryCounts: TextView
    private lateinit var etDevGithubToken: EditText
    private lateinit var etDevGistIdOrUrl: EditText
    private lateinit var btnUploadGistNow: Button
    private lateinit var btnPullFromGistNow: Button
    private lateinit var btnCopyFullJson: Button
    private lateinit var tvDevStatusBox: TextView
    private lateinit var btnCrashlyticsTest: Button
    private lateinit var etDevLatestVersionCode: EditText
    private lateinit var etDevLatestVersionName: EditText
    private lateinit var etDevMinimumVersionCode: EditText
    private lateinit var etDevApkUrl: EditText
    private lateinit var etDevReleaseNotes: EditText
    private lateinit var cbDevForceUpdate: CheckBox
    private lateinit var btnSaveAppUpdateInfo: Button

    private lateinit var btnDevAddOrEditChannel: Button
    private lateinit var btnDevAddYoutube24Channel: Button
    private lateinit var btnDevManageChannelsList: Button
    private lateinit var btnDevAddSubCode: Button
    private lateinit var btnDevEditContactInfo: Button
    private lateinit var btnDevHealthCheck: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        setContentView(R.layout.activity_developer_gist)

        bindViews()
        refreshSummary()
        setupListeners()
        btnDevAddOrEditChannel.requestFocus()
    }

    private fun bindViews() {
        btnBackFromDev = findViewById(R.id.btnBackFromDev)
        tvDevSummaryCounts = findViewById(R.id.tvDevSummaryCounts)
        etDevGithubToken = findViewById(R.id.etDevGithubToken)
        etDevGistIdOrUrl = findViewById(R.id.etDevGistIdOrUrl)
        btnUploadGistNow = findViewById(R.id.btnUploadGistNow)
        btnPullFromGistNow = findViewById(R.id.btnPullFromGistNow)
        btnCopyFullJson = findViewById(R.id.btnCopyFullJson)
        tvDevStatusBox = findViewById(R.id.tvDevStatusBox)
        btnCrashlyticsTest = findViewById(R.id.btnCrashlyticsTest)
        btnCrashlyticsTest.visibility = if (BuildConfig.DEBUG) View.VISIBLE else View.GONE
        etDevLatestVersionCode = findViewById(R.id.etDevLatestVersionCode)
        etDevLatestVersionName = findViewById(R.id.etDevLatestVersionName)
        etDevMinimumVersionCode = findViewById(R.id.etDevMinimumVersionCode)
        etDevApkUrl = findViewById(R.id.etDevApkUrl)
        etDevReleaseNotes = findViewById(R.id.etDevReleaseNotes)
        cbDevForceUpdate = findViewById(R.id.cbDevForceUpdate)
        btnSaveAppUpdateInfo = findViewById(R.id.btnSaveAppUpdateInfo)

        btnDevAddOrEditChannel = findViewById(R.id.btnDevAddOrEditChannel)
        btnDevAddYoutube24Channel = findViewById(R.id.btnDevAddYoutube24Channel)
        btnDevManageChannelsList = findViewById(R.id.btnDevManageChannelsList)
        btnDevAddSubCode = findViewById(R.id.btnDevAddSubCode)
        btnDevEditContactInfo = findViewById(R.id.btnDevEditContactInfo)
        btnDevHealthCheck = findViewById(R.id.btnDevHealthCheck)

        etDevGithubToken.setText(prefs.getDeveloperGithubToken())
        val savedUrl = prefs.getDeveloperGistUrl()
        if (savedUrl != AppPreferences.DEVELOPER_GIST_RAW_URL) {
            etDevGistIdOrUrl.setText(savedUrl)
        }
        loadAppUpdateInfo(GistRepository.getPayload(this).appUpdateInfo)
    }

    private fun refreshSummary() {
        val payload = GistRepository.getPayload(this)
        tvDevSummaryCounts.text =
            "${payload.channels.size} قنوات • ${payload.subscriptionCodes.size} رموز اشتراك"
    }

    private fun setupListeners() {
        btnBackFromDev.setOnClickListener { finish() }

        btnUploadGistNow.setOnClickListener {
            val updateInfo = readAppUpdateInfoFromFields() ?: return@setOnClickListener
            GistRepository.updateAppUpdateInfo(this, updateInfo)
            val token = etDevGithubToken.text.toString().trim()
            val gistIdOrUrl = etDevGistIdOrUrl.text.toString().trim()
            prefs.setDeveloperGithubToken(token)
            if (gistIdOrUrl.isNotEmpty()) {
                prefs.setDeveloperGistUrl(gistIdOrUrl)
            }

            tvDevStatusBox.text = "⏳ جاري رفع وتحديث قاعدة البيانات على GitHub Gist..."
            GistRepository.uploadDatabaseToGist(this, token, gistIdOrUrl) { success, msg, newUrl ->
                tvDevStatusBox.text = if (success) "✅ $msg" else "⚠️ $msg"
                if (success && !newUrl.isNullOrBlank()) {
                    etDevGistIdOrUrl.setText(newUrl)
                    Toast.makeText(this, "تم الرفع بنجاح إلى GitHub Gist!", Toast.LENGTH_LONG).show()
                }
            }
        }

        btnPullFromGistNow.setOnClickListener {
            val token = etDevGithubToken.text.toString().trim()
            val gistIdOrUrl = etDevGistIdOrUrl.text.toString().trim()
            prefs.setDeveloperGithubToken(token)
            if (gistIdOrUrl.isNotEmpty()) {
                prefs.setDeveloperGistUrl(gistIdOrUrl)
            }

            tvDevStatusBox.text = "⏳ جاري سحب أحدث البيانات من GitHub Gist..."
            GistRepository.syncFromGistWithStatus(this, gistIdOrUrl, forceNetwork = true) { success, message, payload ->
                loadAppUpdateInfo(payload.appUpdateInfo)
                refreshSummary()
                tvDevStatusBox.text = if (success) "✅ $message" else "⚠️ $message"
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            }
        }

        btnCopyFullJson.setOnClickListener {
            val payload = GistRepository.getPayload(this)
            val json = GistRepository.serializePayloadToJson(payload)
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("almoheet_tv_db.json", json))
            tvDevStatusBox.text = "✅ تم نسخ كود JSON الكامل للحافظة!"
            Toast.makeText(this, "تم نسخ JSON للحافظة", Toast.LENGTH_SHORT).show()
        }

        btnSaveAppUpdateInfo.setOnClickListener {
            val updateInfo = readAppUpdateInfoFromFields() ?: return@setOnClickListener
            GistRepository.updateAppUpdateInfo(this, updateInfo)
            tvDevStatusBox.text = "✅ تم حفظ إعدادات التحديث محليًا. اضغط رفع وحفظ التعديلات لنشرها للمستخدمين."
        }

        if (BuildConfig.DEBUG) {
            btnCrashlyticsTest.setOnClickListener {
                btnCrashlyticsTest.isEnabled = false
                tvDevStatusBox.text = "⚠️ سيتم إغلاق التطبيق الآن لإرسال عطل اختباري..."
                FirebaseCrashlytics.getInstance().apply {
                    log("Manual Crashlytics test requested from Developer Gist")
                    setCustomKey("manual_test", true)
                }
                btnCrashlyticsTest.postDelayed({
                    throw RuntimeException("ALMOHEET TV Crashlytics debug test")
                }, 500L)
            }
        }

        btnDevHealthCheck.setOnClickListener {
            runLiveChannelsHealthCheck()
        }

        btnDevAddOrEditChannel.setOnClickListener {
            showUpsertChannelDialog()
        }

        btnDevAddYoutube24Channel.setOnClickListener {
            showAddYouTube24HourChannelDialog()
        }

        btnDevManageChannelsList.setOnClickListener {
            showManageChannelsDialog()
        }

        btnDevAddSubCode.setOnClickListener {
            showManageSubCodesDialog()
        }

        btnDevEditContactInfo.setOnClickListener {
            showEditDeveloperInfoDialog()
        }
    }

    private fun loadAppUpdateInfo(info: AppUpdateInfo) {
        etDevLatestVersionCode.setText(info.latestVersionCode.toString())
        etDevLatestVersionName.setText(info.latestVersionName)
        etDevMinimumVersionCode.setText(info.minimumSupportedVersionCode.toString())
        etDevApkUrl.setText(info.apkUrl)
        etDevReleaseNotes.setText(info.releaseNotes)
        cbDevForceUpdate.isChecked = info.forceUpdate
    }

    private fun readAppUpdateInfoFromFields(): AppUpdateInfo? {
        val versionCode = etDevLatestVersionCode.text.toString().trim().toIntOrNull()
            ?: BuildConfig.VERSION_CODE
        val versionName = etDevLatestVersionName.text.toString().trim()
            .ifBlank { BuildConfig.VERSION_NAME }
        val minimumVersionCode = etDevMinimumVersionCode.text.toString().trim().toIntOrNull()
            ?: BuildConfig.VERSION_CODE
        val apkUrl = etDevApkUrl.text.toString().trim()

        if (apkUrl.isNotBlank() &&
            (!apkUrl.startsWith("https://", ignoreCase = true) || !apkUrl.lowercase().contains(".apk"))
        ) {
            tvDevStatusBox.text = "⚠️ رابط APK يجب أن يبدأ بـ https:// وينتهي بملف .apk"
            Toast.makeText(this, "رابط APK غير صالح", Toast.LENGTH_LONG).show()
            return null
        }

        if (minimumVersionCode > versionCode) {
            tvDevStatusBox.text = "⚠️ أقدم إصدار مسموح لا يمكن أن يكون أكبر من الإصدار الأحدث."
            Toast.makeText(this, "تحقق من أرقام الإصدارات", Toast.LENGTH_LONG).show()
            return null
        }

        return AppUpdateInfo(
            latestVersionCode = versionCode,
            latestVersionName = versionName,
            apkUrl = apkUrl,
            releaseNotes = etDevReleaseNotes.text.toString().trim(),
            minimumSupportedVersionCode = minimumVersionCode,
            forceUpdate = cbDevForceUpdate.isChecked
        )
    }

    private fun showUpsertChannelDialog(existing: Channel? = null) {
        val payload = GistRepository.getPayload(this)
        val nextNum = existing?.number ?: ((payload.channels.maxOfOrNull { it.number } ?: 110) + 1)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val etNum = EditText(this).apply {
            hint = "رقم القناة الفريد (مثال: $nextNum)"
            setText(nextNum.toString())
        }
        val etName = EditText(this).apply {
            hint = "اسم القناة"
            setText(existing?.name ?: "")
        }
        val etCategory = EditText(this).apply {
            hint = "معرف التصنيف (news, sports, movies, kids, doc, general)"
            setText(existing?.categoryId ?: "general")
        }
        val etStream = EditText(this).apply {
            hint = "رابط البث (m3u8 أو رابط قائمة تشغيل يوتيوب لمسلسل 24/7)"
            setText(existing?.streamUrl ?: "")
        }
        val etLogo = EditText(this).apply {
            hint = "رابط صورة شعار القناة"
            setText(existing?.logoUrl ?: "")
        }

        layout.addView(etNum)
        layout.addView(etName)
        layout.addView(etCategory)
        layout.addView(etStream)
        layout.addView(etLogo)

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "إضافة قناة جديدة" else "تعديل القناة: ${existing.name}")
            .setView(layout)
            .setPositiveButton("حفظ القناة") { _, _ ->
                val num = etNum.text.toString().trim().toIntOrNull() ?: nextNum
                val name = etName.text.toString().trim().ifEmpty { "قناة $num" }
                val cat = etCategory.text.toString().trim().ifEmpty { "general" }
                val stream = etStream.text.toString().trim()
                val logo = etLogo.text.toString().trim()
                val isYt24 = YouTubeChannelEngine.isYouTubeUrl(stream)

                val ch = Channel(
                    id = existing?.id ?: "ch_$num",
                    number = num,
                    name = name,
                    categoryId = cat,
                    logoUrl = logo,
                    streamUrl = stream,
                    quality = if (isYt24) "FHD • 24/7" else "FHD 1080p",
                    currentProgram = if (isYt24) "بث متواصل 24 ساعة" else "بث مباشر"
                )
                GistRepository.upsertChannel(this, ch)
                refreshSummary()
                tvDevStatusBox.text =
                    "✅ تم حفظ القناة ($num - $name). اضغط «رفع وحفظ التعديلات على GitHub Gist» لنشرها."
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showAddYouTube24HourChannelDialog() {
        val payload = GistRepository.getPayload(this)
        val nextNum = (payload.channels.maxOfOrNull { it.number } ?: 190) + 1

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }

        val etNum = EditText(this).apply {
            hint = "رقم القناة (مثال: $nextNum)"
            setText(nextNum.toString())
        }
        val etName = EditText(this).apply {
            hint = "اسم قناة المسلسل (مثال: قناة مسلسل مرايا 24/7)"
        }
        val etPlaylistUrl = EditText(this).apply {
            hint = "رابط قائمة تشغيل يوتيوب (https://www.youtube.com/playlist?list=PL...)"
        }
        val etCategory = EditText(this).apply {
            hint = "التصنيف (movies, syria, arabic, kids)"
            setText("movies")
        }
        val etLogo = EditText(this).apply {
            hint = "رابط صورة شعار القناة (اختياري - يُجلب تلقائياً من يوتيوب إذا تُرك فارغاً)"
        }

        layout.addView(etNum)
        layout.addView(etName)
        layout.addView(etPlaylistUrl)
        layout.addView(etCategory)
        layout.addView(etLogo)

        AlertDialog.Builder(this)
            .setTitle("▶️ إضافة قناة مسلسل 24 ساعة (قائمة يوتيوب)")
            .setView(layout)
            .setPositiveButton("إضافة قناة 24/7") { _, _ ->
                val num = etNum.text.toString().trim().toIntOrNull() ?: nextNum
                val name = etName.text.toString().trim().ifEmpty { "قناة مسلسل 24/7 ($num)" }
                val rawUrl = etPlaylistUrl.text.toString().trim()
                val cat = etCategory.text.toString().trim().ifEmpty { "movies" }
                val logo = etLogo.text.toString().trim()

                if (rawUrl.isEmpty()) {
                    Toast.makeText(this, "يرجى إدخال رابط قائمة يوتيوب أولاً", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }

                // Normalize bare PL... ID if user pasted just the Playlist ID
                val playlistId = YouTubeChannelEngine.extractPlaylistId(rawUrl)
                val normalizedStreamUrl = if (playlistId != null && !rawUrl.startsWith("http", ignoreCase = true)) {
                    "https://www.youtube.com/playlist?list=$playlistId"
                } else {
                    rawUrl
                }

                val ch = Channel(
                    id = "ch_$num",
                    number = num,
                    name = name,
                    categoryId = cat,
                    logoUrl = logo,
                    streamUrl = normalizedStreamUrl,
                    quality = "FHD • 24/7",
                    currentProgram = "بث متواصل 24 ساعة"
                )
                GistRepository.upsertChannel(this, ch)
                refreshSummary()
                tvDevStatusBox.text =
                    "✅ تمت إضافة قناة 24/7 ($num - $name) من قائمة يوتيوب! اضغط «رفع وحفظ التعديلات على GitHub Gist» لنشرها."
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showManageChannelsDialog() {
        val payload = GistRepository.getPayload(this)
        val channels = payload.channels
        if (channels.isEmpty()) return

        val items = channels.map { "${it.number} - ${it.name} (${it.categoryId})" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("اختر قناة لتعديلها أو حذفها")
            .setItems(items) { _, which ->
                val selected = channels[which]
                AlertDialog.Builder(this)
                    .setTitle("${selected.number} - ${selected.name}")
                    .setPositiveButton("تعديل") { _, _ ->
                        showUpsertChannelDialog(selected)
                    }
                    .setNeutralButton("حذف القناة") { _, _ ->
                        GistRepository.deleteChannel(this, selected.id)
                        refreshSummary()
                        tvDevStatusBox.text = "✅ تم حذف القناة (${selected.name})."
                    }
                    .setNegativeButton("إلغاء", null)
                    .show()
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showManageSubCodesDialog() {
        val payload = GistRepository.getPayload(this)
        val subs = payload.subscriptionCodes

        val items = subs.map {
            val tier = it.resolvedTier()
            val lockInfo = when {
                !it.isActive -> "⛔ [موقوف]"
                it.boundDeviceId.isNotBlank() -> "🔒 [${it.boundDeviceId}]"
                else -> "🔓 [أول جهاز يسجل]"
            }
            val subLabel = if (it.subscriberName.isNotBlank()) " • 👤 ${it.subscriberName}" else ""
            "${tier.badgeIcon} ${it.code} • ${it.planName} (${it.durationDays} يوم)$subLabel $lockInfo"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("رموز الاشتراك (اضغط على رمز لإدارته)")
            .setItems(items) { _, which ->
                val target = subs[which]
                AlertDialog.Builder(this)
                    .setTitle("إدارة الرمز: ${target.code}")
                    .setMessage(
                        "الباقة: ${target.planName}\n" +
                            "المشترك: ${target.subscriberName.ifBlank { "غير محدد" }}\n" +
                            "الجهاز المربوط: ${target.boundDeviceId.ifBlank { "لم يُربط بعد (أول جهاز)" }}\n" +
                            "الحالة: ${if (target.isActive) "نشط ✅" else "موقوف ⛔"}"
                    )
                    .setPositiveButton(if (target.isActive) "⛔ إيقاف الرمز" else "✅ إعادة تفعيل") { _, _ ->
                        GistRepository.upsertSubscriptionCode(this, target.copy(isActive = !target.isActive))
                        refreshSummary()
                        tvDevStatusBox.text = "✅ تم تحديث حالة الرمز (${target.code})."
                    }
                    .setNeutralButton("🗑️ حذف نهائياً") { _, _ ->
                        GistRepository.deleteSubscriptionCode(this, target.code)
                        refreshSummary()
                        tvDevStatusBox.text = "✅ تم حذف رمز الاشتراك (${target.code})."
                    }
                    .setNegativeButton("إلغاء", null)
                    .show()
            }
            .setPositiveButton("➕ توليد / إضافة رمز جديد") { _, _ ->
                showAddSubCodeForm()
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showAddSubCodeForm() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val existingCodes = GistRepository.getPayload(this)
            .subscriptionCodes
            .map { it.code.trim().uppercase() }
            .toSet()

        val tiers = arrayOf(
            com.almoheet.tv.model.SubscriptionTier.BASIC,
            com.almoheet.tv.model.SubscriptionTier.GOLD,
            com.almoheet.tv.model.SubscriptionTier.ROYAL
        )
        val tierSpinner = android.widget.Spinner(this).apply {
            adapter = android.widget.ArrayAdapter(
                this@DeveloperGistActivity,
                android.R.layout.simple_spinner_dropdown_item,
                tiers.map { "${it.badgeIcon} ${it.arabicName} (${it.defaultDays} يوم - ${it.features.maxQualityLabel})" }
            )
            setSelection(2)
        }
        val etSubscriberName = EditText(this).apply {
            hint = "اسم المشترك (خاص بالإدارة فقط - اختياري)"
        }
        val etCode = EditText(this).apply {
            hint = "رمز الاشتراك (اتركه فارغاً للتوليد التلقائي الفريد)"
        }
        val etDays = EditText(this).apply {
            hint = "المدة بالأيام (30 / 180 / 365)"
            setText("365")
        }
        val etBoundDevice = EditText(this).apply {
            hint = "معرف جهاز التلفاز (مثال: TV-8F4A-92C1 أو فارغ للربط بأول جهاز)"
        }
        layout.addView(tierSpinner)
        layout.addView(etSubscriberName)
        layout.addView(etCode)
        layout.addView(etDays)
        layout.addView(etBoundDevice)

        AlertDialog.Builder(this)
            .setTitle("توليد رمز اشتراك فريد (جهاز واحد فقط)")
            .setView(layout)
            .setPositiveButton("توليد وحفظ") { _, _ ->
                val selectedTier = tiers[tierSpinner.selectedItemPosition]
                val days = etDays.text.toString().trim().toIntOrNull() ?: selectedTier.defaultDays
                val boundDevice = etBoundDevice.text.toString().trim().uppercase()
                val subName = etSubscriberName.text.toString().trim()
                val manualCode = etCode.text.toString().trim().uppercase()

                val finalCode = if (manualCode.isNotEmpty()) {
                    manualCode
                } else if (boundDevice.isNotEmpty()) {
                    prefs.generateSmartDeviceCode(boundDevice, selectedTier, days, existingCodes)
                } else {
                    prefs.generateUniqueCloudCode(selectedTier, existingCodes)
                }

                val newSub = SubscriptionCode(
                    code = finalCode,
                    planName = "${selectedTier.arabicName} ($days يوم)",
                    durationDays = days,
                    boundDeviceId = boundDevice,
                    tier = selectedTier.id,
                    subscriberId = prefs.computeSubscriberId(finalCode, boundDevice.ifBlank { "AUTO" }),
                    subscriberName = subName,
                    maxDevices = 1,
                    isActive = true
                )

                val (added, msg) = GistRepository.addUniqueSubscriptionCode(this, newSub)
                refreshSummary()
                if (added) {
                    val lockLabel = if (boundDevice.isNotEmpty()) "ومربوط حصرياً بـ $boundDevice" else "(سيُربط تلقائياً بأول جهاز يسجل به)"
                    tvDevStatusBox.text = "✅ تم توليد الرمز الفريد ($finalCode - ${selectedTier.arabicName}) $lockLabel. اضغط رفع إلى Gist لنشره."
                } else {
                    tvDevStatusBox.text = msg
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showEditDeveloperInfoDialog() {
        val dev = GistRepository.getPayload(this).developerInfo
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 12)
        }
        val etName = EditText(this).apply {
            hint = "اسم المطور"
            setText(dev.name)
        }
        val etPhone = EditText(this).apply {
            hint = "رقم الهاتف / واتساب"
            setText(dev.phone)
        }
        val etTelegram = EditText(this).apply {
            hint = "معرف تيليجرام"
            setText(dev.telegram)
        }
        layout.addView(etName)
        layout.addView(etPhone)
        layout.addView(etTelegram)

        AlertDialog.Builder(this)
            .setTitle("تعديل معلومات المطور")
            .setView(layout)
            .setPositiveButton("حفظ") { _, _ ->
                val updatedDev = DeveloperInfo(
                    name = etName.text.toString().trim(),
                    phone = etPhone.text.toString().trim(),
                    whatsapp = etPhone.text.toString().trim(),
                    telegram = etTelegram.text.toString().trim(),
                    note = dev.note
                )
                GistRepository.updateDeveloperInfo(this, updatedDev)
                tvDevStatusBox.text =
                    "✅ تم تحديث معلومات المطور. اضغط رفع إلى Gist لحفظها سحابياً."
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun runLiveChannelsHealthCheck() {
        val payload = GistRepository.getPayload(this)
        val liveChannels = payload.channels.filter {
            it.streamUrl.isNotBlank() &&
                !it.streamUrl.contains("youtube.com", ignoreCase = true) &&
                !it.streamUrl.contains("youtu.be", ignoreCase = true)
        }
        if (liveChannels.isEmpty()) {
            tvDevStatusBox.text = "لا توجد قنوات بث مباشر غير يوتيوب للفحص."
            return
        }
        tvDevStatusBox.text = "⏳ جاري فحص ${liveChannels.size} قناة بث مباشر..."
        Thread {
            val client = okhttp3.OkHttpClient.Builder()
                .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            var okCount = 0
            val brokenNames = mutableListOf<String>()
            for (ch in liveChannels) {
                val ok = runCatching {
                    val req = okhttp3.Request.Builder()
                        .url(ch.streamUrl)
                        .header("User-Agent", "ExoPlayerLib/2.19.1")
                        .build()
                    client.newCall(req).execute().use { it.isSuccessful }
                }.getOrDefault(false)
                if (ok) okCount++ else brokenNames.add("${ch.number}-${ch.name}")
            }
            runOnUiThread {
                val summary = if (brokenNames.isEmpty()) {
                    "✅ جميع القنوات (${liveChannels.size}) تعمل بنجاح!"
                } else {
                    "✅ يعمل: $okCount  |  ⚠️ متوقف (${brokenNames.size}): ${brokenNames.take(6).joinToString("، ")}"
                }
                tvDevStatusBox.text = summary
            }
        }.start()
    }
}
