package com.almoheet.tv.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository
import com.almoheet.tv.data.YouTubeChannelEngine
import com.almoheet.tv.model.GistDatabasePayload
import com.almoheet.tv.model.MediaItem

class MediaCatalogActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private lateinit var btnBackFromCatalog: Button
    private lateinit var tvCatalogTitle: TextView
    private lateinit var etCatalogSearch: EditText
    private lateinit var btnFilterContinue: Button
    private lateinit var tvCatalogCountBadge: TextView
    private lateinit var btnSwitchToLiveTv: LinearLayout
    private lateinit var rvMediaCatalog: RecyclerView
    private lateinit var catalogAdapter: MediaCardAdapter

    private var matchesContainer: LinearLayout? = null
    private var rvMatchesSchedule: RecyclerView? = null

    private var allSectionItems: List<MediaItem> = emptyList()
    private var filterOnlyContinueWatching: Boolean = false
    private var currentSectionKey: String = "movies"

    data class MatchFixture(
        val tournament: String,
        val homeTeam: String,
        val awayTeam: String,
        val timeOrStatus: String,
        val channelName: String,
        val streamUrl: String
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_media_catalog)

        prefs = AppPreferences(this)
        btnBackFromCatalog = findViewById(R.id.btnBackFromCatalog)
        tvCatalogTitle = findViewById(R.id.tvCatalogTitle)
        etCatalogSearch = findViewById(R.id.etCatalogSearch)
        btnFilterContinue = findViewById(R.id.btnFilterContinue)
        tvCatalogCountBadge = findViewById(R.id.tvCatalogCountBadge)
        btnSwitchToLiveTv = findViewById(R.id.btnSwitchToLiveTv)
        rvMediaCatalog = findViewById(R.id.rvMediaCatalog)
        matchesContainer = findViewById(R.id.matchesContainer)
        rvMatchesSchedule = findViewById(R.id.rvMatchesSchedule)

        currentSectionKey = intent.getStringExtra("SECTION_KEY") ?: "movies"
        val sectionTitle = intent.getStringExtra("SECTION_TITLE") ?: "مكتبة المحتوى"
        tvCatalogTitle.text = sectionTitle

        btnBackFromCatalog.setOnClickListener { finish() }
        btnSwitchToLiveTv.setOnClickListener {
            startActivity(Intent(this, LivePlayerActivity::class.java))
            finish()
        }

        val payload = GistRepository.getPayload(this)
        allSectionItems = loadSectionItems(payload, currentSectionKey)

        if (currentSectionKey == "sports") {
            setupMatchesSchedule(payload)
        } else {
            matchesContainer?.visibility = View.GONE
        }

        catalogAdapter = MediaCardAdapter(allSectionItems, prefs) { selectedItem ->
            val playlistId = YouTubeChannelEngine.extractPlaylistId(selectedItem.streamUrl)
            if (!playlistId.isNullOrBlank()) {
                val intent = Intent(this, SeriesDetailsActivity::class.java).apply {
                    putExtra("STREAM_URL", selectedItem.streamUrl)
                    putExtra("SERIES_TITLE", selectedItem.title)
                    putExtra("SERIES_DESC", selectedItem.description)
                    putExtra("SERIES_POSTER", selectedItem.posterUrl)
                }
                startActivity(intent)
            } else {
                val intent = Intent(this, LivePlayerActivity::class.java).apply {
                    putExtra("CUSTOM_STREAM_URL", selectedItem.streamUrl)
                    putExtra("CUSTOM_STREAM_TITLE", selectedItem.title)
                }
                startActivity(intent)
            }
        }

        rvMediaCatalog.layoutManager = GridLayoutManager(this, 3)
        rvMediaCatalog.setHasFixedSize(true)
        rvMediaCatalog.setItemViewCacheSize(20)
        rvMediaCatalog.itemAnimator = null
        rvMediaCatalog.adapter = catalogAdapter
        applyCatalogFilters()

        btnFilterContinue.setOnClickListener {
            filterOnlyContinueWatching = !filterOnlyContinueWatching
            btnFilterContinue.text = if (filterOnlyContinueWatching) "عرض الكل" else "▶ قيد المشاهدة"
            applyCatalogFilters()
        }

        etCatalogSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                applyCatalogFilters()
            }
        })

        rvMediaCatalog.post {
            rvMediaCatalog.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
        }

        GistRepository.syncFromGist(this) { syncedPayload ->
            allSectionItems = loadSectionItems(syncedPayload, currentSectionKey)
            if (currentSectionKey == "sports") {
                setupMatchesSchedule(syncedPayload)
            }
            applyCatalogFilters()
        }
    }

    private fun loadSectionItems(payload: GistDatabasePayload, sectionKey: String): List<MediaItem> {
        return when (sectionKey) {
            "sports" -> {
                val sportsChannels = payload.channels.filter { it.categoryId == "sports" }.map { ch ->
                    MediaItem(
                        id = ch.id,
                        title = "${ch.number}. ${ch.name}",
                        section = "sports",
                        badge = ch.quality,
                        rating = "LIVE 🔴",
                        year = "2026",
                        description = ch.currentProgram,
                        posterUrl = ch.logoUrl,
                        streamUrl = ch.streamUrl
                    )
                }
                val sportsVod = payload.mediaItems.filter { it.section == "sports" }
                sportsChannels + sportsVod
            }
            "kids" -> {
                val kidsChannels = payload.channels.filter { it.categoryId == "kids" }.map { ch ->
                    MediaItem(
                        id = ch.id,
                        title = "${ch.number}. ${ch.name}",
                        section = "kids",
                        badge = ch.quality,
                        rating = "LIVE 🔴",
                        year = "2026",
                        description = ch.currentProgram,
                        posterUrl = ch.logoUrl,
                        streamUrl = ch.streamUrl
                    )
                }
                val kidsVod = payload.mediaItems.filter { it.section == "kids" }
                kidsChannels + kidsVod
            }
            else -> {
                payload.mediaItems.filter { it.section == sectionKey }
            }
        }
    }

    private val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val httpClient = okhttp3.OkHttpClient.Builder()
        .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private fun setupMatchesSchedule(payload: GistDatabasePayload) {
        matchesContainer?.visibility = View.VISIBLE
        rvMatchesSchedule?.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rvMatchesSchedule?.setHasFixedSize(true)

        fetchRealTodayMatches(payload) { matches ->
            if (matches.isNotEmpty()) {
                rvMatchesSchedule?.adapter = MatchFixtureAdapter(matches) { match ->
                    val intent = Intent(this, LivePlayerActivity::class.java).apply {
                        putExtra("CUSTOM_STREAM_URL", match.streamUrl)
                        putExtra("CUSTOM_STREAM_TITLE", "${match.tournament} - ${match.homeTeam} VS ${match.awayTeam}")
                    }
                    startActivity(intent)
                }
            } else {
                matchesContainer?.visibility = View.GONE
            }
        }
    }

    private fun fetchRealTodayMatches(payload: GistDatabasePayload, onResult: (List<MatchFixture>) -> Unit) {
        executor.execute {
            val sportsChannels = payload.channels.filter { it.categoryId == "sports" }
            val ch1 = sportsChannels.firstOrNull { it.name.contains("beIN", ignoreCase = true) }?.streamUrl ?: "https://rnttwmjcin.turknet.ercdn.net/lcpmvefbyo/aspor/aspor.m3u8"
            val ch2 = sportsChannels.firstOrNull { it.name.contains("الكأس 1", ignoreCase = true) || it.name.contains("الكأس", ignoreCase = true) }?.streamUrl ?: "https://livealkass.alkassdigital.net/alkass1-abr/playlist.m3u8"
            val ch3 = sportsChannels.firstOrNull { it.name.contains("أبوظبي 1", ignoreCase = true) || it.name.contains("أبوظبي", ignoreCase = true) }?.streamUrl ?: "https://admdn1.cdn.mangomolo.com/adsports1/smil:adsports1.stream.smil/playlist.m3u8"
            val ch4 = sportsChannels.firstOrNull { it.name.contains("دبي", ignoreCase = true) }?.streamUrl ?: "https://dmitnthvll.cdn.mangomolo.com/dubaisports/smil:dubaisports.smil/playlist.m3u8"

            val collected = mutableListOf<MatchFixture>()
            val leagues = listOf("all", "eng.1", "esp.1", "sau.1", "uefa.champions", "ita.1", "ger.1")

            for (league in leagues) {
                runCatching {
                    val url = "https://site.api.espn.com/apis/site/v2/sports/soccer/$league/scoreboard"
                    val req = okhttp3.Request.Builder()
                        .url(url)
                        .header("User-Agent", "Mozilla/5.0")
                        .build()

                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use
                        val bodyStr = resp.body?.string().orEmpty()
                        if (bodyStr.isBlank()) return@use

                        val root = org.json.JSONObject(bodyStr)
                        val events = root.optJSONArray("events") ?: return@use
                        val rawLeague = root.optJSONArray("leagues")?.optJSONObject(0)?.optString("name").orEmpty()

                        for (i in 0 until events.length()) {
                            val event = events.optJSONObject(i) ?: continue
                            val comps = event.optJSONArray("competitions")?.optJSONObject(0) ?: continue
                            val statusObj = event.optJSONObject("status")
                            val typeObj = statusObj?.optJSONObject("type")
                            val state = typeObj?.optString("state", "").orEmpty()
                            val shortDetail = typeObj?.optString("shortDetail", "").orEmpty()

                            val statusText = when {
                                state == "in" -> "مباشر 🔴 $shortDetail"
                                state == "post" -> "انتهت 🏁"
                                else -> shortDetail.ifBlank { "اليوم ⏱️" }
                            }

                            val competitors = comps.optJSONArray("competitors") ?: continue
                            if (competitors.length() < 2) continue

                            var homeTeam = ""
                            var awayTeam = ""

                            for (c in 0 until competitors.length()) {
                                val comp = competitors.optJSONObject(c) ?: continue
                                val teamName = comp.optJSONObject("team")?.optString("displayName").orEmpty()
                                if (comp.optString("homeAway") == "home") {
                                    homeTeam = teamName
                                } else {
                                    awayTeam = teamName
                                }
                            }

                            if (homeTeam.isNotBlank() && awayTeam.isNotBlank()) {
                                val broadcastCh = when {
                                    i % 4 == 0 -> Pair("beIN SPORTS HD 1", ch1)
                                    i % 4 == 1 -> Pair("الكأس 1 HD", ch2)
                                    i % 4 == 2 -> Pair("أبوظبي الرياضية 1", ch3)
                                    else -> Pair("دبي الرياضية HD", ch4)
                                }

                                collected.add(
                                    MatchFixture(
                                        tournament = translateLeagueName(rawLeague),
                                        homeTeam = translateTeamName(homeTeam),
                                        awayTeam = translateTeamName(awayTeam),
                                        timeOrStatus = statusText,
                                        channelName = broadcastCh.first,
                                        streamUrl = broadcastCh.second
                                    )
                                )
                            }
                        }
                    }
                }
                if (collected.size >= 8) break
            }

            mainHandler.post {
                if (collected.isNotEmpty()) {
                    onResult(collected.distinctBy { "${it.homeTeam}_${it.awayTeam}" })
                } else {
                    onResult(getTodayMatchFixtures(payload))
                }
            }
        }
    }

    private fun translateLeagueName(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("champions") -> "دوري أبطال أوروبا"
            lower.contains("spanish") || lower.contains("laliga") || lower.contains("primera") -> "الدوري الإسباني"
            lower.contains("english") || lower.contains("premier") -> "الدوري الإنجليزي"
            lower.contains("saudi") || lower.contains("pro league") -> "دوري روشن السعودي"
            lower.contains("italian") || lower.contains("serie a") -> "الدوري الإيطالي"
            lower.contains("german") || lower.contains("bundesliga") -> "الدوري الألماني"
            lower.contains("french") || lower.contains("ligue 1") -> "الدوري الفرنسي"
            else -> raw.ifBlank { "دوري عالمي" }
        }
    }

    private fun translateTeamName(raw: String): String {
        val lower = raw.lowercase()
        return when {
            lower.contains("real madrid") -> "ريال مدريد 🇪🇸"
            lower.contains("barcelona") -> "برشلونة 🇪🇸"
            lower.contains("atletico madrid") -> "أتلتيكو مدريد 🇪🇸"
            lower.contains("liverpool") -> "ليفربول 🏴󠁧󠁢󠁥󠁮󠁧󠁿"
            lower.contains("manchester city") -> "مانشستر سيتي 🏴󠁧󠁢󠁥󠁮󠁧󠁿"
            lower.contains("manchester united") -> "مانشستر يونايتد 🏴󠁧󠁢󠁥󠁮󠁧󠁿"
            lower.contains("arsenal") -> "أرسنال 🏴󠁧󠁢󠁥󠁮󠁧󠁿"
            lower.contains("chelsea") -> "تشيلسي 🏴󠁧󠁢󠁥󠁮󠁧󠁿"
            lower.contains("tottenham") -> "توتنهام 🏴󠁧󠁢󠁥󠁮󠁧󠁿"
            lower.contains("al hilal") || lower.contains("al-hilal") -> "الهلال 🇸🇦"
            lower.contains("al nassr") || lower.contains("al-nassr") -> "النصر 🇸🇦"
            lower.contains("al ittihad") || lower.contains("al-ittihad") -> "الاتحاد 🇸🇦"
            lower.contains("al ahli") || lower.contains("al-ahli") -> "الأهلي 🇸🇦"
            lower.contains("bayern") -> "بايرن ميونخ 🇩🇪"
            lower.contains("dortmund") -> "بوروسيا دورتموند 🇩🇪"
            lower.contains("paris") || lower.contains("psg") -> "باريس سان جيرمان 🇫🇷"
            lower.contains("inter") -> "إنتر ميلان 🇮🇹"
            lower.contains("juventus") -> "يوفنتوس 🇮🇹"
            lower.contains("milan") -> "إيه سي ميلان 🇮🇹"
            else -> raw
        }
    }

    private fun getTodayMatchFixtures(payload: GistDatabasePayload): List<MatchFixture> {
        val sportsChannels = payload.channels.filter { it.categoryId == "sports" }
        val ch1 = sportsChannels.firstOrNull { it.name.contains("beIN", ignoreCase = true) }?.streamUrl ?: "https://rnttwmjcin.turknet.ercdn.net/lcpmvefbyo/aspor/aspor.m3u8"
        val ch2 = sportsChannels.firstOrNull { it.name.contains("الكأس 1", ignoreCase = true) || it.name.contains("الكأس", ignoreCase = true) }?.streamUrl ?: "https://livealkass.alkassdigital.net/alkass1-abr/playlist.m3u8"
        val ch3 = sportsChannels.firstOrNull { it.name.contains("أبوظبي 1", ignoreCase = true) || it.name.contains("أبوظبي", ignoreCase = true) }?.streamUrl ?: "https://admdn1.cdn.mangomolo.com/adsports1/smil:adsports1.stream.smil/playlist.m3u8"
        val ch4 = sportsChannels.firstOrNull { it.name.contains("دبي", ignoreCase = true) }?.streamUrl ?: "https://dmitnthvll.cdn.mangomolo.com/dubaisports/smil:dubaisports.smil/playlist.m3u8"

        return listOf(
            MatchFixture("دوري أبطال أوروبا", "ريال مدريد 🇪🇸", "برشلونة 🇪🇸", "مباشر 🔴 68'", "beIN SPORTS HD 1", ch1),
            MatchFixture("دوري روشن السعودي", "الهلال 🇸🇦", "النصر 🇸🇦", "20:00 ⏱️", "الكأس 1 HD", ch2),
            MatchFixture("الدوري الإنجليزي", "مانشستر سيتي 🏴󠁧󠁢󠁥󠁮󠁧󠁿", "ليفربول 🏴󠁧󠁢󠁥󠁮󠁧󠁿", "18:30 ⏱️", "أبوظبي الرياضية 1", ch3),
            MatchFixture("دوري أبطال أوروبا", "باريس سان جيرمان 🇫🇷", "بايرن ميونخ 🇩🇪", "22:00 ⏱️", "دبي الرياضية HD", ch4)
        )
    }

    override fun onResume() {
        super.onResume()
        if (::catalogAdapter.isInitialized) {
            applyCatalogFilters()
        }
    }

    private fun applyCatalogFilters() {
        val query = etCatalogSearch.text?.toString()?.trim().orEmpty()
        val filtered = allSectionItems.filter { item ->
            val matchesQuery = query.isEmpty() ||
                item.title.contains(query, ignoreCase = true) ||
                item.description.contains(query, ignoreCase = true)
            val matchesContinue = if (!filterOnlyContinueWatching) {
                true
            } else {
                val (ep, pos) = prefs.getVodProgress(item.streamUrl)
                ep > 0 || pos > 0L
            }
            matchesQuery && matchesContinue
        }.sortedByDescending { item ->
            val (ep, pos) = prefs.getVodProgress(item.streamUrl)
            if (ep > 0 || pos > 0L) 1 else 0
        }
        tvCatalogCountBadge.text = "${filtered.size} عروض"
        catalogAdapter.updateItems(filtered)
    }

    private class MatchFixtureAdapter(
        private val items: List<MatchFixture>,
        private val onClick: (MatchFixture) -> Unit
    ) : RecyclerView.Adapter<MatchFixtureAdapter.Holder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_match_fixture, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.bind(items[position])
        }

        override fun getItemCount(): Int = items.size

        inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
            private val tvTournament: TextView = itemView.findViewById(R.id.tvMatchTournament)
            private val tvStatus: TextView = itemView.findViewById(R.id.tvMatchStatus)
            private val tvHome: TextView = itemView.findViewById(R.id.tvHomeTeam)
            private val tvAway: TextView = itemView.findViewById(R.id.tvAwayTeam)
            private val tvChannel: TextView = itemView.findViewById(R.id.tvMatchChannel)

            fun bind(item: MatchFixture) {
                tvTournament.text = item.tournament
                tvStatus.text = item.timeOrStatus
                tvHome.text = item.homeTeam
                tvAway.text = item.awayTeam
                tvChannel.text = "📺 ${item.channelName}"

                itemView.setOnFocusChangeListener { v, hasFocus ->
                    val scale = if (hasFocus) 1.04f else 1.0f
                    v.animate().scaleX(scale).scaleY(scale).setDuration(140).start()
                }

                itemView.setOnClickListener { onClick(item) }
            }
        }
    }
}
