package com.almoheet.tv.ui

import android.animation.ValueAnimator
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.ImageView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.AppUpdateManager

/**
 * Animated launch screen. Shown on EVERY app start, featuring independent ship bobbing
 * and sea wave drifting animations for a gorgeous cinematic effect.
 */
class SplashActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private var shipView: ImageView? = null
    private var seaView: ImageView? = null
    private var backWaveView: ImageView? = null
    private var frontWaveView: ImageView? = null
    private var shipAnimator: ValueAnimator? = null
    private var seaAnimator: ValueAnimator? = null
    private var backWaveAnimator: ValueAnimator? = null
    private var frontWaveAnimator: ValueAnimator? = null
    private var routeStarted = false
    private val router = Handler(Looper.getMainLooper())

    private companion object {
        const val SPLASH_DURATION_MS = 1800L
    }

    private val routeRunnable = Runnable { route() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        setContentView(R.layout.activity_splash)

        shipView = findViewById(R.id.splashShip)
        seaView = findViewById(R.id.splashSea)
        backWaveView = findViewById(R.id.splashWaveBack)
        frontWaveView = findViewById(R.id.splashWaveFront)
        startAnimations()

        // Pre-load database payload in background during splash screen for instant dashboard loading
        kotlin.concurrent.thread(start = true) {
            com.almoheet.tv.data.GistRepository.getPayload(this)
        }

        router.postDelayed(routeRunnable, SPLASH_DURATION_MS)
    }

    private fun route() {
        if (routeStarted || isFinishing) return
        routeStarted = true

        AppUpdateManager.enforceMinimumVersion(this) {
            routeAfterUpdateCheck()
        }
    }

    private fun routeAfterUpdateCheck() {
        val target = when {
            prefs.isSubscriptionActive() -> HomeActivity::class.java
            !prefs.hasUsedFreeTrial() -> {
                prefs.activateFreeTrial()
                Toast.makeText(
                    this,
                    "🎁 مرحباً بك في المحيط TV! تم تفعيل التجربة المجانية (3 أيام) تلقائياً",
                    Toast.LENGTH_LONG
                ).show()
                HomeActivity::class.java
            }
            else -> WelcomeActivity::class.java
        }
        startActivity(Intent(this, target))
        finish()
    }

    /** Animates the ship bobbing and rocking independently while the sea drifts with waves. */
    private fun startAnimations() {
        val ship = shipView ?: return
        val sea = seaView ?: return
        val density = resources.displayMetrics.density
        val floatPx = 8f * density
        val tiltDeg = 3.5f

        shipAnimator?.cancel()
        shipAnimator = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = 2400L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                val s = Math.sin(t.toDouble()).toFloat()
                ship.translationY = -floatPx * s
                ship.rotation = tiltDeg * s
                ship.scaleX = 1f + (0.012f * s)
                ship.scaleY = 1f + (0.012f * s)
            }
            start()
        }

        seaAnimator?.cancel()
        seaAnimator = ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = 4300L
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                val s2 = Math.sin(t.toDouble()).toFloat()
                sea.translationX = 12f * density * s2
                sea.scaleX = 1.02f + (0.012f * s2)
            }
            start()
        }

        backWaveAnimator?.cancel()
        backWaveAnimator = createWaveAnimator(backWaveView, 18f * density, 5600L, 0.7f)
        backWaveAnimator?.start()

        frontWaveAnimator?.cancel()
        frontWaveAnimator = createWaveAnimator(frontWaveView, 24f * density, 3600L, -0.9f)
        frontWaveAnimator?.start()

        ship.alpha = 0f
        ship.scaleX = 0.9f
        ship.scaleY = 0.9f
        ship.animate()
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .setDuration(650L)
            .setInterpolator(android.view.animation.DecelerateInterpolator())
            .start()
    }

    private fun createWaveAnimator(
        view: ImageView?,
        amplitude: Float,
        durationMs: Long,
        phase: Float
    ): ValueAnimator {
        return ValueAnimator.ofFloat(0f, (2 * Math.PI).toFloat()).apply {
            duration = durationMs
            repeatCount = ValueAnimator.INFINITE
            interpolator = android.view.animation.LinearInterpolator()
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                val wave = Math.sin(t.toDouble() + phase).toFloat()
                view?.translationX = amplitude * wave
                view?.scaleX = 1.03f + (0.01f * wave)
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        router.removeCallbacks(routeRunnable)
        shipAnimator?.cancel()
        seaAnimator?.cancel()
        backWaveAnimator?.cancel()
        frontWaveAnimator?.cancel()
        shipAnimator = null
        seaAnimator = null
        backWaveAnimator = null
        frontWaveAnimator = null
    }
}
