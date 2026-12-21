package com.almoheet.tv.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.RoundedCornersTransformation
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.YouTubeChannelEngine
import com.almoheet.tv.data.YouTubeEpisode

class SeriesDetailsActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private lateinit var btnBackFromDetails: Button
    private lateinit var tvDetailsTitle: TextView
    private lateinit var tvDetailsSubtitle: TextView
    private lateinit var btnRestartSeries: Button
    private lateinit var btnResumeSeries: Button
    private lateinit var pbEpisodesLoading: ProgressBar
    private lateinit var rvEpisodesGrid: RecyclerView
    private lateinit var ivSeriesCover: ImageView

    private var streamUrl: String = ""
    private var seriesTitle: String = ""
    private var cachedEpisodes: List<YouTubeEpisode> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_series_details)

        prefs = AppPreferences(this)
        btnBackFromDetails = findViewById(R.id.btnBackFromDetails)
        tvDetailsTitle = findViewById(R.id.tvDetailsTitle)
        tvDetailsSubtitle = findViewById(R.id.tvDetailsSubtitle)
        btnRestartSeries = findViewById(R.id.btnRestartSeries)
        btnResumeSeries = findViewById(R.id.btnResumeSeries)
        pbEpisodesLoading = findViewById(R.id.pbEpisodesLoading)
        rvEpisodesGrid = findViewById(R.id.rvEpisodesGrid)
        ivSeriesCover = findViewById(R.id.ivSeriesCover)

        streamUrl = intent.getStringExtra("STREAM_URL").orEmpty()
        seriesTitle = intent.getStringExtra("SERIES_TITLE") ?: "تفاصيل العرض"
        val description = intent.getStringExtra("SERIES_DESC").orEmpty()
        val posterUrl = intent.getStringExtra("SERIES_POSTER").orEmpty()
        val finalPoster = posterUrl.ifBlank { "https://images.unsplash.com/photo-1489599849927-2ee91cede3ba?w=500&auto=format&fit=crop&q=80" }

        tvDetailsTitle.text = seriesTitle
        tvDetailsSubtitle.text = description.ifBlank { "جاري تحميل الحلقات..." }
        loadCover(finalPoster)

        btnBackFromDetails.setOnClickListener { finish() }

        updateResumeButtonLabel()
        btnRestartSeries.setOnClickListener {
            launchEpisodePlayer(0, 0L)
        }
        btnResumeSeries.setOnClickListener {
            val (savedEp, savedPosMs) = prefs.getVodProgress(streamUrl)
            launchEpisodePlayer(savedEp, savedPosMs / 1000L)
        }

        rvEpisodesGrid.layoutManager = GridLayoutManager(this, 4)

        val playlistId = YouTubeChannelEngine.extractPlaylistId(streamUrl)
        if (playlistId.isNullOrBlank()) {
            val syntheticEpisodes = (1..30).map { idx ->
                YouTubeEpisode(
                    videoId = "ep_$idx",
                    title = "$seriesTitle - الحلقة $idx",
                    durationSec = 2700L,
                    thumbnailUrl = finalPoster
                )
            }
            cachedEpisodes = syntheticEpisodes
            pbEpisodesLoading.visibility = View.GONE
            tvDetailsSubtitle.text = "30 حلقة متوفرة • اختر الحلقة للمشاهدة"

            val (savedEpIdx, savedPosMs) = prefs.getVodProgress(streamUrl)
            rvEpisodesGrid.adapter = EpisodeAdapter(syntheticEpisodes, savedEpIdx, savedPosMs,
                onClick = { index ->
                    val startSec = if (index == savedEpIdx && savedPosMs > 3_000L) savedPosMs / 1000L else 0L
                    launchEpisodePlayer(index, startSec)
                },
                onLongClick = { index ->
                    downloadEpisodeAsync(syntheticEpisodes[index])
                }
            )
            return
        }

        YouTubeChannelEngine.getPlaylistEpisodesAsync(playlistId) { episodes ->
            cachedEpisodes = episodes
            pbEpisodesLoading.visibility = View.GONE
            if (episodes.isEmpty()) {
                tvDetailsSubtitle.text = "اضغط تشغيل لبدء العرض مباشرة"
                btnResumeSeries.requestFocus()
                return@getPlaylistEpisodesAsync
            }

            tvDetailsSubtitle.text = "${episodes.size} حلقة متوفرة • اختر الحلقة للمشاهدة"
            if (posterUrl.isBlank() && episodes.firstOrNull()?.thumbnailUrl?.isNotBlank() == true) {
                loadCover(episodes.first().thumbnailUrl)
            }
            val (savedEpIdx, savedPosMs) = prefs.getVodProgress(streamUrl)
            rvEpisodesGrid.adapter = EpisodeAdapter(episodes, savedEpIdx, savedPosMs,
                onClick = { index ->
                    val startSec = if (index == savedEpIdx && savedPosMs > 3_000L) savedPosMs / 1000L else 0L
                    launchEpisodePlayer(index, startSec)
                },
                onLongClick = { index ->
                    downloadEpisodeAsync(episodes[index])
                }
            )
            rvEpisodesGrid.post {
                val targetPos = savedEpIdx.coerceIn(0, episodes.size - 1)
                rvEpisodesGrid.scrollToPosition(targetPos)
                rvEpisodesGrid.post {
                    rvEpisodesGrid.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                        ?: btnResumeSeries.requestFocus()
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        updateResumeButtonLabel()
    }

    private fun updateResumeButtonLabel() {
        val (savedEp, savedPosMs) = prefs.getVodProgress(streamUrl)
        if (savedEp > 0 || savedPosMs > 0L) {
            val mins = (savedPosMs / 60_000L)
            btnResumeSeries.text = "▶ متابعة (الحلقة ${savedEp + 1} • د $mins)"
            btnRestartSeries.visibility = View.VISIBLE
        } else {
            btnResumeSeries.text = "▶ تشغيل الحلقة 1"
            btnRestartSeries.visibility = View.GONE
        }
    }

    private fun loadCover(url: String) {
        ivSeriesCover.load(url) {
            crossfade(true)
            placeholder(R.drawable.tv_banner)
            error(R.drawable.tv_banner)
            transformations(RoundedCornersTransformation(12f))
        }
        val ivBackdrop: ImageView = findViewById(R.id.ivSeriesBackdrop)
        ivBackdrop.load(url) {
            crossfade(true)
        }
    }

    private fun launchEpisodePlayer(episodeIndex: Int, startSec: Long) {
        val targetEpUrl = if (cachedEpisodes.isNotEmpty() && episodeIndex in cachedEpisodes.indices) {
            val vid = cachedEpisodes[episodeIndex].videoId
            if (vid.startsWith("ep_") || !YouTubeChannelEngine.isYouTubeUrl(streamUrl)) {
                streamUrl
            } else {
                "https://www.youtube.com/watch?v=$vid"
            }
        } else {
            streamUrl
        }
        val epTitle = if (cachedEpisodes.isNotEmpty() && episodeIndex in cachedEpisodes.indices) {
            "$seriesTitle - ${cachedEpisodes[episodeIndex].title}"
        } else {
            seriesTitle
        }

        val intent = Intent(this, LivePlayerActivity::class.java).apply {
            putExtra("CUSTOM_STREAM_URL", targetEpUrl)
            putExtra("CUSTOM_STREAM_TITLE", epTitle)
            putExtra("START_OFFSET_SEC", startSec)
            putExtra("EPISODE_INDEX", episodeIndex)
        }
        startActivity(intent)
    }

    private fun downloadEpisodeAsync(episode: YouTubeEpisode) {
        android.widget.Toast.makeText(this, "⏳ جاري تجهيز رابط تنزيل: ${episode.title}...", android.widget.Toast.LENGTH_SHORT).show()
        YouTubeChannelEngine.resolveDirectStreamUrlAsync(episode.videoId) { directUrl ->
            if (!directUrl.isNullOrBlank()) {
                val request = android.app.DownloadManager.Request(android.net.Uri.parse(directUrl))
                    .setTitle("تنزيل حلقة: ${episode.title}")
                    .setDescription("جاري التحميل للمشاهدة بدون إنترنت...")
                    .setNotificationVisibility(android.app.DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                    .setDestinationInExternalFilesDir(this, android.os.Environment.DIRECTORY_MOVIES, "AlMoheetTV_${episode.videoId}.mp4")
                    .setAllowedOverMetered(true)
                    .setAllowedOverRoaming(true)

                val dm = getSystemService(android.content.Context.DOWNLOAD_SERVICE) as android.app.DownloadManager
                dm.enqueue(request)
                android.widget.Toast.makeText(this, "📥 بدأت عملية التنزيل في الخلفية. ستظهر الإشعار عند الاكتمال", android.widget.Toast.LENGTH_LONG).show()
            } else {
                android.widget.Toast.makeText(this, "❌ تعذر جلب رابط التنزيل المباشر لهذه الحلقة", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    private class EpisodeAdapter(
        private val episodes: List<YouTubeEpisode>,
        private val resumedEpisodeIndex: Int,
        private val resumedPosMs: Long,
        private val onClick: (Int) -> Unit,
        private val onLongClick: (Int) -> Unit
    ) : RecyclerView.Adapter<EpisodeAdapter.Holder>() {

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_episode_card, parent, false)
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
            private val pbProgress: ProgressBar = itemView.findViewById(R.id.pbEpisodeProgress)

            fun bind(ep: YouTubeEpisode, pos: Int) {
                val isResumed = pos == resumedEpisodeIndex && (resumedEpisodeIndex > 0 || resumedPosMs > 0L)
                tvBadge.text = if (isResumed) "▶ متابعة الحلقة ${pos + 1}" else "الحلقة ${pos + 1}"
                tvBadge.setTextColor(
                    itemView.context.getColor(if (isResumed) R.color.accent_gold else R.color.accent_cyan)
                )
                tvTitle.text = ep.title
                val totalSec = ep.durationSec.coerceAtLeast(0L)
                if (totalSec > 0L) {
                    tvDur.visibility = View.VISIBLE
                    val hours = totalSec / 3600L
                    val min = (totalSec % 3600L) / 60L
                    val sec = totalSec % 60L
                    tvDur.text = if (hours > 0L) {
                        String.format("%d:%02d:%02d", hours, min, sec)
                    } else {
                        String.format("%02d:%02d", min, sec)
                    }
                } else {
                    tvDur.visibility = View.GONE
                }

                if (isResumed && resumedPosMs > 0L) {
                    pbProgress.visibility = View.VISIBLE
                    pbProgress.progress = if (totalSec > 0L) {
                        ((resumedPosMs / 1000.0) / totalSec * 1000.0).toInt().coerceIn(20, 1000)
                    } else {
                        250
                    }
                } else {
                    pbProgress.visibility = View.GONE
                }

                ivThumb.load(ep.thumbnailUrl) {
                    crossfade(true)
                    placeholder(R.drawable.tv_banner)
                    error(R.drawable.tv_banner)
                    transformations(RoundedCornersTransformation(14f))
                }

                itemView.setOnClickListener { onClick(pos) }
                itemView.setOnLongClickListener {
                    onLongClick(pos)
                    true
                }
            }
        }
    }
}
