package com.almoheet.tv.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.almoheet.tv.BuildConfig
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository

class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences

    private lateinit var btnBackFromSettings: Button
    private lateinit var tvSettingsChannelStats: TextView

    // Player & Display Settings
    private lateinit var btnResizeMode: Button
    private lateinit var btnStreamQuality: Button
    private lateinit var btnAutoPlayToggle: Button
    private lateinit var btnBannerTimeout: Button
    private lateinit var btnClearFavorites: Button
    private lateinit var btnClearWatchHistory: Button
    private lateinit var btnHardwareDecoding: Button
    private lateinit var btnBufferMode: Button

    // Weather, Time & Subscription Settings
    private lateinit var btnTempUnit: Button
    private lateinit var btnTimeFormat: Button
    private lateinit var btnParentalPin: Button
    private lateinit var btnAppAbout: Button
    private lateinit var btnCheckAppUpdate: Button
    private lateinit var cardSubscriptionDetails: android.widget.LinearLayout
    private lateinit var tvSettingsSubPlan: TextView
    private lateinit var tvSettingsSubExpiry: TextView
    private lateinit var btnChangeOrLogoutSub: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        setContentView(R.layout.activity_settings)

        bindViews()
        refreshSettingsUi()
        setupListeners()
        btnResizeMode.requestFocus()
    }

    private fun bindViews() {
        btnBackFromSettings = findViewById(R.id.btnBackFromSettings)
        tvSettingsChannelStats = findViewById(R.id.tvSettingsChannelStats)

        btnResizeMode = findViewById(R.id.btnResizeMode)
        btnStreamQuality = findViewById(R.id.btnStreamQuality)
        btnAutoPlayToggle = findViewById(R.id.btnAutoPlayToggle)
        btnBannerTimeout = findViewById(R.id.btnBannerTimeout)
        btnClearFavorites = findViewById(R.id.btnClearFavorites)
        btnClearWatchHistory = findViewById(R.id.btnClearWatchHistory)
        btnHardwareDecoding = findViewById(R.id.btnHardwareDecoding)
        btnBufferMode = findViewById(R.id.btnBufferMode)

        btnTempUnit = findViewById(R.id.btnTempUnit)
        btnTimeFormat = findViewById(R.id.btnTimeFormat)
        btnParentalPin = findViewById(R.id.btnParentalPin)
        btnAppAbout = findViewById(R.id.btnAppAbout)
        btnCheckAppUpdate = findViewById(R.id.btnCheckAppUpdate)
        cardSubscriptionDetails = findViewById(R.id.cardSubscriptionDetails)
        tvSettingsSubPlan = findViewById(R.id.tvSettingsSubPlan)
        tvSettingsSubExpiry = findViewById(R.id.tvSettingsSubExpiry)
        btnChangeOrLogoutSub = findViewById(R.id.btnChangeOrLogoutSub)
    }

    private fun refreshSettingsUi() {
        val payload = GistRepository.getPayload(this)
        val favCount = prefs.getFavoriteChannelIds().size
        tvSettingsChannelStats.text =
            "${payload.channels.size} قنوات • $favCount في المفضلة ★"

        btnResizeMode.text = "أبعاد شاشة الفيديو: ${prefs.getVideoResizeModeLabel()}"
        btnStreamQuality.text = "جودة البث المفضلة: ${prefs.getStreamQualityLabel()}"
        btnAutoPlayToggle.text = if (prefs.isAutoPlayLastChannel()) {
            "التشغيل التلقائي لآخر قناة عند البدء: مفعل ✓"
        } else {
            "التشغيل التلقائي لآخر قناة عند البدء: متوقف"
        }
        btnBannerTimeout.text = "مدة ظهور شريط معلومات القناة: ${prefs.getBannerTimeoutLabel()}"
        btnClearFavorites.text = "مسح قائمة القنوات المفضلة ($favCount)"
        btnHardwareDecoding.text = "تسريع الأجهزة (Hardware Decoding): ${if (prefs.isHardwareDecodingEnabled()) "مفعل (MediaCodec)" else "متوقف"}"
        btnBufferMode.text = "وضع التخزين المؤقت: ${when (prefs.getBufferMode()) {
            "FAST" -> "سريع جداً (Fast)"
            "NORMAL" -> "متوازن (Normal)"
            else -> "فائق الثبات (Stable)"
        }}"
        btnParentalPin.text = "قفل الرقابة الأبوية (PIN): ${if (prefs.getParentalPin().isBlank()) "غير مفعل" else "مفعل (****)"}"
        btnAppAbout.text = "حول التطبيق والإصدار (AL MOHEET TV v${BuildConfig.VERSION_NAME})"

        btnTempUnit.text = if (prefs.getTempUnit() == "F") {
            "وحدة قياس الحرارة: فهرنهايت (°F)"
        } else {
            "وحدة قياس الحرارة: مئوية (°C)"
        }

        btnTimeFormat.text = if (prefs.is24HourFormat()) {
            "نظام عرض الوقت: 24 ساعة"
        } else {
            "نظام عرض الوقت: 12 ساعة (ص/م)"
        }

        val tier = prefs.getCurrentTier()
        tvSettingsSubPlan.text =
            "${tier.badgeIcon} الباقة الحالية: ${prefs.getSubscriptionPlanName()} (${prefs.getMaskedSubscriptionCode()})"
        tvSettingsSubExpiry.text =
            "صالحة حتى: ${prefs.getFormattedExpiryDate()}  •  المشترك: ${prefs.getSubscriberId().ifBlank { "محلي" }}  •  الجهاز: ${prefs.getDeviceId()}"
    }

    private fun setupListeners() {
        btnBackFromSettings.setOnClickListener {
            finish()
        }

        // Secret Developer Access: Clicking or Long-clicking the Channel Counter badge in Settings
        // prompts for the Developer PIN (2026) to open the Developer Gist Control Panel
        tvSettingsChannelStats.setOnClickListener {
            showDeveloperPinDialog()
        }
        tvSettingsChannelStats.setOnLongClickListener {
            showDeveloperPinDialog()
            true
        }

        // Cycle Video Aspect Ratio: 0 (Fit) -> 3 (Fill/Stretch) -> 4 (Zoom)
        btnResizeMode.setOnClickListener {
            val nextMode = when (prefs.getVideoResizeMode()) {
                0 -> 3
                3 -> 4
                else -> 0
            }
            prefs.setVideoResizeMode(nextMode)
            refreshSettingsUi()
        }

        // Cycle Stream Quality: AUTO -> HIGH -> MEDIUM -> LOW (capped by package tier)
        btnStreamQuality.setOnClickListener {
            val tier = prefs.getCurrentTier()
            val nextQuality = when (prefs.getStreamQuality()) {
                "AUTO" -> "HIGH"
                "HIGH" -> "MEDIUM"
                "MEDIUM" -> "LOW"
                else -> "AUTO"
            }
            prefs.setStreamQuality(nextQuality)
            if (prefs.getEffectiveStreamQuality() != nextQuality) {
                Toast.makeText(
                    this,
                    "🔒 باقتك (${tier.arabicName}) تدعم حتى ${tier.features.maxQualityLabel}",
                    Toast.LENGTH_SHORT
                ).show()
            }
            refreshSettingsUi()
        }

        // Toggle Auto-play last channel
        btnAutoPlayToggle.setOnClickListener {
            if (!prefs.getTierFeatures().allowAutoPlayLastChannel) {
                Toast.makeText(
                    this,
                    "🔒 ميزة التشغيل التلقائي متاحة للباقة الأساسية وما فوق",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            prefs.setAutoPlayLastChannel(!prefs.isAutoPlayLastChannel())
            refreshSettingsUi()
        }

        // Cycle Banner Timeout: 4s -> 8s -> 2s -> 0s (Hidden)
        btnBannerTimeout.setOnClickListener {
            val nextSec = when (prefs.getBannerTimeoutSeconds()) {
                4 -> 8
                8 -> 2
                2 -> 0
                else -> 4
            }
            prefs.setBannerTimeoutSeconds(nextSec)
            refreshSettingsUi()
        }

        // Clear Favorites
        btnClearFavorites.setOnClickListener {
            val count = prefs.getFavoriteChannelIds().size
            if (count == 0) {
                Toast.makeText(this, "قائمة المفضلة فارغة بالفعل", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            AlertDialog.Builder(this)
                .setTitle("مسح المفضلة")
                .setMessage("هل تريد إزالة جميع القنوات ($count) من قائمة المفضلة؟")
                .setPositiveButton("نعم، مسح الكل") { _, _ ->
                    prefs.clearAllFavorites()
                    refreshSettingsUi()
                    Toast.makeText(this, "تم مسح قائمة المفضلة", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }

        // Clear VOD Watch History
        btnClearWatchHistory.setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("مسح سجل المتابعة")
                .setMessage("هل تريد تصفير سجل متابعة الحلقات والأفلام المحفوظ؟")
                .setPositiveButton("نعم، مسح") { _, _ ->
                    prefs.clearAllVodProgress()
                    Toast.makeText(this, "تم مسح سجل المتابعة بنجاح", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("إلغاء", null)
                .show()
        }

        // Toggle Hardware Decoding
        btnHardwareDecoding.setOnClickListener {
            prefs.setHardwareDecodingEnabled(!prefs.isHardwareDecodingEnabled())
            refreshSettingsUi()
            Toast.makeText(this, "تم تحديث وضع تسريع الأجهزة", Toast.LENGTH_SHORT).show()
        }

        // Cycle Buffer Mode
        btnBufferMode.setOnClickListener {
            val next = when (prefs.getBufferMode()) {
                "FAST" -> "NORMAL"
                "NORMAL" -> "STABLE"
                else -> "FAST"
            }
            prefs.setBufferMode(next)
            refreshSettingsUi()
            Toast.makeText(this, "تم تحديث وضع التخزين المؤقت", Toast.LENGTH_SHORT).show()
        }

        // Parental Control PIN
        btnParentalPin.setOnClickListener {
            showParentalPinDialog()
        }

        // App About Dialog
        btnAppAbout.setOnClickListener {
            showAboutDialog()
        }

        // Check for App Updates
        btnCheckAppUpdate.setOnClickListener {
            com.almoheet.tv.data.AppUpdateManager.checkForUpdates(this)
        }

        // Toggle Temperature Unit (C / F)
        btnTempUnit.setOnClickListener {
            val nextUnit = if (prefs.getTempUnit() == "C") "F" else "C"
            prefs.setTempUnit(nextUnit)
            refreshSettingsUi()
        }

        // Toggle 12h / 24h Clock Format
        btnTimeFormat.setOnClickListener {
            prefs.set24HourFormat(!prefs.is24HourFormat())
            refreshSettingsUi()
        }

        // Change / Logout Subscription
        cardSubscriptionDetails.setOnClickListener {
            btnChangeOrLogoutSub.performClick()
        }

        btnChangeOrLogoutSub.setOnClickListener {
            val intent = Intent(this, WelcomeActivity::class.java)
            intent.putExtra("FORCE_WELCOME", true)
            startActivity(intent)
            finish()
        }
    }

    private fun showDeveloperPinDialog() {
        val etPin = EditText(this).apply {
            hint = "الرمز السري للمطور"
            setPadding(48, 28, 48, 28)
        }
        AlertDialog.Builder(this)
            .setTitle("🛠️ دخول المطور")
            .setView(etPin)
            .setPositiveButton("دخول") { _, _ ->
                val pin = etPin.text.toString().trim()
                if (pin == "2026" || pin.equals("ADMIN-2026", ignoreCase = true)) {
                    startActivity(Intent(this, DeveloperGistActivity::class.java))
                } else {
                    Toast.makeText(this, "الرمز غير صحيح", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showParentalPinDialog() {
        val etPin = EditText(this).apply {
            hint = "أدخل رمز PIN الجديد (4 أرقام) أو اتركهُ فارغاً للإلغاء"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            setPadding(48, 28, 48, 28)
        }
        AlertDialog.Builder(this)
            .setTitle("🔒 قفل الرقابة الأبوية")
            .setView(etPin)
            .setPositiveButton("حفظ") { _, _ ->
                val pin = etPin.text.toString().trim()
                prefs.setParentalPin(pin)
                refreshSettingsUi()
                Toast.makeText(this, if (pin.isBlank()) "تم إلغاء قفل الرقابة الأبوية" else "تم حفظ رمز الحماية بنجاح", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showAboutDialog() {
        AlertDialog.Builder(this)
            .setTitle("ℹ️ حول تطبيق AL MOHEET TV")
            .setMessage("الإصدار: v${BuildConfig.VERSION_NAME} (أندرويد تي في)\n\nتطبيق البث التلفزيوني والأفلام والمسلسلات الأقوى، المصمم خصيصاً ليمنحك تجربة سينمائية متكاملة بجودة 4K و FHD مع تشغيل فائق السرعة واستقرار تام.\n\nمعرف الجهاز: ${prefs.getDeviceId()}")
            .setPositiveButton("إغلاق", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        refreshSettingsUi()
    }
}
