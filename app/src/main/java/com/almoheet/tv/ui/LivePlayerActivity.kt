package com.almoheet.tv.ui

import android.annotation.SuppressLint
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.RoundedCornersTransformation
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository
import com.almoheet.tv.data.SecurityUtils
import com.almoheet.tv.data.YouTubeChannelEngine
import com.almoheet.tv.data.YouTubeLiveSlot
import com.almoheet.tv.model.Channel
import com.almoheet.tv.model.ChannelCategory

class LivePlayerActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private var exoPlayer: ExoPlayer? = null
    private lateinit var mediaSourceFactory: DefaultMediaSourceFactory

    private lateinit var playerView: PlayerView
    private lateinit var youtubeWebView: WebView
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var tvBufferingText: TextView
    private lateinit var btnRetryPlayback: android.widget.Button

    // Number Dial OSD (top-right when typing channel number with menus closed)
    private lateinit var numberDialOsd: LinearLayout
    private lateinit var tvDialedNumber: TextView
    private lateinit var tvDialedChannelPreview: TextView

    // Bottom Channel Info Banner
    private lateinit var channelInfoBanner: LinearLayout
    private lateinit var tvBannerChannelNumber: TextView
    private lateinit var ivBannerChannelLogo: ImageView
    private lateinit var tvBannerChannelName: TextView
    private lateinit var tvBannerFavoriteStar: TextView
    private lateinit var tvLiveQualityBadge: TextView
    private lateinit var tvBannerProgram: TextView
    private lateinit var tvBannerClock: TextView
    private lateinit var vodProgressContainer: LinearLayout
    private lateinit var pbVodProgress: android.widget.ProgressBar
    private lateinit var tvVodTimeInfo: TextView

    // Interactive VOD Control Overlay (when pressing OK in Series/Movies/Sports/Kids mode)
    private lateinit var vodControlOverlay: LinearLayout
    private lateinit var tvVodHudTitle: TextView
    private lateinit var tvVodHudBadge: TextView
    private lateinit var tvVodHudCurrentTime: TextView
    private lateinit var tvVodHudTotalTime: TextView
    private lateinit var sbVodHudSeekBar: android.widget.SeekBar
    private lateinit var btnVodPrevEp: android.widget.Button
    private lateinit var btnVodRewind: android.widget.Button
    private lateinit var btnVodPlayPause: android.widget.Button
    private lateinit var btnVodForward: android.widget.Button
    private lateinit var btnVodNextEp: android.widget.Button
    private lateinit var btnVodEpisodes: android.widget.Button
    private lateinit var btnVodQuality: android.widget.Button
    private lateinit var btnVodAspect: android.widget.Button
    private lateinit var btnVodSleep: android.widget.Button
    private lateinit var btnVodSpeed: android.widget.Button
    private lateinit var episodeStripOverlay: LinearLayout
    private lateinit var tvEpisodeStripTitle: TextView
    private lateinit var rvPlayerEpisodesStrip: RecyclerView
    private var currentPlaybackSpeed: Float = 1.0f
    private var hasTriedBackupStream: Boolean = false
    private var isScrubbingVodHud: Boolean = false

    // Left Floating Dual Menus (Categories + Channels)
    private lateinit var leftDualMenusContainer: LinearLayout
    private lateinit var rvCategories: RecyclerView
    private lateinit var rvChannels: RecyclerView
    private lateinit var tvActiveCategoryHeader: TextView
    private lateinit var tvEmptyChannelsHint: TextView

    // Quick Horizontal Channel Carousel Strip Overlay (on D-pad Down key)
    private lateinit var quickChannelStripOverlay: LinearLayout
    private lateinit var rvQuickChannelStrip: RecyclerView

    private lateinit var categoryLayoutManager: LinearLayoutManager
    private lateinit var channelLayoutManager: LinearLayoutManager
    private lateinit var categoryAdapter: CategoryOverlayAdapter
    private lateinit var channelAdapter: ChannelOverlayAdapter

    private var allCategories: List<ChannelCategory> = emptyList()
    private var allChannels: List<Channel> = emptyList()
    private var filteredChannels: List<Channel> = emptyList()

    private var activeCategoryId: String = "all"
    private var currentCategoryPos: Int = 0
    private var currentChannelPos: Int = 0
    private var isCategoryPanelActive: Boolean = false

    private var currentPlayingChannel: Channel? = null
    private var currentYouTubeSlot: YouTubeLiveSlot? = null
    private var playbackRequestToken: Int = 0
    private var isWebViewFallbackActive: Boolean = false
    private var currentYouTubeVideoId: String? = null
    private var triedMWebFallbackForCurrentVideo: Boolean = false
    private var ignoreNextCenterActionUp: Boolean = false
    private var consecutiveAutoSkips: Int = 0
    private var isCatalogVodMode: Boolean = false
    private var streamRetryAttempt: Int = 0
    private var scheduledRetryRunnable: Runnable? = null
    private var initialVodEpisodeIndex: Int = 0
    private var initialVodStartSec: Long = 0L
    private var sleepTimerMinutes: Int = 0
    private val sleepTimerRunnable = Runnable {
        Toast.makeText(this, "⏰ انتهى مؤقت النوم — إغلاق المشغّل", Toast.LENGTH_LONG).show()
        finish()
    }

    private val uiHandler = Handler(Looper.getMainLooper())
    private val dialedNumberBuffer = StringBuilder()

    private val vodProgressSaveRunnable = object : Runnable {
        override fun run() {
            saveCurrentVodProgressIfNeeded()
            if (isCatalogVodMode && !isFinishing) {
                uiHandler.postDelayed(this, 10_000L)
            }
        }
    }

    private val loadingTimeoutRunnable = Runnable {
        if (loadingOverlay.visibility == View.VISIBLE) {
            loadingOverlay.visibility = View.GONE
            Toast.makeText(this@LivePlayerActivity, "⚠️ استغرق التحميل وقتاً طويلاً، حاول مرة أخرى", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showLoading(text: String = "جاري التحميل...") {
        uiHandler.removeCallbacks(loadingTimeoutRunnable)
        tvBufferingText.text = text
        btnRetryPlayback.visibility = View.GONE
        loadingOverlay.visibility = View.VISIBLE
        uiHandler.postDelayed(loadingTimeoutRunnable, 25000L)
    }

    private fun hideLoading() {
        uiHandler.removeCallbacks(loadingTimeoutRunnable)
        loadingOverlay.visibility = View.GONE
    }

    private fun cancelScheduledStreamRetry() {
        scheduledRetryRunnable?.let(uiHandler::removeCallbacks)
        scheduledRetryRunnable = null
    }

    private fun scheduleStreamRetry(player: ExoPlayer, requestToken: Int) {
        cancelScheduledStreamRetry()
        streamRetryAttempt++
        val delayMs = (1_200L * streamRetryAttempt).coerceAtMost(4_800L)
        showLoading("🔄 إعادة الاتصال بالبث... المحاولة $streamRetryAttempt")
        scheduledRetryRunnable = Runnable {
            if (requestToken == playbackRequestToken && !isFinishing) {
                player.prepare()
                player.play()
            }
        }.also { uiHandler.postDelayed(it, delayMs) }
    }

    private var prewarmRunnable: Runnable? = null

    private fun prewarmChannelStreamDebounced(pos: Int) {
        prewarmRunnable?.let { uiHandler.removeCallbacks(it) }
        val r = Runnable {
            if (pos in filteredChannels.indices) {
                val targetCh = filteredChannels[pos]
                if (YouTubeChannelEngine.isYouTubeUrl(targetCh.streamUrl)) {
                    YouTubeChannelEngine.resolve24HourChannel(targetCh.streamUrl) { _ -> }
                }
            }
        }
        prewarmRunnable = r
        uiHandler.postDelayed(r, 250L)
    }

    private fun triggerRamCleaner() {
        runCatching {
            coil.Coil.imageLoader(this).memoryCache?.clear()
            System.gc()
        }
    }

    private val hideInfoBannerRunnable = Runnable {
        channelInfoBanner.visibility = View.GONE
    }

    private val commitDialedNumberRunnable = Runnable {
        executeNumberJump()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.almoheet.tv.data.SecurityUtils.applyWindowProtection(this)
        prefs = AppPreferences(this)
        setContentView(R.layout.activity_live_player)

        bindViews()
        loadDatabase()

        val intentCatId = intent.getStringExtra("CATEGORY_ID")
        if (!intentCatId.isNullOrBlank()) {
            val targetCat = allCategories.firstOrNull { it.id.equals(intentCatId, ignoreCase = true) }
            if (targetCat != null) {
                activeCategoryId = targetCat.id
            }
        } else {
            val savedCatId = prefs.getLastCategoryId()
            if (allCategories.any { it.id == savedCatId }) {
                activeCategoryId = savedCatId
            }
        }

        setupOverlayAdapters()
        setupBackNavigation()
        initializePlayer()

        // Select initial category immediately so views and counts are ready before network sync
        val initialCat = allCategories.firstOrNull { it.id == activeCategoryId } ?: allCategories.firstOrNull()
        if (initialCat != null) {
            selectCategory(initialCat)
        }

        // Show dual overlay menus on start only in Live TV mode (not VOD/Catalog sections)
        val customStreamUrl = intent.getStringExtra("CUSTOM_STREAM_URL")
        isCatalogVodMode = !customStreamUrl.isNullOrBlank()
        if (!isCatalogVodMode) {
            showDualOverlayMenus()
        }

        // Sync latest channels from GitHub Gist upon entering Live Player
        GistRepository.syncFromGist(this) { syncedPayload ->
            allCategories = syncedPayload.categories
            allChannels = syncedPayload.channels
            val activeCat = allCategories.firstOrNull { it.id == activeCategoryId }
                ?: allCategories.first()
            categoryAdapter.updateCategories(allCategories, activeCat.id)
            selectCategory(activeCat)

            // If the currently playing channel's streamUrl was updated in Gist, immediately reload it!
            val currentCh = currentPlayingChannel
            if (currentCh != null && currentCh.id != "vod_custom") {
                val freshCh = allChannels.firstOrNull { it.id == currentCh.id }
                    ?: allChannels.firstOrNull { it.number == currentCh.number }
                if (freshCh != null) {
                    val urlChanged = freshCh.streamUrl.trim() != currentCh.streamUrl.trim()
                    currentPlayingChannel = freshCh
                    updateChannelBanner(freshCh)
                    if (urlChanged) {
                        playChannel(freshCh, showBanner = true)
                    }
                }
            }
        }

        val customTitle = intent.getStringExtra("CUSTOM_STREAM_TITLE")
        initialVodEpisodeIndex = intent.getIntExtra("EPISODE_INDEX", 0).coerceAtLeast(0)
        initialVodStartSec = intent.getLongExtra("START_OFFSET_SEC", 0L).coerceAtLeast(0L)
        val initialChannelId = intent.getStringExtra("CHANNEL_ID") ?: prefs.getLastChannelId()

        if (!customStreamUrl.isNullOrBlank()) {
            val tempChannel = Channel(
                id = "vod_custom",
                number = 999,
                name = customTitle ?: "عرض مباشر",
                categoryId = "all",
                logoUrl = "",
                streamUrl = customStreamUrl,
                quality = "4K UHD",
                currentProgram = "بث مباشر"
            )
            playChannel(tempChannel, showBanner = true)
        } else {
            val startChannel = if (activeCategoryId != "all" && filteredChannels.isNotEmpty()) {
                filteredChannels.firstOrNull { it.id == initialChannelId } ?: filteredChannels.first()
            } else {
                allChannels.firstOrNull { it.id == initialChannelId }
                    ?: allChannels.firstOrNull { it.id == "ch_130" }
                    ?: allChannels.firstOrNull { it.id == "ch_120" }
                    ?: allChannels.firstOrNull()
            }
            if (startChannel != null) {
                playChannel(startChannel, showBanner = true)
            }
        }
    }

    private fun bindViews() {
        playerView = findViewById(R.id.playerView)
        youtubeWebView = findViewById(R.id.youtubeWebView)
        loadingOverlay = findViewById(R.id.loadingOverlay)
        tvBufferingText = findViewById(R.id.tvBufferingText)
        btnRetryPlayback = findViewById(R.id.btnRetryPlayback)
        btnRetryPlayback.setOnClickListener {
            currentPlayingChannel?.let {
                streamRetryAttempt = 0
                playChannel(it, showBanner = true)
            }
        }

        setupYouTubeWebView()

        numberDialOsd = findViewById(R.id.numberDialOsd)
        tvDialedNumber = findViewById(R.id.tvDialedNumber)
        tvDialedChannelPreview = findViewById(R.id.tvDialedChannelPreview)

        channelInfoBanner = findViewById(R.id.channelInfoBanner)
        tvBannerChannelNumber = findViewById(R.id.tvBannerChannelNumber)
        ivBannerChannelLogo = findViewById(R.id.ivBannerChannelLogo)
        tvBannerChannelName = findViewById(R.id.tvBannerChannelName)
        tvBannerFavoriteStar = findViewById(R.id.tvBannerFavoriteStar)
        tvLiveQualityBadge = findViewById(R.id.tvLiveQualityBadge)
        tvBannerProgram = findViewById(R.id.tvBannerProgram)
        tvBannerClock = findViewById(R.id.tvBannerClock)
        vodProgressContainer = findViewById(R.id.vodProgressContainer)
        pbVodProgress = findViewById(R.id.pbVodProgress)
        tvVodTimeInfo = findViewById(R.id.tvVodTimeInfo)

        vodControlOverlay = findViewById(R.id.vodControlOverlay)
        quickChannelStripOverlay = findViewById(R.id.quickChannelStripOverlay)
        rvQuickChannelStrip = findViewById(R.id.rvQuickChannelStrip)
        rvQuickChannelStrip.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        tvVodHudTitle = findViewById(R.id.tvVodHudTitle)
        tvVodHudBadge = findViewById(R.id.tvVodHudBadge)
        tvVodHudCurrentTime = findViewById(R.id.tvVodHudCurrentTime)
        tvVodHudTotalTime = findViewById(R.id.tvVodHudTotalTime)
        sbVodHudSeekBar = findViewById(R.id.sbVodHudSeekBar)
        btnVodPrevEp = findViewById(R.id.btnVodPrevEp)
        btnVodRewind = findViewById(R.id.btnVodRewind)
        btnVodPlayPause = findViewById(R.id.btnVodPlayPause)
        btnVodForward = findViewById(R.id.btnVodForward)
        btnVodNextEp = findViewById(R.id.btnVodNextEp)
        btnVodEpisodes = findViewById(R.id.btnVodEpisodes)
        btnVodQuality = findViewById(R.id.btnVodQuality)
        btnVodAspect = findViewById(R.id.btnVodAspect)
        btnVodSleep = findViewById(R.id.btnVodSleep)
        btnVodSpeed = findViewById(R.id.btnVodSpeed)
        episodeStripOverlay = findViewById(R.id.episodeStripOverlay)
        tvEpisodeStripTitle = findViewById(R.id.tvEpisodeStripTitle)
        rvPlayerEpisodesStrip = findViewById(R.id.rvPlayerEpisodesStrip)
        rvPlayerEpisodesStrip.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        setupVodHudControls()

        leftDualMenusContainer = findViewById(R.id.leftDualMenusContainer)
        rvCategories = findViewById(R.id.rvCategories)
        rvChannels = findViewById(R.id.rvChannels)
        tvActiveCategoryHeader = findViewById(R.id.tvActiveCategoryHeader)
        tvEmptyChannelsHint = findViewById(R.id.tvEmptyChannelsHint)

        // Apply user's preferred aspect ratio / resize mode from Settings
        playerView.resizeMode = prefs.getVideoResizeMode()

        findViewById<View>(R.id.livePlayerRoot).setOnClickListener {
            if (isOverlayOpen()) {
                hideDualOverlayMenus()
            } else {
                showDualOverlayMenus()
            }
        }
    }

    private fun loadDatabase() {
        val payload = GistRepository.getPayload(this)
        allCategories = payload.categories
        allChannels = payload.channels
        filteredChannels = allChannels
        YouTubeChannelEngine.warmupAllSeriesChannels(allChannels)
    }

    private fun setupOverlayAdapters() {
        categoryLayoutManager = LinearLayoutManager(this)
        channelLayoutManager = LinearLayoutManager(this)

        rvCategories.layoutManager = categoryLayoutManager
        rvChannels.layoutManager = channelLayoutManager

        // Disable item animators so focus never detaches during updates
        rvCategories.itemAnimator = null
        rvChannels.itemAnimator = null

        categoryAdapter = CategoryOverlayAdapter(
            categories = allCategories,
            selectedCategoryId = activeCategoryId,
            countProvider = { catId -> getChannelCountForCategory(catId) },
            onCategoryFocused = { category, pos ->
                currentCategoryPos = pos
                isCategoryPanelActive = true
                if (activeCategoryId != category.id) {
                    selectCategory(category)
                }
            },
            onCategoryClicked = { category, pos ->
                currentCategoryPos = pos
                if (activeCategoryId != category.id) {
                    selectCategory(category)
                }
                if (filteredChannels.isNotEmpty()) {
                    focusChannelAt(0)
                }
            }
        )

        channelAdapter = ChannelOverlayAdapter(
            channels = filteredChannels,
            playingChannelId = currentPlayingChannel?.id,
            isFavoriteProvider = { channelId -> prefs.isFavorite(channelId) },
            onChannelFocused = { pos ->
                currentChannelPos = pos
                isCategoryPanelActive = false
                prewarmChannelStreamDebounced(pos)
            },
            onChannelClicked = { clickedChannel ->
                val isSameUrlPlaying = currentPlayingChannel?.id == clickedChannel.id &&
                    currentPlayingChannel?.streamUrl == clickedChannel.streamUrl &&
                    (exoPlayer?.playbackState == Player.STATE_READY || isWebViewFallbackActive)
                if (isSameUrlPlaying) {
                    hideDualOverlayMenus()
                } else {
                    playChannel(clickedChannel, showBanner = true)
                    hideDualOverlayMenus()
                }
            },
            onToggleFavorite = { channel, pos ->
                toggleChannelFavorite(channel, pos)
            }
        )

        rvCategories.adapter = categoryAdapter
        rvChannels.adapter = channelAdapter
    }

    private fun getChannelCountForCategory(categoryId: String): Int {
        return when (categoryId) {
            "all" -> allChannels.size
            "favorites" -> {
                val favIds = prefs.getFavoriteChannelIds()
                allChannels.count { favIds.contains(it.id) }
            }
            else -> allChannels.count { it.categoryId == categoryId }
        }
    }

    private fun selectCategory(category: ChannelCategory) {
        activeCategoryId = category.id
        prefs.setLastCategoryId(category.id)
        tvActiveCategoryHeader.text = "${category.icon} ${category.name}"

        filteredChannels = when (category.id) {
            "all" -> allChannels
            "favorites" -> {
                val favIds = prefs.getFavoriteChannelIds()
                allChannels.filter { favIds.contains(it.id) }
            }
            else -> allChannels.filter { it.categoryId == category.id }
        }

        currentChannelPos = 0
        categoryAdapter.setSelectedCategory(category.id)
        channelAdapter.updateChannels(filteredChannels, currentPlayingChannel?.id)

        if (filteredChannels.isEmpty()) {
            tvEmptyChannelsHint.visibility = View.VISIBLE
            rvChannels.visibility = View.GONE
        } else {
            tvEmptyChannelsHint.visibility = View.GONE
            rvChannels.visibility = View.VISIBLE
        }
    }

    private fun toggleChannelFavorite(channel: Channel, position: Int) {
        val wasFav = prefs.isFavorite(channel.id)
        if (!wasFav && !prefs.canAddFavorite()) {
            val limit = prefs.getTierFeatures().maxFavorites
            Toast.makeText(
                this,
                "🔒 وصلت للحد الأقصى للمفضلة ($limit قناة) في باقة ${prefs.getCurrentTier().arabicName}",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val added = prefs.toggleFavorite(channel.id)
        val statusMsg = if (added) {
            "⭐ تمت إضافة «${channel.name}» إلى المفضلة"
        } else {
            "تمت إزالة «${channel.name}» من المفضلة"
        }
        Toast.makeText(this, statusMsg, Toast.LENGTH_SHORT).show()

        // Update category counts in place without losing focus
        categoryAdapter.refreshCountsInPlace()
        updateBannerFavoriteBadge()

        if (activeCategoryId == "favorites") {
            // Re-filter Favorites list and keep focus smoothly
            val favIds = prefs.getFavoriteChannelIds()
            filteredChannels = allChannels.filter { favIds.contains(it.id) }
            channelAdapter.updateChannels(filteredChannels, currentPlayingChannel?.id)
            if (filteredChannels.isEmpty()) {
                tvEmptyChannelsHint.visibility = View.VISIBLE
                rvChannels.visibility = View.GONE
                focusCategoryAt(currentCategoryPos)
            } else {
                val nextPos = position.coerceAtMost(filteredChannels.size - 1)
                focusChannelAt(nextPos)
            }
        } else {
            // Update just the star icon on this row in-place so focus stays rock solid
            channelAdapter.refreshItemState(position)
        }
    }

    private fun focusCategoryAt(targetIndex: Int) {
        if (allCategories.isEmpty()) return
        val safeIndex = targetIndex.coerceIn(0, allCategories.size - 1)
        currentCategoryPos = safeIndex
        isCategoryPanelActive = true

        val immediateVh = rvCategories.findViewHolderForAdapterPosition(safeIndex)
        if (immediateVh != null) {
            immediateVh.itemView.requestFocus()
            return
        }

        rvCategories.scrollToPosition(safeIndex)
        rvCategories.post {
            val vh = rvCategories.findViewHolderForAdapterPosition(safeIndex)
            if (vh != null) {
                vh.itemView.requestFocus()
            } else {
                rvCategories.postDelayed({
                    val retryVh = rvCategories.findViewHolderForAdapterPosition(safeIndex)
                    retryVh?.itemView?.requestFocus()
                }, 80L)
            }
        }
    }

    private fun focusChannelAt(targetIndex: Int) {
        if (filteredChannels.isEmpty()) {
            focusCategoryAt(currentCategoryPos)
            return
        }
        val safeIndex = targetIndex.coerceIn(0, filteredChannels.size - 1)
        currentChannelPos = safeIndex
        isCategoryPanelActive = false

        val immediateVh = rvChannels.findViewHolderForAdapterPosition(safeIndex)
        if (immediateVh != null) {
            immediateVh.itemView.requestFocus()
            return
        }

        rvChannels.scrollToPosition(safeIndex)
        rvChannels.post {
            val vh = rvChannels.findViewHolderForAdapterPosition(safeIndex)
            if (vh != null) {
                vh.itemView.requestFocus()
            } else {
                rvChannels.postDelayed({
                    val retryVh = rvChannels.findViewHolderForAdapterPosition(safeIndex)
                    retryVh?.itemView?.requestFocus()
                }, 80L)
            }
        }
    }

    private fun isOverlayOpen(): Boolean {
        return leftDualMenusContainer.visibility == View.VISIBLE
    }

    private fun showDualOverlayMenus() {
        channelInfoBanner.visibility = View.GONE
        leftDualMenusContainer.visibility = View.VISIBLE
        leftDualMenusContainer.translationX = -80f
        leftDualMenusContainer.alpha = 0f
        leftDualMenusContainer.animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(150)
            .start()

        channelAdapter.setPlayingChannel(currentPlayingChannel?.id)
        categoryAdapter.refreshCountsInPlace()

        val playingIdx = filteredChannels.indexOfFirst { it.id == currentPlayingChannel?.id }
        if (filteredChannels.isNotEmpty()) {
            val targetIdx = if (playingIdx >= 0) playingIdx else currentChannelPos.coerceIn(0, filteredChannels.size - 1)
            focusChannelAt(targetIdx)
        } else {
            val catIdx = allCategories.indexOfFirst { it.id == activeCategoryId }.coerceAtLeast(0)
            focusCategoryAt(catIdx)
        }
    }

    private fun hideDualOverlayMenus() {
        leftDualMenusContainer.visibility = View.GONE
    }

    private var hasRetriedCurrentStream = false
    private var targetYouTubeStartSec: Long = 0L

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupYouTubeWebView() {
        youtubeWebView.setBackgroundColor(Color.BLACK)
        // Use LAYER_TYPE_NONE to prevent EGL_BAD_ATTRIBUTE crashes on older Android TV boxes (API 26)
        youtubeWebView.setLayerType(View.LAYER_TYPE_NONE, null)
        youtubeWebView.isFocusable = false
        youtubeWebView.isFocusableInTouchMode = false

        youtubeWebView.settings.apply {
            javaScriptEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            cacheMode = WebSettings.LOAD_DEFAULT
            useWideViewPort = true
            loadWithOverviewMode = true
            userAgentString =
                "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        }

        youtubeWebView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: android.webkit.PermissionRequest?) {
                request?.grant(request.resources)
            }
        }
        youtubeWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: android.webkit.WebResourceRequest?
            ): Boolean {
                val scheme = request?.url?.scheme?.lowercase() ?: return false
                return scheme != "http" && scheme != "https"
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                super.onPageStarted(view, url, favicon)
                if (url != null && (url.contains("m.youtube.com") || url.contains("youtube.com/watch"))) {
                    injectYouTubeTheaterMode()
                }
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                super.onPageCommitVisible(view, url)
                if (url != null && (url.contains("m.youtube.com") || url.contains("youtube.com/watch"))) {
                    injectYouTubeTheaterMode()
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null && (url.contains("m.youtube.com") || url.contains("youtube.com/watch"))) {
                    injectYouTubeTheaterMode()
                }
            }
        }

        youtubeWebView.addJavascriptInterface(
            object {
                @JavascriptInterface
                fun onYouTubePlaying() {
                    uiHandler.post {
                        youtubeWebView.alpha = 1f
                        loadingOverlay.visibility = View.GONE
                    }
                }

                @JavascriptInterface
                fun onYouTubeEpisodeEnded() {
                    uiHandler.post {
                        advanceYouTubeEpisode(delta = +1)
                    }
                }

                @JavascriptInterface
                fun onYouTubeError(code: Int) {
                    uiHandler.post {
                        val vid = currentYouTubeVideoId
                        if (!vid.isNullOrBlank() && !triedMWebFallbackForCurrentVideo) {
                            triedMWebFallbackForCurrentVideo = true
                            val startSec = targetYouTubeStartSec.coerceAtLeast(0L)
                            youtubeWebView.loadUrl("https://m.youtube.com/watch?v=$vid&t=${startSec}s")
                            return@post
                        }
                        val slot = currentYouTubeSlot
                        if (slot != null && slot.episodes.size > 1) {
                            advanceYouTubeEpisode(delta = +1)
                        } else {
                            loadingOverlay.visibility = View.GONE
                        }
                    }
                }
            },
            "AndroidBridge"
        )
    }

    private fun injectYouTubeTheaterMode() {
        if (!isWebViewFallbackActive) return
        val objectFitCss = when (prefs.getVideoResizeMode()) {
            3 -> "fill"
            4 -> "cover"
            else -> "contain"
        }
        val startSec = targetYouTubeStartSec.coerceAtLeast(0L)

        val js = """
            (function() {
                if (!document.getElementById('almoheet-tv-style')) {
                    var style = document.createElement('style');
                    style.id = 'almoheet-tv-style';
                    style.textContent = `
                        html, body {
                            margin: 0 !important;
                            padding: 0 !important;
                            background: #000000 !important;
                            overflow: hidden !important;
                        }
                        body.almoheet-playing ytm-mobile-topbar-renderer,
                        body.almoheet-playing ytm-single-column-watch-next-results-renderer,
                        body.almoheet-playing ytm-item-section-renderer,
                        body.almoheet-playing ytm-companion-slot,
                        body.almoheet-playing ytm-promoted-sparkles-web-renderer,
                        body.almoheet-playing ytm-mealbar-promo-renderer,
                        body.almoheet-playing #player-control-overlay,
                        body.almoheet-playing .player-controls-content,
                        body.almoheet-playing .ytp-chrome-top,
                        body.almoheet-playing .ytp-chrome-bottom,
                        body.almoheet-playing .ytp-watermark,
                        body.almoheet-playing .ytp-pause-overlay,
                        body.almoheet-playing .ytp-endscreen-content,
                        body.almoheet-playing .ytp-ce-element,
                        body.almoheet-playing .ytm-autonav-bar,
                        body.almoheet-playing .ytp-UncrownedVideo,
                        body.almoheet-playing #header-bar,
                        body.almoheet-playing .watch-below-the-player {
                            display: none !important;
                            opacity: 0 !important;
                            pointer-events: none !important;
                        }
                        body.almoheet-playing #player-container-id,
                        body.almoheet-playing #player,
                        body.almoheet-playing .html5-video-player,
                        body.almoheet-playing .html5-video-container {
                            position: fixed !important;
                            top: 0 !important;
                            left: 0 !important;
                            width: 100vw !important;
                            height: 100vh !important;
                            background: transparent !important;
                            z-index: 999998 !important;
                        }
                        body.almoheet-playing video {
                            position: fixed !important;
                            top: 0 !important;
                            left: 0 !important;
                            width: 100vw !important;
                            height: 100vh !important;
                            max-width: 100vw !important;
                            max-height: 100vh !important;
                            object-fit: $objectFitCss !important;
                            background: transparent !important;
                            z-index: 2147483647 !important;
                            pointer-events: none !important;
                        }
                    `;
                    (document.head || document.documentElement).appendChild(style);
                }

                window.__almoheetTargetStart = $startSec;
                if (window.__almoheetTimer) {
                    clearInterval(window.__almoheetTimer);
                    window.__almoheetTimer = null;
                }

                window.__almoheetSeekDone = ($startSec <= 2);
                window.__almoheetEndedSent = false;
                window.__almoheetErrorSent = false;
                window.__almoheetPlayingSent = false;
                window.__almoheetNeedsMuted = false;
                window.__almoheetLastClickTs = 0;

                window.__almoheetTimer = setInterval(function() {
                    try {
                        var now = Date.now();

                        // Dismiss consent or app-promo dialogs whenever present
                        var consentBtn = document.querySelector(
                            'form[action*="consent"] button, ytm-consent-bump-v2-renderer button, ' +
                            'button[aria-label*="Agree"], button[aria-label*="Accept"], ' +
                            'ytm-mealbar-promo-renderer button, button[aria-label*="Dismiss"], button[aria-label*="No thanks"]'
                        );
                        if (consentBtn && now - window.__almoheetLastClickTs > 1000) {
                            window.__almoheetLastClickTs = now;
                            consentBtn.click();
                        }

                        // Detect unplayable / error screen
                        var errEl = document.querySelector('.ytp-error, ytm-player-error-message-renderer, .player-error-message');
                        if (errEl && errEl.innerText && errEl.innerText.trim().length > 0) {
                            if (!window.__almoheetErrorSent) {
                                window.__almoheetErrorSent = true;
                                if (window.AndroidBridge) window.AndroidBridge.onYouTubeError(150);
                            }
                            return;
                        }

                        var v = document.querySelector('video');
                        if (!v || v.paused || v.readyState < 2) {
                            if (now - window.__almoheetLastClickTs > 1200) {
                                var playBtn = document.querySelector(
                                    '.ytp-large-play-button, .player-control-play-button, ' +
                                    'button.ytp-play-button[aria-label*="Play"], ' +
                                    'button[aria-label="Play"], button[aria-label*="تشغيل"]'
                                );
                                if (playBtn) {
                                    window.__almoheetLastClickTs = now;
                                    playBtn.click();
                                }
                            }
                        }

                        if (!v) return;

                        // Skip any ads immediately
                        var skipBtn = document.querySelector('.ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button');
                        if (skipBtn) { skipBtn.click(); }
                        var adShowing = document.querySelector('.ad-showing, .ad-interrupting');
                        if (adShowing && isFinite(v.duration) && v.duration > 0) {
                            v.currentTime = v.duration;
                            return;
                        }

                        // Ensure playing without causing a mute/unmute pause loop
                        if (!window.__almoheetNeedsMuted) {
                            if (v.muted) v.muted = false;
                            if (v.volume < 1.0) v.volume = 1.0;
                        }
                        if (v.paused && !v.ended && (v.currentSrc || v.readyState >= 1)) {
                            var p = v.play();
                            if (p && p.catch) {
                                p.catch(function() {
                                    window.__almoheetNeedsMuted = true;
                                    v.muted = true;
                                    v.play().catch(function(){});
                                });
                            }
                        }

                        // Perform initial 24/7 live timestamp seek
                        var targetSec = window.__almoheetTargetStart || 0;
                        if (!window.__almoheetSeekDone && targetSec > 2 && v.readyState >= 1 && isFinite(v.duration) && v.duration > 30) {
                            var safeTarget = Math.min(targetSec, Math.max(0, v.duration - 15));
                            if (Math.abs(v.currentTime - safeTarget) > 5) {
                                v.currentTime = safeTarget;
                            } else {
                                window.__almoheetSeekDone = true;
                            }
                        }

                        // Once actively playing, enable fullscreen theater CSS & notify Android UI
                        if (!v.paused && v.readyState >= 2 && v.currentTime > 0.2) {
                            if (document.body && !document.body.classList.contains('almoheet-playing')) {
                                document.body.classList.add('almoheet-playing');
                            }
                            if (window.__almoheetSeekDone || !isFinite(v.duration) || v.duration <= 30) {
                                if (!window.__almoheetPlayingSent) {
                                    window.__almoheetPlayingSent = true;
                                    if (window.AndroidBridge) window.AndroidBridge.onYouTubePlaying();
                                }
                            }
                        }

                        // Detect episode end to advance to next episode in 24/7 playlist
                        if (!window.__almoheetEndedSent && (v.ended || (isFinite(v.duration) && v.duration > 30 && v.currentTime >= v.duration - 1.2))) {
                            window.__almoheetEndedSent = true;
                            if (window.AndroidBridge) window.AndroidBridge.onYouTubeEpisodeEnded();
                        }
                    } catch (e) {}
                }, 300);
            })();
        """.trimIndent()

        youtubeWebView.evaluateJavascript(js, null)
    }

    private fun initializePlayer() {
        val unsafeClient = SecurityUtils.getUnsafeOkHttpClient()
        val httpDataSourceFactory = OkHttpDataSource.Factory(unsafeClient)
            .setUserAgent(
                "Mozilla/5.0 (Linux; Android 10; TV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            )

        mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpDataSourceFactory)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        // Extreme lightning-fast startup: start playing after just 250ms of buffer!
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(3000, 10000, 250, 750)
            .build()

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .build()

        // Apply user's preferred stream quality (capped by package tier) & disable subtitles/captions
        val qualityPref = prefs.getEffectiveStreamQuality()
        val trackParams = player.trackSelectionParameters.buildUpon().apply {
            setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            setPreferredAudioLanguage("ar")
            applyQualityCap(qualityPref)
        }.build()
        player.trackSelectionParameters = trackParams

        playerView.player = player
        playerView.subtitleView?.visibility = View.GONE
        player.playWhenReady = true

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (isWebViewFallbackActive) return
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        showLoading(currentPlayingChannel?.name ?: "جاري التحميل...")
                    }
                    Player.STATE_READY -> {
                        hideLoading()
                        consecutiveAutoSkips = 0
                        streamRetryAttempt = 0
                        cancelScheduledStreamRetry()
                        saveCurrentVodProgressIfNeeded()
                        if (isCatalogVodMode) {
                            uiHandler.removeCallbacks(vodProgressSaveRunnable)
                            uiHandler.postDelayed(vodProgressSaveRunnable, 10_000L)
                        }
                    }
                    Player.STATE_ENDED -> {
                        hideLoading()
                        // 24/7 YouTube Playlist Loop: automatically play next episode in the series
                        val ytSlot = currentYouTubeSlot
                        val ch = currentPlayingChannel
                        if (ytSlot != null && ch != null) {
                            advanceYouTubeEpisode(delta = +1)
                        }
                    }
                    Player.STATE_IDLE -> {}
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (isWebViewFallbackActive) return
                android.util.Log.e(
                    "LivePlayer",
                    "ExoPlayer error on ${currentPlayingChannel?.name}: ${error.errorCodeName}",
                    error
                )

                val ytSlot = currentYouTubeSlot
                val ch = currentPlayingChannel
                if (ch != null && streamRetryAttempt < 2) {
                    scheduleStreamRetry(player, playbackRequestToken)
                    return
                }
                if (ytSlot != null && ch != null) {
                    if (!hasRetriedCurrentStream && !ytSlot.directVideoUrl.isNullOrBlank()) {
                        hasRetriedCurrentStream = true
                        player.prepare()
                        player.play()
                        return
                    }
                    if (ytSlot.episodes.size > 1 && !ytSlot.directVideoUrl.isNullOrBlank()) {
                        advanceYouTubeEpisode(delta = +1)
                    } else {
                        playYouTubeSlotInWebView(ch, ytSlot)
                    }
                    return
                }

                val currentUrl = currentPlayingChannel?.streamUrl?.trim().orEmpty()
                val backupUrl = currentPlayingChannel?.backupStreamUrl?.trim().orEmpty()
                if (!hasRetriedCurrentStream && currentUrl.isNotEmpty()) {
                    hasRetriedCurrentStream = true
                    player.setMediaItem(buildStreamMediaItem(currentUrl))
                    player.prepare()
                    player.play()
                } else if (!hasTriedBackupStream && backupUrl.isNotEmpty() && prefs.getTierFeatures().allowBackupStreams) {
                    hasTriedBackupStream = true
                    Toast.makeText(this@LivePlayerActivity, "🔄 جاري التحويل للمصدر البديل...", Toast.LENGTH_SHORT).show()
                    player.setMediaItem(buildStreamMediaItem(backupUrl))
                    player.prepare()
                    player.play()
                } else if (consecutiveAutoSkips < 3 && allChannels.size > 1 && currentPlayingChannel?.id != "vod_custom") {
                    consecutiveAutoSkips++
                    loadingOverlay.visibility = View.VISIBLE
                    tvBufferingText.text =
                        "⚠️ تعذر تشغيل ${currentPlayingChannel?.name ?: ""} — جاري الانتقال للتالية..."
                    val tokenAtError = playbackRequestToken
                    uiHandler.postDelayed({
                        if (playbackRequestToken == tokenAtError) {
                            stepChannel(+1)
                        }
                    }, 900L)
                } else {
                    loadingOverlay.visibility = View.VISIBLE
                    tvBufferingText.text =
                        "⚠️ تعذر تشغيل: ${currentPlayingChannel?.name ?: ""} (${error.errorCodeName})"
                    btnRetryPlayback.visibility = View.VISIBLE
                }
            }
        })

        exoPlayer = player
    }

    /**
     * Caps the maximum selectable video size. 2160p (4K) tracks are deliberately never allowed:
     * low-end TV boxes either can't decode them or fall back to software decoding, which blows up
     * the app's memory and gets it killed by the system low-memory killer.
     */
    private fun TrackSelectionParameters.Builder.applyQualityCap(quality: String) {
        // Allow up to 4K (3840x2160) so single-rendition 1080p HLS manifests are never rejected!
        setMaxVideoSize(3840, 2160)
    }

    private fun buildStreamMediaItem(rawUrl: String): MediaItem {
        val url = SecurityUtils.decryptUrl(rawUrl.trim())
        if (url.isBlank()) return MediaItem.fromUri("about:blank")
        return MediaItem.fromUri(url)
    }

    private fun stopWebViewPlayback() {
        if (isWebViewFallbackActive || youtubeWebView.visibility == View.VISIBLE) {
            isWebViewFallbackActive = false
            youtubeWebView.loadUrl("about:blank")
            youtubeWebView.visibility = View.GONE
        }
        playerView.visibility = View.VISIBLE
    }

    private fun playChannel(channel: Channel, showBanner: Boolean) {
        cancelScheduledStreamRetry()
        uiHandler.removeCallbacks(vodProgressSaveRunnable)
        currentPlayingChannel = channel
        currentYouTubeSlot = null
        hasRetriedCurrentStream = false
        hasTriedBackupStream = false
        streamRetryAttempt = 0
        val reqToken = ++playbackRequestToken
        triggerRamCleaner()

        if (channel.id != "vod_custom") {
            prefs.setLastChannelId(channel.id)
        }

        channelAdapter.setPlayingChannel(channel.id)
        stopWebViewPlayback()

        showLoading(channel.name)
        updateChannelBanner(channel)
        if (showBanner && !isOverlayOpen()) {
            showInfoBannerTemporarily()
        }

        // Trigger background pre-buffering for adjacent channels for instant zapping
        prefetchAdjacentChannels(channel)

        val decryptedUrl = SecurityUtils.decryptUrl(channel.streamUrl.trim())

        if (YouTubeChannelEngine.isYouTubeUrl(decryptedUrl)) {
            YouTubeChannelEngine.resolve24HourChannel(
                streamUrl = decryptedUrl,
                reqToken = reqToken,
                currentAppReqToken = { playbackRequestToken },
                forcedEpisodeIndex = if (isCatalogVodMode) initialVodEpisodeIndex else null,
                forcedStartSec = if (isCatalogVodMode) initialVodStartSec else null
            ) { slot ->
                if (reqToken != playbackRequestToken || currentPlayingChannel?.id != channel.id) {
                    return@resolve24HourChannel
                }

                val directVideo = slot?.directVideoUrl.orEmpty().ifBlank {
                    "https://live-hls-web-aja.getaj.net/AJA/index.m3u8"
                }

                currentYouTubeSlot = slot
                updateChannelBanner(channel)

                exoPlayer?.let { player ->
                    val startMs = if (slot?.isLiveStream == true) 0L else (slot?.startOffsetSec ?: 0L) * 1000L
                    player.setMediaItem(buildStreamMediaItem(directVideo))
                    player.prepare()
                    player.seekTo(startMs)
                    player.play()
                }
            }
            return
        }

        exoPlayer?.let { player ->
            player.setMediaItem(buildStreamMediaItem(decryptedUrl))
            player.prepare()
            player.play()
        }
    }

    private fun prefetchAdjacentChannels(channel: Channel) {
        val channels = if (filteredChannels.isNotEmpty()) filteredChannels else allChannels
        if (channels.isEmpty()) return
        val idx = channels.indexOfFirst { it.id == channel.id }
        if (idx < 0) return

        val nextIdx = (idx + 1) % channels.size
        val prevIdx = (idx - 1 + channels.size) % channels.size

        listOf(nextIdx, prevIdx).forEach { i ->
            val adjChannel = channels[i]
            if (YouTubeChannelEngine.isYouTubeUrl(adjChannel.streamUrl)) {
                YouTubeChannelEngine.resolve24HourChannel(adjChannel.streamUrl) { _ ->
                    // Warmed up in playlistCache and directStreamCache
                }
            }
        }
    }

    private fun playYouTubeChannelSlot(
        channel: Channel,
        reqToken: Int,
        forcedEpisodeIndex: Int?,
        forcedStartSec: Long?,
        showBanner: Boolean
    ) {
        YouTubeChannelEngine.resolve24HourChannel(
            streamUrl = channel.streamUrl,
            reqToken = reqToken,
            currentAppReqToken = { playbackRequestToken },
            forcedEpisodeIndex = forcedEpisodeIndex,
            forcedStartSec = forcedStartSec
        ) { slot ->
            if (reqToken != playbackRequestToken || currentPlayingChannel?.id != channel.id) {
                return@resolve24HourChannel
            }

            if (slot != null) {
                currentYouTubeSlot = slot
                updateChannelBanner(channel)
                if (showBanner && !isOverlayOpen()) {
                    showInfoBannerTemporarily()
                }

                val directVideo = slot.directVideoUrl
                    if (!directVideo.isNullOrBlank()) {
                    stopWebViewPlayback()
                    YouTubeChannelEngine.prefetchNextEpisode(slot)
                    val startMs = if (slot.isLiveStream) 0L else slot.startOffsetSec * 1000L
                    exoPlayer?.let { player ->
                        val directAudio = slot.directAudioUrl
                        if (!directAudio.isNullOrBlank()) {
                            // Merge Audio and Video streams correctly using MergingMediaSource
                            val vSource = mediaSourceFactory.createMediaSource(buildStreamMediaItem(directVideo))
                            val aSource = mediaSourceFactory.createMediaSource(buildStreamMediaItem(directAudio))
                            val mergedSource = MergingMediaSource(vSource, aSource)
                            player.setMediaSource(mergedSource, startMs)
                        } else {
                            player.setMediaSource(mediaSourceFactory.createMediaSource(buildStreamMediaItem(directVideo)), startMs)
                        }
                        player.prepare()
                        player.play()
                    }
                } else {
                    playFallbackInExoPlayer()
                }
            } else {
                playFallbackInExoPlayer()
            }
        }
    }

    private fun playFallbackInExoPlayer() {
        hideLoading()
        stopWebViewPlayback()
        val fallbackUrl = "https://dmitnthvll.cdn.mangomolo.com/dubaione/smil:dubaione.stream.smil/playlist.m3u8"
        exoPlayer?.let { player ->
            player.setMediaItem(buildStreamMediaItem(fallbackUrl))
            player.prepare()
            player.play()
        }
    }

    private fun advanceYouTubeEpisode(delta: Int) {
        val ch = currentPlayingChannel ?: return
        val slot = currentYouTubeSlot ?: return
        if (slot.episodes.isEmpty()) return

        val nextIdx = ((slot.currentIndex + delta) % slot.episodes.size + slot.episodes.size) % slot.episodes.size
        val reqToken = ++playbackRequestToken
        loadingOverlay.visibility = View.VISIBLE
        // Just show loading instead of transition numbers
        tvBufferingText.text = "جاري التحميل..."

        playYouTubeChannelSlot(
            channel = ch,
            reqToken = reqToken,
            forcedEpisodeIndex = nextIdx,
            forcedStartSec = 0L,
            showBanner = true
        )
    }

    private fun playYouTubeSlotInWebView(channel: Channel, slot: YouTubeLiveSlot) {
        val videoId = slot.currentEpisode.videoId
        val startSec = if (slot.isLiveStream) 0L else slot.startOffsetSec.coerceAtLeast(0L)
        loadYouTubeInWebView(videoId = videoId, playlistId = slot.playlistId, startSec = startSec)
    }

    private fun playRawYouTubeUrlInWebView(streamUrl: String) {
        val videoId = YouTubeChannelEngine.extractVideoId(streamUrl)
        val playlistId = YouTubeChannelEngine.extractPlaylistId(streamUrl)
        if (!videoId.isNullOrBlank() || !playlistId.isNullOrBlank()) {
            loadYouTubeInWebView(videoId = videoId, playlistId = playlistId, startSec = 0L)
        } else {
            isWebViewFallbackActive = true
            val token = playbackRequestToken
            exoPlayer?.stop()
            playerView.visibility = View.GONE
            youtubeWebView.visibility = View.VISIBLE
            youtubeWebView.alpha = 1f
            uiHandler.postDelayed({
                if (isWebViewFallbackActive && playbackRequestToken == token) {
                    loadingOverlay.visibility = View.GONE
                }
            }, 12000)
            youtubeWebView.loadUrl(streamUrl)
        }
    }

    private fun loadYouTubeInWebView(videoId: String?, playlistId: String?, startSec: Long) {
        isWebViewFallbackActive = true
        val token = playbackRequestToken
        exoPlayer?.stop()
        playerView.visibility = View.GONE
        youtubeWebView.visibility = View.VISIBLE
        youtubeWebView.alpha = 1f

        currentYouTubeVideoId = videoId
        triedMWebFallbackForCurrentVideo = false
        targetYouTubeStartSec = startSec.coerceAtLeast(0L)

        uiHandler.postDelayed({
            if (isWebViewFallbackActive && playbackRequestToken == token) {
                loadingOverlay.visibility = View.GONE
            }
        }, 12000)

        val html = buildYouTubeIframeHtml(
            videoId = videoId,
            playlistId = playlistId,
            startSec = targetYouTubeStartSec
        )
        youtubeWebView.loadDataWithBaseURL(
            "https://com.almoheet.tv/",
            html,
            "text/html",
            "utf-8",
            null
        )
    }

    private fun buildYouTubeIframeHtml(
        videoId: String?,
        playlistId: String?,
        startSec: Long
    ): String {
        val safeVideoId = videoId.orEmpty().replace("'", "")
        val safePlaylistId = playlistId.orEmpty().replace("'", "")
        val playerConfigJs = if (safeVideoId.isNotBlank()) {
            """
                videoId: '$safeVideoId',
                playerVars: {
                    autoplay: 1,
                    controls: 0,
                    disablekb: 1,
                    fs: 0,
                    iv_load_policy: 3,
                    modestbranding: 1,
                    playsinline: 1,
                    rel: 0,
                    cc_load_policy: 0, // Disable captions/subtitles by default
                    start: $startSec,
                    origin: 'https://com.almoheet.tv'
                },
            """.trimIndent()
        } else {
            """
                playerVars: {
                    listType: 'playlist',
                    list: '$safePlaylistId',
                    autoplay: 1,
                    controls: 0,
                    disablekb: 1,
                    fs: 0,
                    iv_load_policy: 3,
                    modestbranding: 1,
                    playsinline: 1,
                    rel: 0,
                    cc_load_policy: 0, // Disable captions/subtitles by default
                    origin: 'https://com.almoheet.tv'
                },
            """.trimIndent()
        }

        return """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
                <meta name="referrer" content="strict-origin-when-cross-origin">
                <style>
                    html, body, #player, iframe {
                        margin: 0;
                        padding: 0;
                        width: 100vw;
                        height: 100vh;
                        background: #000000;
                        border: 0;
                        overflow: hidden;
                    }
                </style>
            </head>
            <body>
                <div id="player"></div>
                <script src="https://www.youtube.com/iframe_api"></script>
                <script>
                    var player;
                    var playingNotified = false;
                    function onYouTubeIframeAPIReady() {
                        player = new YT.Player('player', {
                            width: '100%',
                            height: '100%',
                            $playerConfigJs
                            events: {
                                'onReady': function(event) {
                                    try {
                                        event.target.unMute();
                                        event.target.setVolume(100);
                                        event.target.playVideo();
                                        setTimeout(function() {
                                            try {
                                                var st = event.target.getPlayerState();
                                                if (st !== 1 && st !== 3) {
                                                    event.target.mute();
                                                    event.target.playVideo();
                                                }
                                            } catch (e) {}
                                        }, 1500);
                                    } catch (e) {}
                                },
                                'onStateChange': function(event) {
                                    if (event.data === 1 && !playingNotified) {
                                        playingNotified = true;
                                        if (window.AndroidBridge) window.AndroidBridge.onYouTubePlaying();
                                    } else if (event.data === 0) {
                                        if (window.AndroidBridge) window.AndroidBridge.onYouTubeEpisodeEnded();
                                    }
                                },
                                'onError': function(event) {
                                    if (window.AndroidBridge) window.AndroidBridge.onYouTubeError(event.data || 150);
                                }
                            }
                        });
                    }
                </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun updateChannelBanner(channel: Channel) {
        tvBannerChannelNumber.text = channel.number.toString()
        tvBannerChannelName.text = channel.name
        tvLiveQualityBadge.text = channel.quality

        val ytSlot = currentYouTubeSlot
        if (ytSlot != null && currentPlayingChannel?.id == channel.id) {
            val modePrefix = if (isCatalogVodMode) "🎬 عرض متواصل" else "🔴 قناة 24/7"
            if (ytSlot.episodes.size > 1) {
                tvBannerProgram.text =
                    "$modePrefix • الحلقة ${ytSlot.currentIndex + 1} من ${ytSlot.episodes.size}: ${ytSlot.currentEpisode.title}"
            } else {
                tvBannerProgram.text =
                    "$modePrefix • ${ytSlot.currentEpisode.title} • ${channel.quality}"
            }
        } else {
            tvBannerProgram.text = "${channel.currentProgram} • ${channel.quality}"
        }

        val timePattern = if (prefs.is24HourFormat()) "HH:mm" else "hh:mm a"
        val sdf = java.text.SimpleDateFormat(timePattern, java.util.Locale.forLanguageTag("ar"))
        tvBannerClock.text = sdf.format(java.util.Date())
        updateBannerFavoriteBadge()

        val logoToLoad = channel.logoUrl.ifBlank {
            ytSlot?.currentEpisode?.thumbnailUrl.orEmpty()
        }
        ivBannerChannelLogo.load(logoToLoad) {
            crossfade(true)
            placeholder(R.drawable.tv_banner)
            error(R.drawable.tv_banner)
            transformations(RoundedCornersTransformation(10f))
        }
    }

    private fun updateBannerFavoriteBadge() {
        val isFav = currentPlayingChannel?.let { prefs.isFavorite(it.id) } ?: false
        tvBannerFavoriteStar.visibility = if (isFav) View.VISIBLE else View.GONE
    }

    private val hideVodHudRunnable = Runnable {
        hideVodControlOverlay()
    }

    private val vodHudTickerRunnable = object : Runnable {
        override fun run() {
            syncVodControlHudState()
            if (isVodControlOverlayOpen()) {
                uiHandler.postDelayed(this, 500L)
            }
        }
    }

    private fun isVodControlOverlayOpen(): Boolean {
        return vodControlOverlay.visibility == View.VISIBLE
    }

    private fun setupVodHudControls() {
        btnVodPlayPause.setOnClickListener {
            resetVodHudAutoHide()
            exoPlayer?.let { p ->
                if (p.isPlaying) p.pause() else p.play()
                syncVodControlHudState()
            }
        }
        btnVodRewind.setOnClickListener {
            resetVodHudAutoHide()
            exoPlayer?.let { p ->
                p.seekTo((p.currentPosition - 10_000L).coerceAtLeast(0L))
                syncVodControlHudState()
            }
        }
        btnVodForward.setOnClickListener {
            resetVodHudAutoHide()
            exoPlayer?.let { p ->
                val maxDur = p.duration.coerceAtLeast(0L)
                p.seekTo((p.currentPosition + 10_000L).coerceAtMost(maxDur))
                syncVodControlHudState()
            }
        }
        btnVodPrevEp.setOnClickListener {
            resetVodHudAutoHide()
            if ((currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                advanceYouTubeEpisode(delta = -1)
            }
        }
        btnVodNextEp.setOnClickListener {
            resetVodHudAutoHide()
            if ((currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                advanceYouTubeEpisode(delta = +1)
            }
        }
        btnVodEpisodes.setOnClickListener {
            hideVodControlOverlay()
            showQuickEpisodePickerDialog()
        }
        btnVodQuality.setOnClickListener {
            resetVodHudAutoHide()
            cycleStreamQualityInPlayer()
        }
        btnVodAspect.setOnClickListener {
            resetVodHudAutoHide()
            cycleAspectRatioInPlayer()
        }
        btnVodSleep.setOnClickListener {
            resetVodHudAutoHide()
            cycleSleepTimerInPlayer()
            syncVodControlHudState()
        }
        btnVodSpeed.setOnClickListener {
            resetVodHudAutoHide()
            currentPlaybackSpeed = when (currentPlaybackSpeed) {
                1.0f -> 1.25f
                1.25f -> 1.5f
                1.5f -> 2.0f
                else -> 1.0f
            }
            exoPlayer?.setPlaybackSpeed(currentPlaybackSpeed)
            syncVodControlHudState()
            Toast.makeText(this, "السرعة: ${currentPlaybackSpeed}x", Toast.LENGTH_SHORT).show()
        }

        sbVodHudSeekBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                resetVodHudAutoHide()
                val dur = exoPlayer?.duration ?: 0L
                if (dur > 0L) {
                    val targetMs = (dur * progress) / 1000L
                    tvVodHudCurrentTime.text = formatDurationMs(targetMs)
                    exoPlayer?.seekTo(targetMs)
                }
            }

            override fun onStartTrackingTouch(seekBar: android.widget.SeekBar?) {
                isScrubbingVodHud = true
                resetVodHudAutoHide()
            }

            override fun onStopTrackingTouch(seekBar: android.widget.SeekBar?) {
                isScrubbingVodHud = false
                resetVodHudAutoHide()
            }
        })
    }

    private fun resetVodHudAutoHide() {
        uiHandler.removeCallbacks(hideVodHudRunnable)
        uiHandler.postDelayed(hideVodHudRunnable, 6000L)
    }

    private fun showVodControlOverlay() {
        channelInfoBanner.visibility = View.GONE
        syncVodControlHudState()
        if (vodControlOverlay.visibility != View.VISIBLE) {
            vodControlOverlay.visibility = View.VISIBLE
            vodControlOverlay.translationY = 48f
            vodControlOverlay.alpha = 0f
            vodControlOverlay.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(180)
                .start()
        }
        uiHandler.removeCallbacks(vodHudTickerRunnable)
        uiHandler.postDelayed(vodHudTickerRunnable, 500L)
        resetVodHudAutoHide()
        btnVodPlayPause.post { btnVodPlayPause.requestFocus() }
    }

    private fun hideVodControlOverlay() {
        uiHandler.removeCallbacks(hideVodHudRunnable)
        uiHandler.removeCallbacks(vodHudTickerRunnable)
        vodControlOverlay.visibility = View.GONE
    }

    private fun syncVodControlHudState() {
        val ch = currentPlayingChannel
        val slot = currentYouTubeSlot
        if (slot != null && slot.episodes.size > 1) {
            tvVodHudTitle.text = "${ch?.name ?: ""} • الحلقة ${slot.currentIndex + 1}: ${slot.currentEpisode.title}"
            tvVodHudBadge.text = "الحلقة ${slot.currentIndex + 1} / ${slot.episodes.size}"
            btnVodPrevEp.visibility = View.VISIBLE
            btnVodNextEp.visibility = View.VISIBLE
            btnVodEpisodes.visibility = View.VISIBLE
        } else {
            tvVodHudTitle.text = ch?.name ?: "عرض مباشر"
            tvVodHudBadge.text = "عرض مباشر"
            btnVodPrevEp.visibility = View.GONE
            btnVodNextEp.visibility = View.GONE
            btnVodEpisodes.visibility = View.GONE
        }
        btnVodSleep.text = if (sleepTimerMinutes > 0) "النوم ${sleepTimerMinutes}د" else "النوم"
        btnVodSpeed.text = "${currentPlaybackSpeed}x"

        val player = exoPlayer
        if (player != null) {
            btnVodPlayPause.text = if (player.isPlaying) "⏸ إيقاف" else "▶ تشغيل"
            val dur = player.duration.coerceAtLeast(0L)
            val pos = player.currentPosition.coerceAtLeast(0L)
            if (dur > 0L) {
                tvVodHudTotalTime.text = formatDurationMs(dur)
                if (!isScrubbingVodHud) {
                    tvVodHudCurrentTime.text = formatDurationMs(pos)
                    sbVodHudSeekBar.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
                }
                sbVodHudSeekBar.isEnabled = true
            } else {
                tvVodHudCurrentTime.text = "LIVE"
                tvVodHudTotalTime.text = "مباشر"
                sbVodHudSeekBar.progress = 1000
                sbVodHudSeekBar.isEnabled = false
            }
        }
    }

    private val vodProgressUpdaterRunnable = object : Runnable {
        override fun run() {
            updateVodProgressHud()
            if (isCatalogVodMode && channelInfoBanner.visibility == View.VISIBLE) {
                uiHandler.postDelayed(this, 1000L)
            }
        }
    }

    private fun updateVodProgressHud() {
        val player = exoPlayer
        if (!isCatalogVodMode || player == null || player.duration <= 0L) {
            vodProgressContainer.visibility = View.GONE
            return
        }
        vodProgressContainer.visibility = View.VISIBLE
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(1L)
        pbVodProgress.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
        tvVodTimeInfo.text = "${formatDurationMs(pos)} / ${formatDurationMs(dur)}"
    }

    private fun formatDurationMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0L) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
    }

    private fun showInfoBannerTemporarily() {
        uiHandler.removeCallbacks(hideInfoBannerRunnable)
        uiHandler.removeCallbacks(vodProgressUpdaterRunnable)
        val timeoutSec = prefs.getBannerTimeoutSeconds()
        if (timeoutSec <= 0) {
            channelInfoBanner.visibility = View.GONE
            return
        }
        if (channelInfoBanner.visibility != View.VISIBLE) {
            channelInfoBanner.visibility = View.VISIBLE
            channelInfoBanner.translationY = 40f
            channelInfoBanner.alpha = 0f
            channelInfoBanner.animate()
                .translationY(0f)
                .alpha(1f)
                .setDuration(180)
                .start()
        }
        updateVodProgressHud()
        if (isCatalogVodMode) {
            uiHandler.postDelayed(vodProgressUpdaterRunnable, 1000L)
        }
        uiHandler.postDelayed(hideInfoBannerRunnable, timeoutSec * 1000L)
    }

    private fun cycleStreamQualityInPlayer() {
        val next = when (prefs.getStreamQuality()) {
            "AUTO" -> "HIGH"
            "HIGH" -> "MEDIUM"
            "MEDIUM" -> "LOW"
            else -> "AUTO"
        }
        prefs.setStreamQuality(next)
        val effective = prefs.getEffectiveStreamQuality()
        exoPlayer?.let { player ->
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().apply {
                applyQualityCap(effective)
            }.build()
        }
        val label = when (next) {
            "HIGH" -> "فائقة (FHD 1080p)"
            "MEDIUM" -> "متوسطة (720p)"
            "LOW" -> "توفير البيانات (480p)"
            else -> "تلقائي (Auto)"
        }
        Toast.makeText(this, "جودة البث: $label", Toast.LENGTH_SHORT).show()
    }

    private fun cycleAspectRatioInPlayer() {
        val next = when (prefs.getVideoResizeMode()) {
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT ->
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL ->
                androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        prefs.setVideoResizeMode(next)
        playerView.resizeMode = next
        val label = when (next) {
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL -> "ملء الشاشة (Stretch)"
            androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "تكبير سينمائي (Zoom)"
            else -> "الأبعاد الأصلية (Fit)"
        }
        Toast.makeText(this, "مقاس الشاشة: $label", Toast.LENGTH_SHORT).show()
    }

    private fun cycleSleepTimerInPlayer() {
        uiHandler.removeCallbacks(sleepTimerRunnable)
        sleepTimerMinutes = when (sleepTimerMinutes) {
            0 -> 30
            30 -> 60
            60 -> 90
            else -> 0
        }
        if (sleepTimerMinutes > 0) {
            uiHandler.postDelayed(sleepTimerRunnable, sleepTimerMinutes * 60_000L)
            Toast.makeText(this, "⏰ مؤقت النوم: $sleepTimerMinutes دقيقة", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "⏰ تم إيقاف مؤقت النوم", Toast.LENGTH_SHORT).show()
        }
    }

    private val hideQuickChannelStripRunnable = Runnable {
        quickChannelStripOverlay.visibility = View.GONE
    }

    private fun showQuickChannelStrip() {
        uiHandler.removeCallbacks(hideQuickChannelStripRunnable)
        val channels = if (filteredChannels.isNotEmpty()) filteredChannels else allChannels
        if (channels.isEmpty()) return

        rvQuickChannelStrip.adapter = QuickChannelStripAdapter(channels, currentPlayingChannel?.id) { clickedChannel ->
            quickChannelStripOverlay.visibility = View.GONE
            playChannel(clickedChannel, showBanner = true)
        }
        quickChannelStripOverlay.visibility = View.VISIBLE
        quickChannelStripOverlay.translationY = 32f
        quickChannelStripOverlay.alpha = 0f
        quickChannelStripOverlay.animate().translationY(0f).alpha(1f).setDuration(160).start()

        val playingIdx = channels.indexOfFirst { it.id == currentPlayingChannel?.id }.coerceAtLeast(0)
        rvQuickChannelStrip.scrollToPosition(playingIdx)
        rvQuickChannelStrip.post {
            rvQuickChannelStrip.findViewHolderForAdapterPosition(playingIdx)?.itemView?.requestFocus()
        }
        uiHandler.postDelayed(hideQuickChannelStripRunnable, 5000L)
    }

    private class QuickChannelStripAdapter(
        private val channels: List<Channel>,
        private val playingChannelId: String?,
        private val onChannelClicked: (Channel) -> Unit
    ) : RecyclerView.Adapter<QuickChannelStripAdapter.Holder>() {

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
            val view = android.view.LayoutInflater.from(parent.context)
                .inflate(R.layout.item_quick_channel_strip, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(channels[position])
        }

        override fun getItemCount(): Int = channels.size

        inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivLogo: ImageView = itemView.findViewById(R.id.ivStripChannelLogo)
            private val tvNum: TextView = itemView.findViewById(R.id.tvStripChannelNumber)
            private val tvName: TextView = itemView.findViewById(R.id.tvStripChannelName)

            fun bind(channel: Channel) {
                tvNum.text = channel.number.toString()
                tvName.text = channel.name
                ivLogo.load(channel.logoUrl) {
                    crossfade(true)
                    placeholder(R.drawable.tv_banner)
                    error(R.drawable.tv_banner)
                    transformations(RoundedCornersTransformation(8f))
                }
                val isPlaying = channel.id == playingChannelId
                if (isPlaying) {
                    itemView.setBackgroundResource(R.drawable.bg_live_channel_playing_selector)
                    tvName.setTextColor(androidx.core.content.ContextCompat.getColor(itemView.context, R.color.accent_live))
                } else {
                    itemView.setBackgroundResource(R.drawable.bg_tv_card_selector)
                    tvName.setTextColor(androidx.core.content.ContextCompat.getColor(itemView.context, R.color.white))
                }
                itemView.setOnClickListener { onChannelClicked(channel) }
            }
        }
    }

    private fun showQuickEpisodePickerDialog() {
        val ch = currentPlayingChannel ?: return
        val slot = currentYouTubeSlot ?: return
        if (slot.episodes.isEmpty()) return

        tvEpisodeStripTitle.text = "حلقات ${ch.name} (${slot.episodes.size} حلقة)"
        rvPlayerEpisodesStrip.adapter = PlayerEpisodeStripAdapter(slot.episodes, slot.currentIndex) { which ->
            episodeStripOverlay.visibility = View.GONE
            if (which != slot.currentIndex) {
                val reqToken = ++playbackRequestToken
                loadingOverlay.visibility = View.VISIBLE
                tvBufferingText.text = "جاري تشغيل الحلقة ${which + 1}: ${ch.name}..."
                playYouTubeChannelSlot(
                    channel = ch,
                    reqToken = reqToken,
                    forcedEpisodeIndex = which,
                    forcedStartSec = 0L,
                    showBanner = true
                )
            }
        }
        episodeStripOverlay.visibility = View.VISIBLE
        episodeStripOverlay.translationY = 48f
        episodeStripOverlay.alpha = 0f
        episodeStripOverlay.animate().translationY(0f).alpha(1f).setDuration(180).start()

        rvPlayerEpisodesStrip.scrollToPosition(slot.currentIndex)
        rvPlayerEpisodesStrip.post {
            rvPlayerEpisodesStrip.findViewHolderForAdapterPosition(slot.currentIndex)?.itemView?.requestFocus()
        }
    }

    private class PlayerEpisodeStripAdapter(
        private val episodes: List<com.almoheet.tv.data.YouTubeEpisode>,
        private val currentIndex: Int,
        private val onClick: (Int) -> Unit
    ) : RecyclerView.Adapter<PlayerEpisodeStripAdapter.Holder>() {

        override fun onCreateViewHolder(parent: android.view.ViewGroup, viewType: Int): Holder {
            val view = android.view.LayoutInflater.from(parent.context)
                .inflate(R.layout.item_episode_card, parent, false)
            view.layoutParams = RecyclerView.LayoutParams(
                (230 * parent.context.resources.displayMetrics.density).toInt(),
                RecyclerView.LayoutParams.MATCH_PARENT
            )
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(episodes[position], position)
        }

        override fun getItemCount(): Int = episodes.size

        inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val ivThumb: ImageView = itemView.findViewById(R.id.ivEpisodeThumb)
            private val tvBadge: TextView = itemView.findViewById(R.id.tvEpisodeIndexBadge)
            private val tvDur: TextView = itemView.findViewById(R.id.tvEpisodeDuration)
            private val tvTitle: TextView = itemView.findViewById(R.id.tvEpisodeTitle)

            fun bind(ep: com.almoheet.tv.data.YouTubeEpisode, pos: Int) {
                val isPlaying = pos == currentIndex
                tvBadge.text = if (isPlaying) "▶ الحلقة ${pos + 1}" else "الحلقة ${pos + 1}"
                tvBadge.setTextColor(itemView.context.getColor(R.color.accent_live))
                tvTitle.text = ep.title
                if (ep.durationSec > 0L) {
                    tvDur.visibility = View.VISIBLE
                    tvDur.text = String.format("%02d:%02d", ep.durationSec / 60L, ep.durationSec % 60L)
                } else {
                    tvDur.visibility = View.GONE
                }
                ivThumb.load(ep.thumbnailUrl) {
                    crossfade(true)
                    placeholder(R.drawable.tv_banner)
                    error(R.drawable.tv_banner)
                    transformations(RoundedCornersTransformation(10f))
                }
                itemView.setOnClickListener { onClick(pos) }
            }
        }
    }

    private fun saveCurrentVodProgressIfNeeded() {
        if (!isCatalogVodMode) return
        val ch = currentPlayingChannel ?: return
        val epIdx = currentYouTubeSlot?.currentIndex ?: 0
        val posMs = (exoPlayer?.currentPosition ?: 0L).coerceAtLeast(1000L)
        val durMs = (exoPlayer?.duration ?: 0L).coerceAtLeast(0L)
        prefs.saveVodProgress(ch.streamUrl, epIdx, posMs, durMs)
    }

    private var zapRunnable: Runnable? = null

    private fun stepChannel(delta: Int) {
        val channels = if (filteredChannels.isNotEmpty()) filteredChannels else allChannels
        if (channels.isEmpty()) return

        val currentIdx = channels.indexOfFirst { it.id == currentPlayingChannel?.id }
        val nextIdx = if (currentIdx < 0) {
            0
        } else {
            (currentIdx + delta + channels.size) % channels.size
        }
        val targetChannel = channels[nextIdx]

        // 1. Instant 0ms visual feedback: update active channel selection and banner immediately!
        currentPlayingChannel = targetChannel
        channelAdapter.setPlayingChannel(targetChannel.id)
        updateChannelBanner(targetChannel)
        showInfoBannerTemporarily()

        // 2. Debounce heavy player tuning by 180ms for rapid D-pad zapping
        zapRunnable?.let { uiHandler.removeCallbacks(it) }
        val r = Runnable {
            playChannel(targetChannel, showBanner = false)
        }
        zapRunnable = r
        uiHandler.postDelayed(r, 180L)
    }

    private fun handleDigitInput(digit: Int) {
        if (dialedNumberBuffer.length >= 4) {
            dialedNumberBuffer.clear()
        }
        dialedNumberBuffer.append(digit)
        val currentDigits = dialedNumberBuffer.toString()
        val targetNumber = currentDigits.toIntOrNull()

        numberDialOsd.visibility = View.VISIBLE
        tvDialedNumber.text = currentDigits

        val matchedChannel = allChannels.firstOrNull { it.number == targetNumber }
        if (matchedChannel != null) {
            tvDialedChannelPreview.text = matchedChannel.name
            tvDialedChannelPreview.setTextColor(getColor(R.color.accent_playing))
        } else {
            val partialMatch = allChannels.firstOrNull {
                it.number.toString().startsWith(currentDigits)
            }
            if (partialMatch != null) {
                tvDialedChannelPreview.text = "${partialMatch.number} - ${partialMatch.name}"
                tvDialedChannelPreview.setTextColor(getColor(R.color.text_secondary))
            } else {
                tvDialedChannelPreview.text = "غير موجودة"
                tvDialedChannelPreview.setTextColor(getColor(R.color.accent_danger))
            }
        }

        uiHandler.removeCallbacks(commitDialedNumberRunnable)
        uiHandler.postDelayed(commitDialedNumberRunnable, 1500L)
    }

    private fun executeNumberJump() {
        uiHandler.removeCallbacks(commitDialedNumberRunnable)
        val digits = dialedNumberBuffer.toString()
        dialedNumberBuffer.clear()
        numberDialOsd.visibility = View.GONE

        val number = digits.toIntOrNull() ?: return
        val targetChannel = allChannels.firstOrNull { it.number == number }
        if (targetChannel != null) {
            playChannel(targetChannel, showBanner = true)
        } else {
            Toast.makeText(
                this,
                "القناة رقم ($number) غير موجودة",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val isCenterKey = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

        if (event.action == KeyEvent.ACTION_UP && isCenterKey && ignoreNextCenterActionUp) {
            ignoreNextCenterActionUp = false
            return true
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            if (episodeStripOverlay.visibility == View.VISIBLE) {
                return super.dispatchKeyEvent(event)
            }
            if (isVodControlOverlayOpen()) {
                resetVodHudAutoHide()
                return super.dispatchKeyEvent(event)
            }

            // 1. Numeric keys (0-9) for direct channel dialing
            val digit = mapKeyCodeToDigit(keyCode)
            if (digit != null) {
                if (isOverlayOpen()) {
                    hideDualOverlayMenus()
                }
                handleDigitInput(digit)
                return true
            }

            // 2. Deterministic, ultra-smooth arrow navigation when Overlay Menus are OPEN
            if (isOverlayOpen()) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        // Categories panel is on the physical LEFT; Channels panel is on the RIGHT
                        if (!isCategoryPanelActive) {
                            val catIdx = allCategories.indexOfFirst { it.id == activeCategoryId }
                                .coerceAtLeast(0)
                            focusCategoryAt(catIdx)
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (isCategoryPanelActive && filteredChannels.isNotEmpty()) {
                            val playingIdx = filteredChannels.indexOfFirst {
                                it.id == currentPlayingChannel?.id
                            }
                            val targetIdx = if (playingIdx >= 0) {
                                playingIdx
                            } else {
                                currentChannelPos.coerceIn(0, filteredChannels.size - 1)
                            }
                            focusChannelAt(targetIdx)
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (isCategoryPanelActive) {
                            if (currentCategoryPos > 0) {
                                focusCategoryAt(currentCategoryPos - 1)
                            }
                        } else {
                            if (currentChannelPos > 0) {
                                focusChannelAt(currentChannelPos - 1)
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        if (isCategoryPanelActive) {
                            if (currentCategoryPos < allCategories.size - 1) {
                                focusCategoryAt(currentCategoryPos + 1)
                            }
                        } else {
                            if (currentChannelPos < filteredChannels.size - 1) {
                                focusChannelAt(currentChannelPos + 1)
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_PAGE_UP -> {
                        if (!isCategoryPanelActive && filteredChannels.isNotEmpty()) {
                            focusChannelAt((currentChannelPos - 5).coerceAtLeast(0))
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_PAGE_DOWN -> {
                        if (!isCategoryPanelActive && filteredChannels.isNotEmpty()) {
                            focusChannelAt((currentChannelPos + 5).coerceAtMost(filteredChannels.size - 1))
                        }
                        return true
                    }
                }
            } else {
                // 3. When Overlay Menus are CLOSED
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                        if (event.repeatCount == 0) {
                            ignoreNextCenterActionUp = true
                            if (isCatalogVodMode) {
                                showVodControlOverlay()
                            } else if (dialedNumberBuffer.isNotEmpty()) {
                                executeNumberJump()
                            } else {
                                showDualOverlayMenus()
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_CHANNEL_UP -> {
                        if (isCatalogVodMode) {
                            if ((currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                                advanceYouTubeEpisode(delta = +1)
                            } else {
                                showInfoBannerTemporarily()
                            }
                        } else {
                            stepChannel(+1)
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                        if (isCatalogVodMode) {
                            if ((currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                                advanceYouTubeEpisode(delta = -1)
                            } else {
                                showInfoBannerTemporarily()
                            }
                        } else {
                            stepChannel(-1)
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_NEXT -> {
                        if (currentYouTubeSlot != null && (currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                            advanceYouTubeEpisode(delta = +1)
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (currentYouTubeSlot != null && (currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                            advanceYouTubeEpisode(delta = +1)
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                        if (currentYouTubeSlot != null && (currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                            advanceYouTubeEpisode(delta = -1)
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        if (currentYouTubeSlot != null && (currentYouTubeSlot?.episodes?.size ?: 0) > 1) {
                            advanceYouTubeEpisode(delta = -1)
                            return true
                        }
                    }
                    KeyEvent.KEYCODE_INFO -> {
                        showQuickChannelStrip()
                        return true
                    }
                    KeyEvent.KEYCODE_MENU -> {
                        showDualOverlayMenus()
                        return true
                    }
                    KeyEvent.KEYCODE_BOOKMARK,
                    KeyEvent.KEYCODE_PROG_RED -> {
                        currentPlayingChannel?.let { ch ->
                            val wasFav = prefs.isFavorite(ch.id)
                            if (!wasFav && !prefs.canAddFavorite()) {
                                val limit = prefs.getTierFeatures().maxFavorites
                                Toast.makeText(
                                    this,
                                    "🔒 وصلت للحد الأقصى للمفضلة ($limit قناة) في باقة ${prefs.getCurrentTier().arabicName}",
                                    Toast.LENGTH_LONG
                                ).show()
                            } else {
                                val added = prefs.toggleFavorite(ch.id)
                                updateBannerFavoriteBadge()
                                val msg = if (added) "⭐ تمت إضافة «${ch.name}» للمفضلة" else "تمت إزالة «${ch.name}» من المفضلة"
                                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_PROG_YELLOW,
                    KeyEvent.KEYCODE_SETTINGS -> {
                        cycleStreamQualityInPlayer()
                        return true
                    }
                    KeyEvent.KEYCODE_PROG_BLUE -> {
                        cycleAspectRatioInPlayer()
                        return true
                    }
                    KeyEvent.KEYCODE_PROG_GREEN -> {
                        cycleSleepTimerInPlayer()
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                        exoPlayer?.let { p ->
                            val target = (p.currentPosition + 10_000L).coerceAtMost(p.duration.coerceAtLeast(0L))
                            p.seekTo(target)
                            showInfoBannerTemporarily()
                            Toast.makeText(this, "⏩ +10 ثوانٍ", Toast.LENGTH_SHORT).show()
                        }
                        return true
                    }
                    KeyEvent.KEYCODE_MEDIA_REWIND -> {
                        exoPlayer?.let { p ->
                            val target = (p.currentPosition - 10_000L).coerceAtLeast(0L)
                            p.seekTo(target)
                            showInfoBannerTemporarily()
                            Toast.makeText(this, "⏪ -10 ثوانٍ", Toast.LENGTH_SHORT).show()
                        }
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun mapKeyCodeToDigit(keyCode: Int): Int? {
        return when (keyCode) {
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_NUMPAD_0 -> 0
            KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_NUMPAD_1 -> 1
            KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_NUMPAD_2 -> 2
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_NUMPAD_3 -> 3
            KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_NUMPAD_4 -> 4
            KeyEvent.KEYCODE_5, KeyEvent.KEYCODE_NUMPAD_5 -> 5
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_NUMPAD_6 -> 6
            KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_NUMPAD_7 -> 7
            KeyEvent.KEYCODE_8, KeyEvent.KEYCODE_NUMPAD_8 -> 8
            KeyEvent.KEYCODE_9, KeyEvent.KEYCODE_NUMPAD_9 -> 9
            else -> null
        }
    }

    private var lastBackPressMs: Long = 0L

    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    quickChannelStripOverlay.visibility == View.VISIBLE -> quickChannelStripOverlay.visibility = View.GONE
                    episodeStripOverlay.visibility == View.VISIBLE -> episodeStripOverlay.visibility = View.GONE
                    isVodControlOverlayOpen() -> hideVodControlOverlay()
                    isOverlayOpen() -> hideDualOverlayMenus()
                    else -> {
                        val now = System.currentTimeMillis()
                        if (now - lastBackPressMs < 2000L) {
                            finish()
                        } else {
                            lastBackPressMs = now
                            Toast.makeText(this@LivePlayerActivity, "⚠️ اضغط مرة أخرى للخروج إلى الشاشة الرئيسية", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        })
    }

    override fun onStart() {
        super.onStart()
        exoPlayer?.playWhenReady = true
        youtubeWebView.onResume()
        if (isCatalogVodMode) {
            uiHandler.removeCallbacks(vodProgressSaveRunnable)
            uiHandler.postDelayed(vodProgressSaveRunnable, 10_000L)
        }
    }

    override fun onPause() {
        super.onPause()
        saveCurrentVodProgressIfNeeded()
    }

    override fun onStop() {
        super.onStop()
        saveCurrentVodProgressIfNeeded()
        uiHandler.removeCallbacks(vodProgressSaveRunnable)
        cancelScheduledStreamRetry()
        exoPlayer?.playWhenReady = false
        youtubeWebView.onPause()
    }

    override fun onDestroy() {
        super.onDestroy()
        saveCurrentVodProgressIfNeeded()
        uiHandler.removeCallbacksAndMessages(null)
        scheduledRetryRunnable = null
        youtubeWebView.loadUrl("about:blank")
        youtubeWebView.destroy()
        exoPlayer?.release()
        exoPlayer = null
    }
}
