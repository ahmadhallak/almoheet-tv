package com.almoheet.tv.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository
import com.almoheet.tv.model.GistDatabasePayload
import com.almoheet.tv.model.SubscriptionCode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class WelcomeActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private val clockHandler = Handler(Looper.getMainLooper())

    private lateinit var tvWelcomeClock: TextView
    private lateinit var tvDeviceIdBadge: TextView
    private lateinit var etSubscriptionCode: EditText
    private lateinit var tvActivationFeedback: TextView
    private lateinit var btnActivateCode: Button
    private lateinit var btnStartFreeTrial: Button
    private lateinit var btnRequestCodeDialog: Button

    private lateinit var tvDevName: TextView
    private lateinit var tvDevPhone: TextView
    private lateinit var tvDevTelegram: TextView
    private lateinit var welcomeShip: View
    private lateinit var welcomeSeaBack: View
    private lateinit var welcomeSeaFront: View
    private var welcomeMotionAnimator: ValueAnimator? = null

    private val clockRunnable = object : Runnable {
        override fun run() {
            val pattern = if (prefs.is24HourFormat()) {
                "HH:mm:ss  •  yyyy/MM/dd"
            } else {
                "hh:mm:ss a  •  yyyy/MM/dd"
            }
            val sdf = SimpleDateFormat(pattern, Locale.forLanguageTag("ar"))
            tvWelcomeClock.text = sdf.format(Date())
            clockHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)

        setContentView(R.layout.activity_welcome)
        bindViews()
        setupListeners()
        startOceanMotion()

        val initialPayload = GistRepository.getPayload(this)
        populateDeveloperInfo(initialPayload)

        GistRepository.syncFromGist(this) { payload ->
            populateDeveloperInfo(payload)
        }

        btnStartFreeTrial.requestFocus()
    }

    private fun bindViews() {
        tvWelcomeClock = findViewById(R.id.tvWelcomeClock)
        tvDeviceIdBadge = findViewById(R.id.tvDeviceIdBadge)
        etSubscriptionCode = findViewById(R.id.etSubscriptionCode)
        tvActivationFeedback = findViewById(R.id.tvActivationFeedback)
        btnActivateCode = findViewById(R.id.btnActivateCode)
        btnStartFreeTrial = findViewById(R.id.btnStartFreeTrial)
        btnRequestCodeDialog = findViewById(R.id.btnRequestCodeDialog)

        tvDevName = findViewById(R.id.tvDevName)
        tvDevPhone = findViewById(R.id.tvDevPhone)
        tvDevTelegram = findViewById(R.id.tvDevTelegram)
        welcomeShip = findViewById(R.id.welcomeShip)
        welcomeSeaBack = findViewById(R.id.welcomeSeaBack)
        welcomeSeaFront = findViewById(R.id.welcomeSeaFront)

        val deviceId = prefs.getDeviceId()
        tvDeviceIdBadge.text = "🛡️ معرف جهاز التلفاز (Device ID):  $deviceId"
        if (prefs.hasUsedFreeTrial()) {
            btnStartFreeTrial.text = "🎁 التجربة المجانية (مُستخدمة على هذا الجهاز)"
        }
    }

    private fun setupListeners() {
        btnActivateCode.setOnClickListener {
            val codeInput = etSubscriptionCode.text.toString().trim()
            if (codeInput.isEmpty()) {
                showFeedback("⚠️ يرجى إدخال رمز الاشتراك", true)
                etSubscriptionCode.requestFocus()
                return@setOnClickListener
            }

            // Secret Developer Code to open the Developer GitHub Gist Control Panel
            if (codeInput.equals("ADMIN-2026", ignoreCase = true)) {
                etSubscriptionCode.setText("")
                startActivity(Intent(this, DeveloperGistActivity::class.java))
                return@setOnClickListener
            }

            val myDeviceId = prefs.getDeviceId()

            // 1. Check if this code was already redeemed & expired locally (prevents infinite renewal)
            if (prefs.isCodeAlreadyExpiredLocally(codeInput)) {
                showFeedback("⛔ انتهت صلاحية هذا الرمز مسبقاً على هذا الجهاز ولا يمكن إعادة تفعيله", true)
                return@setOnClickListener
            }

            // 2. Check if it is a Smart Device-Bound Code (MHT-<TIER>-<DAYS>-<NONCE>-<SIG> or legacy MHT-<DAYS>-<SIG>)
            val (smartSub, isWrongDeviceSig) = prefs.verifySmartDeviceCode(codeInput)
            if (smartSub != null) {
                // If the code also exists in Gist, honor any admin revocation or cloud expiry
                val cloudOverride = GistRepository.findSubscriptionCode(this, codeInput)
                if (cloudOverride != null && !cloudOverride.isActive) {
                    showFeedback("⛔ تم إيقاف هذا الرمز من قبل الإدارة", true)
                    return@setOnClickListener
                }
                val finalSub = if (cloudOverride != null) {
                    smartSub.copy(
                        planName = cloudOverride.planName.ifBlank { smartSub.planName },
                        expiresAtMs = cloudOverride.expiresAtMs,
                        activatedAtMs = cloudOverride.activatedAtMs
                    )
                } else smartSub

                if (finalSub.expiresAtMs > 0L && finalSub.expiresAtMs <= System.currentTimeMillis()) {
                    showFeedback("⛔ انتهت صلاحية هذا الرمز ولا يمكن إعادة استخدامه", true)
                    return@setOnClickListener
                }

                prefs.activateSubscriptionCode(finalSub)
                val tier = finalSub.resolvedTier()
                Toast.makeText(
                    this,
                    "${tier.badgeIcon} تم تفعيل ${finalSub.planName} (${tier.features.maxQualityLabel}) على جهازك ($myDeviceId)",
                    Toast.LENGTH_SHORT
                ).show()
                navigateToHome()
                return@setOnClickListener
            } else if (isWrongDeviceSig) {
                showFeedback(
                    "⛔ رمز الاشتراك هذا مخصص لجهاز تلفاز واحد فقط ومربوط بجهاز آخر ولا يعمل على جهازك ($myDeviceId)",
                    true
                )
                return@setOnClickListener
            }

            // 3. Check Gist Database Subscription Codes (with strict Single-Device Lock verification)
            val matchedSub = GistRepository.findSubscriptionCode(this, codeInput)
            if (matchedSub != null) {
                verifyAndActivateGistSub(matchedSub, myDeviceId)
            } else {
                // Sync fresh from Gist in case the developer just added the code seconds ago
                showFeedback("⏳ جاري التحقق من الرمز عبر السحابة...", false)
                GistRepository.syncFromGist(this, forceNetwork = true) {
                    val freshMatch = GistRepository.findSubscriptionCode(this, codeInput)
                    if (freshMatch != null) {
                        verifyAndActivateGistSub(freshMatch, myDeviceId)
                    } else {
                        showFeedback("❌ رمز الاشتراك غير صحيح أو غير مسجل", true)
                    }
                }
            }
        }

        btnStartFreeTrial.setOnClickListener {
            val myDeviceId = prefs.getDeviceId()
            if (prefs.hasUsedFreeTrial()) {
                showFeedback(
                    "⚠️ تم استهلاك التجربة المجانية (3 أيام) مسبقاً على هذا الجهاز ($myDeviceId)",
                    true
                )
                return@setOnClickListener
            }
            prefs.activateFreeTrial()
            Toast.makeText(
                this,
                "🎁 تم تفعيل التجربة المجانية لمدة 3 أيام",
                Toast.LENGTH_SHORT
            ).show()
            navigateToHome()
        }

        btnRequestCodeDialog.setOnClickListener {
            val payload = GistRepository.getPayload(this)
            val dev = payload.developerInfo
            val myDeviceId = prefs.getDeviceId()

            AlertDialog.Builder(this)
                .setTitle("📲 طلب رمز اشتراك لجهازك")
                .setMessage(
                    "🛡️ معرف جهاز التلفاز (Device ID):\n" +
                        "$myDeviceId\n\n" +
                        "📦 الباقات المتوفرة (جهاز واحد لكل رمز):\n" +
                        "⭐ الأساسية (30 يوم): بث FHD + مسلسلات + أطفال\n" +
                        "🏅 الذهبية (180 يوم): بث 4K + كل المكتبة + سيرفر احتياطي\n" +
                        "👑 الملكية VIP (365 يوم): 4K UHD+ غير محدود + خصوصية كاملة\n\n" +
                        "أرسل معرف الجهاز أعلاه للمطور للحصول على كود مخصص لجهازك:\n" +
                        "👤 المطور: ${dev.name}\n" +
                        "📞 الهاتف / واتساب: ${dev.phone}\n" +
                        "✈️ تيليجرام: ${dev.telegram}"
                )
                .setNegativeButton("إغلاق", null)
                .show()
        }
    }

    private fun verifyAndActivateGistSub(sub: SubscriptionCode, myDeviceId: String) {
        if (!sub.isActive) {
            showFeedback("⛔ تم إيقاف أو إلغاء هذا الرمز من قبل الإدارة", true)
            return
        }
        if ((sub.expiresAtMs > 0L && sub.expiresAtMs <= System.currentTimeMillis()) ||
            prefs.isCodeAlreadyExpiredLocally(sub.code)
        ) {
            showFeedback("⛔ انتهت صلاحية هذا الرمز مسبقاً ولا يمكن إعادة استخدامه", true)
            return
        }
        if (!GistRepository.isSubscriptionAllowedOnDevice(sub, myDeviceId)) {
            showFeedback(
                "⛔ هذا الرمز مخصص لجهاز واحد فقط ومربوط بجهاز آخر (${sub.boundDeviceId}) ولا يعمل على جهازك ($myDeviceId)",
                true
            )
            return
        }
        // Claim/bind this code exclusively to this device on first login
        val claimedSub = GistRepository.claimSubscriptionOnDevice(this, sub, myDeviceId)
        prefs.activateSubscriptionCode(claimedSub)
        val tier = claimedSub.resolvedTier()
        Toast.makeText(
            this,
            "${tier.badgeIcon} تم تفعيل ${claimedSub.planName} (${tier.features.maxQualityLabel}) على جهازك",
            Toast.LENGTH_SHORT
        ).show()
        navigateToHome()
    }

    private fun populateDeveloperInfo(payload: GistDatabasePayload) {
        val dev = payload.developerInfo
        tvDevName.text = "👤 المطور: ${dev.name}"
        tvDevPhone.text = "📞 التواصل والواتساب: ${dev.phone}"
        tvDevTelegram.text = "✈️ تيليجرام: ${dev.telegram}"
    }

    private fun showFeedback(msg: String, isError: Boolean) {
        tvActivationFeedback.visibility = View.VISIBLE
        tvActivationFeedback.text = msg
        tvActivationFeedback.setTextColor(
            getColor(if (isError) R.color.accent_danger else R.color.accent_gold)
        )
    }

    private fun navigateToHome() {
        val intent = Intent(this, HomeActivity::class.java)
        startActivity(intent)
        finish()
    }

    private fun startOceanMotion() {
        val density = resources.displayMetrics.density
        welcomeMotionAnimator?.cancel()
        welcomeMotionAnimator = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = 5200L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                val slow = Math.sin(t.toDouble()).toFloat()
                val quick = Math.sin((t * 1.35f).toDouble()).toFloat()
                welcomeShip.translationY = -5f * density * slow
                welcomeShip.rotation = 1.8f * slow
                welcomeSeaBack.translationX = 10f * density * slow
                welcomeSeaFront.translationX = -14f * density * quick
            }
            start()
        }
    }

    override fun onResume() {
        super.onResume()
        clockHandler.post(clockRunnable)
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(clockRunnable)
    }

    override fun onDestroy() {
        welcomeMotionAnimator?.cancel()
        welcomeMotionAnimator = null
        super.onDestroy()
    }
}
