package com.almoheet.tv.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository
import com.almoheet.tv.data.WeatherService
import com.almoheet.tv.model.GistDatabasePayload
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

class HomeActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private val clockHandler = Handler(Looper.getMainLooper())

    private lateinit var weatherPill: LinearLayout
    private lateinit var tvWeatherEmoji: TextView
    private lateinit var tvCityAndTemp: TextView
    private lateinit var tvWeatherCondition: TextView

    private lateinit var tvCurrentTime: TextView
    private lateinit var tvCurrentDate: TextView

    private lateinit var subscriptionPill: LinearLayout
    private lateinit var tvSubStatusTitle: TextView
    private lateinit var tvSubExpirySmall: TextView
    private lateinit var btnOpenSettings: LinearLayout
    private lateinit var btnOpenSearch: LinearLayout
    private lateinit var sectionsContainer: View
    private lateinit var ambientGlowOverlay: View

    private lateinit var cardLiveTv: LinearLayout
    private lateinit var cardSeries: LinearLayout
    private lateinit var cardMovies: LinearLayout
    private lateinit var cardSports: LinearLayout
    private lateinit var cardKids: LinearLayout

    private lateinit var tvLiveChannelCount: TextView
    private lateinit var tvLastWatchedChannel: TextView
    private lateinit var btnResumeWatching: TextView
    private lateinit var tvSeriesCount: TextView
    private lateinit var tvMoviesCount: TextView
    private lateinit var tvSportsCount: TextView
    private lateinit var tvKidsCount: TextView

    private var didCheckAutoStart = false

    private val timeRunnable = object : Runnable {
        override fun run() {
            val now = Date()
            val arLocale = Locale.forLanguageTag("ar")
            val timePattern = if (prefs.is24HourFormat()) "HH:mm:ss" else "hh:mm:ss a"
            val timeFormat = SimpleDateFormat(timePattern, arLocale)
            val dateFormat = SimpleDateFormat("EEEE، d MMMM yyyy", arLocale)
            tvCurrentTime.text = timeFormat.format(now)
            tvCurrentDate.text = dateFormat.format(now)
            clockHandler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.almoheet.tv.data.SecurityUtils.applyWindowProtection(this)
        prefs = AppPreferences(this)

        if (!prefs.isSubscriptionActive()) {
            startActivity(Intent(this, WelcomeActivity::class.java))
            finish()
            return
        }

        setContentView(R.layout.activity_home)
        bindViews()
        setupFocusAnimations()
        setupClickListeners()

        sectionsContainer.alpha = 0f
        sectionsContainer.translationY = 24f
        sectionsContainer.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(260)
            .start()

        checkLocationAndLoadWeather()

        val payload = GistRepository.getPayload(this)
        updateSectionCounts(payload)

        GistRepository.syncFromGist(this) { syncedPayload ->
            updateSectionCounts(syncedPayload)
            verifyDeviceLockCompliance(syncedPayload)
        }

        cardLiveTv.requestFocus()

        if (!didCheckAutoStart && prefs.isAutoPlayLastChannel() && prefs.getTierFeatures().allowAutoPlayLastChannel) {
            didCheckAutoStart = true
            startActivity(Intent(this, LivePlayerActivity::class.java))
        }
    }

    private fun bindViews() {
        weatherPill = findViewById(R.id.weatherPill)
        tvWeatherEmoji = findViewById(R.id.tvWeatherEmoji)
        tvCityAndTemp = findViewById(R.id.tvCityAndTemp)
        tvWeatherCondition = findViewById(R.id.tvWeatherCondition)

        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvCurrentDate = findViewById(R.id.tvCurrentDate)

        subscriptionPill = findViewById(R.id.subscriptionPill)
        tvSubStatusTitle = findViewById(R.id.tvSubStatusTitle)
        tvSubExpirySmall = findViewById(R.id.tvSubExpirySmall)
        btnOpenSettings = findViewById(R.id.btnOpenSettings)
        btnOpenSearch = findViewById(R.id.btnOpenSearch)
        sectionsContainer = findViewById(R.id.sectionsContainer)
        ambientGlowOverlay = findViewById(R.id.ambientGlowOverlay)

        cardLiveTv = findViewById(R.id.cardLiveTv)
        cardSeries = findViewById(R.id.cardSeries)
        cardMovies = findViewById(R.id.cardMovies)
        cardSports = findViewById(R.id.cardSports)
        cardKids = findViewById(R.id.cardKids)

        tvLiveChannelCount = findViewById(R.id.tvLiveChannelCount)
        tvLastWatchedChannel = findViewById(R.id.tvLastWatchedChannel)
        btnResumeWatching = findViewById(R.id.btnResumeWatching)
        tvSeriesCount = findViewById(R.id.tvSeriesCount)
        tvMoviesCount = findViewById(R.id.tvMoviesCount)
        tvSportsCount = findViewById(R.id.tvSportsCount)
        tvKidsCount = findViewById(R.id.tvKidsCount)
    }

    private fun setupFocusAnimations() {
        val focusableCards = listOf(
            cardLiveTv,
            cardSeries,
            cardMovies,
            cardSports,
            cardKids,
            btnResumeWatching,
            btnOpenSettings,
            btnOpenSearch,
            subscriptionPill
        )
        // Subtle ambient tint per focused section (kept very low alpha so it
        // never shows as a coloured frame through the gaps between tiles)
        val glowColors = mapOf(
            R.id.cardLiveTv to 0x0C6E1024,
            R.id.cardSeries to 0x0C1E3E7A,
            R.id.cardMovies to 0x0C3A2878,
            R.id.cardSports to 0x0C0E5A3E,
            R.id.cardKids to 0x0C6E4416
        )
        for (card in focusableCards) {
            card.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.04f else 1.0f
                val elevationZ = if (hasFocus) 22f else 0f
                val rotX = if (hasFocus) -2.5f else 0f
                v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .rotationX(rotX)
                    .translationZ(elevationZ)
                    .setDuration(160)
                    .start()
                if (hasFocus) {
                    val targetGlow = glowColors[v.id]
                    if (targetGlow != null) {
                        ambientGlowOverlay.setBackgroundColor(targetGlow)
                    }
                }
            }
        }
    }

    private fun setupClickListeners() {
        cardLiveTv.setOnClickListener {
            startActivity(Intent(this, LivePlayerActivity::class.java))
        }

        btnResumeWatching.setOnClickListener {
            openLatestVodResume()
        }

        cardSeries.setOnClickListener {
            if (!prefs.getTierFeatures().allowSeries) {
                showTierLockedDialog("مكتبة المسلسلات", "الباقة الأساسية أو الذهبية أو الملكية")
                return@setOnClickListener
            }
            openCatalogSection("series", "المسلسلات")
        }

        cardMovies.setOnClickListener {
            if (!prefs.getTierFeatures().allowMovies) {
                showTierLockedDialog("مكتبة الأفلام 4K", "الباقة الذهبية أو الملكية VIP")
                return@setOnClickListener
            }
            openCatalogSection("movies", "الأفلام")
        }

        cardSports.setOnClickListener {
            if (!prefs.getTierFeatures().allowSportsVod) {
                showTierLockedDialog("مكتبة الرياضة", "الباقة الذهبية أو الملكية VIP")
                return@setOnClickListener
            }
            openCatalogSection("sports", "الرياضة")
        }

        cardKids.setOnClickListener {
            if (!prefs.getTierFeatures().allowKids) {
                showTierLockedDialog("قسم الأطفال", "الباقة الأساسية أو أعلى")
                return@setOnClickListener
            }
            openCatalogSection("kids", "الأطفال")
        }

        btnOpenSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        btnOpenSearch.setOnClickListener {
            startActivity(Intent(this, SearchActivity::class.java))
        }

        subscriptionPill.setOnClickListener {
            showSubscriptionDetailsDialog()
        }

        weatherPill.setOnClickListener {
            refreshWeather()
        }
    }

    private fun openCatalogSection(sectionKey: String, sectionTitle: String) {
        val intent = Intent(this, MediaCatalogActivity::class.java).apply {
            putExtra("SECTION_KEY", sectionKey)
            putExtra("SECTION_TITLE", sectionTitle)
        }
        startActivity(intent)
    }

    private fun updateSectionCounts(payload: GistDatabasePayload) {
        val favCount = prefs.getFavoriteChannelIds().size
        tvLiveChannelCount.text = if (favCount > 0) {
            "${payload.channels.size} قناة  •  $favCount مفضلة ★"
        } else {
            "${payload.channels.size} قناة"
        }

        val lastId = prefs.getLastChannelId()
        val lastCh = payload.channels.firstOrNull { it.id == lastId } ?: payload.channels.firstOrNull()
        if (lastCh != null) {
            tvLastWatchedChannel.text = "▶ متابعة: ${lastCh.name} (${lastCh.number})"
        }

        val latestVod = findLatestVodWithProgress(payload)
        if (latestVod != null) {
            val positionMs = prefs.getVodProgress(latestVod.streamUrl).second
            val durationMs = prefs.getVodDurationMs(latestVod.streamUrl)
            val percent = if (durationMs > 0L) {
                ((positionMs * 100L) / durationMs).toInt().coerceIn(1, 99)
            } else {
                0
            }
            btnResumeWatching.visibility = View.VISIBLE
            btnResumeWatching.text = if (percent > 0) {
                "▶ متابعة ${latestVod.title} • $percent%"
            } else {
                "▶ متابعة ${latestVod.title}"
            }
        } else {
            btnResumeWatching.visibility = View.GONE
        }

        val seriesItems = payload.mediaItems.filter { it.section == "series" }
        val moviesItems = payload.mediaItems.filter { it.section == "movies" }
        val sportsItems = payload.mediaItems.filter { it.section == "sports" }
        val kidsItems = payload.mediaItems.filter { it.section == "kids" }

        val seriesActive = seriesItems.count { prefs.hasVodProgress(it.streamUrl) }
        val moviesActive = moviesItems.count { prefs.hasVodProgress(it.streamUrl) }
        val kidsActive = kidsItems.count { prefs.hasVodProgress(it.streamUrl) }

        tvSeriesCount.text = when {
            seriesActive > 0 -> "${seriesItems.size} عمل • $seriesActive قيد المشاهدة ▶"
            seriesItems.isNotEmpty() -> "${seriesItems.size} عمل • FHD / 4K"
            else -> "SERIES • FHD"
        }
        tvMoviesCount.text = when {
            moviesActive > 0 -> "${moviesItems.size} فيلم • $moviesActive قيد المشاهدة ▶"
            moviesItems.isNotEmpty() -> "${moviesItems.size} فيلم • CINEMA 4K"
            else -> "CINEMA 4K"
        }
        tvSportsCount.text = if (sportsItems.isNotEmpty()) "${sportsItems.size} بث • SPORTS HD" else "SPORTS HD"
        tvKidsCount.text = when {
            kidsActive > 0 -> "${kidsItems.size} عرض • $kidsActive قيد المشاهدة ▶"
            kidsItems.isNotEmpty() -> "${kidsItems.size} عرض • KIDS ZONE"
            else -> "KIDS ZONE"
        }
    }

    private fun refreshSubscriptionHeader() {
        val tier = prefs.getCurrentTier()
        val expiryMs = prefs.getExpiryTimeMillis()
        val remainingMs = (expiryMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val days = TimeUnit.MILLISECONDS.toDays(remainingMs)
        val hours = TimeUnit.MILLISECONDS.toHours(remainingMs) % 24

        if (tier == com.almoheet.tv.model.SubscriptionTier.TRIAL) {
            tvSubStatusTitle.text = "${tier.badgeIcon} تجربة مجانية"
            tvSubExpirySmall.text = "متبقي ${days}ي و ${hours}س • ${tier.features.maxQualityLabel}"
        } else {
            val masked = prefs.getMaskedSubscriptionCode()
            tvSubStatusTitle.text = "${tier.badgeIcon} ${tier.arabicName}"
            tvSubExpirySmall.text = "متبقي ${days + 1} يوم • $masked"
        }
    }

    private fun findLatestVodWithProgress(payload: GistDatabasePayload): com.almoheet.tv.model.MediaItem? {
        val lastKey = prefs.getLastVodStreamKey()
        val exact = payload.mediaItems.firstOrNull { it.streamUrl == lastKey && prefs.hasVodProgress(it.streamUrl) }
        return exact ?: payload.mediaItems.firstOrNull { prefs.hasVodProgress(it.streamUrl) }
    }

    private fun openLatestVodResume() {
        val payload = GistRepository.getPayload(this)
        val item = findLatestVodWithProgress(payload) ?: return
        val (episodeIndex, positionMs) = prefs.getVodProgress(item.streamUrl)
        val playlistId = com.almoheet.tv.data.YouTubeChannelEngine.extractPlaylistId(item.streamUrl)
        if (!playlistId.isNullOrBlank()) {
            startActivity(Intent(this, SeriesDetailsActivity::class.java).apply {
                putExtra("STREAM_URL", item.streamUrl)
                putExtra("SERIES_TITLE", item.title)
                putExtra("SERIES_DESC", item.description)
                putExtra("SERIES_POSTER", item.posterUrl)
            })
        } else {
            startActivity(Intent(this, LivePlayerActivity::class.java).apply {
                putExtra("CUSTOM_STREAM_URL", item.streamUrl)
                putExtra("CUSTOM_STREAM_TITLE", item.title)
                putExtra("EPISODE_INDEX", episodeIndex)
                putExtra("START_OFFSET_SEC", positionMs / 1000L)
            })
        }
    }

    private fun verifyDeviceLockCompliance(payload: GistDatabasePayload) {
        if (prefs.getSubscriptionType() != "VIP") return
        val activeCode = prefs.getSubscriptionCode().trim()
        if (activeCode.isEmpty()) return

        val matchedSub = payload.subscriptionCodes.firstOrNull {
            it.code.equals(activeCode, ignoreCase = true)
        } ?: return

        val myDeviceId = prefs.getDeviceId()
        if (!GistRepository.isSubscriptionAllowedOnDevice(matchedSub, myDeviceId)) {
            prefs.logoutSubscription()
            val reason = when {
                !matchedSub.isActive -> "⛔ تم إيقاف هذا الاشتراك من قبل الإدارة"
                matchedSub.expiresAtMs in 1..System.currentTimeMillis() -> "⛔ انتهت صلاحية هذا الاشتراك"
                else -> "⛔ هذا الرمز مخصص لجهاز واحد فقط ومربوط بجهاز آخر (${matchedSub.boundDeviceId})"
            }
            android.widget.Toast.makeText(
                this,
                reason,
                android.widget.Toast.LENGTH_LONG
            ).show()
            startActivity(Intent(this, WelcomeActivity::class.java))
            finish()
        }
    }

    private fun showTierLockedDialog(sectionTitle: String, requiredPlan: String) {
        AlertDialog.Builder(this)
            .setTitle("🔒 ميزة مخصصة للباقات الأعلى")
            .setMessage(
                "قسم «$sectionTitle» غير متاح في باقتك الحالية (${prefs.getCurrentTier().arabicName}).\n\n" +
                    "✨ يتوفر هذا القسم في: $requiredPlan\n\n" +
                    "يمكنك ترقية اشتراكك بإدخال رمز باقة أعلى."
            )
            .setPositiveButton("🔑 إدخال رمز ترقية") { _, _ ->
                val intent = Intent(this, WelcomeActivity::class.java)
                intent.putExtra("FORCE_WELCOME", true)
                startActivity(intent)
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showSubscriptionDetailsDialog() {
        val payload = GistRepository.getPayload(this)
        val dev = payload.developerInfo
        val myDeviceId = prefs.getDeviceId()
        val tier = prefs.getCurrentTier()
        val featuresText = tier.features.featureSummaryArabic.joinToString("\n") { "  ✓ $it" }

        AlertDialog.Builder(this)
            .setTitle("${tier.badgeIcon} معلومات الاشتراك والخصوصية")
            .setMessage(
                "• الباقة: ${prefs.getSubscriptionPlanName()}\n" +
                    "• معرف المشترك الخاص: ${prefs.getSubscriberId().ifBlank { "محلي" }}\n" +
                    "• الرمز (مقنّع للخصوصية): ${prefs.getMaskedSubscriptionCode()}\n" +
                    "• صالح حتى: ${prefs.getFormattedExpiryDate()}\n" +
                    "• 🛡️ الجهاز المحمي (جهاز واحد): $myDeviceId\n\n" +
                    "✨ ميزات باقتك الحالية:\n$featuresText\n\n" +
                    "👨‍💻 المطور:\n" +
                    "• ${dev.name} | ${dev.phone} | ${dev.telegram}"
            )
            .setPositiveButton("الإعدادات") { _, _ ->
                startActivity(Intent(this, SettingsActivity::class.java))
            }
            .setNeutralButton("تغيير الاشتراك") { _, _ ->
                val intent = Intent(this, WelcomeActivity::class.java)
                intent.putExtra("FORCE_WELCOME", true)
                startActivity(intent)
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun checkLocationAndLoadWeather() {
        refreshWeather()
        if (ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION),
                1001
            )
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1001) {
            refreshWeather()
        }
    }

    private fun refreshWeather() {
        WeatherService.fetchWeatherAndCity(this) { state ->
            tvWeatherEmoji.text = state.iconEmoji
            val tempDisplay = if (prefs.getTempUnit() == "F") {
                val f = (state.tempCelsius * 9.0 / 5.0 + 32.0).roundToInt()
                "${f}°F"
            } else {
                "${state.tempCelsius}°C"
            }
            tvCityAndTemp.text = "${state.city} • $tempDisplay"
            tvWeatherCondition.text = state.conditionText
        }
    }

    override fun onResume() {
        super.onResume()
        clockHandler.post(timeRunnable)
        refreshSubscriptionHeader()
        refreshWeather()
        updateSectionCounts(GistRepository.getPayload(this))
        GistRepository.syncFromGist(this) { syncedPayload ->
            updateSectionCounts(syncedPayload)
            verifyDeviceLockCompliance(syncedPayload)
        }
    }

    override fun onPause() {
        super.onPause()
        clockHandler.removeCallbacks(timeRunnable)
    }

}
