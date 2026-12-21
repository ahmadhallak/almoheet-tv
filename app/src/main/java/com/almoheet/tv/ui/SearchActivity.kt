package com.almoheet.tv.ui

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.widget.Button
import android.widget.EditText
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.data.GistRepository
import com.almoheet.tv.data.YouTubeChannelEngine
import com.almoheet.tv.model.MediaItem

class SearchActivity : AppCompatActivity() {

    private lateinit var prefs: AppPreferences
    private lateinit var btnBackFromSearch: Button
    private lateinit var etSearchQuery: EditText
    private lateinit var rvSearchResults: RecyclerView

    private var allMediaItems: List<MediaItem> = emptyList()
    private lateinit var searchAdapter: MediaCardAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = AppPreferences(this)
        setContentView(R.layout.activity_search)

        bindViews()
        loadData()
        setupListeners()

        etSearchQuery.requestFocus()
    }

    private fun bindViews() {
        btnBackFromSearch = findViewById(R.id.btnBackFromSearch)
        etSearchQuery = findViewById(R.id.etSearchQuery)
        rvSearchResults = findViewById(R.id.rvSearchResults)

        rvSearchResults.layoutManager = GridLayoutManager(this, 3)
        rvSearchResults.setHasFixedSize(true)
        rvSearchResults.setItemViewCacheSize(20)
        rvSearchResults.itemAnimator = null
    }

    private fun loadData() {
        val payload = GistRepository.getPayload(this)
        // Convert channels to MediaItem representation so we can search unified
        val channelMediaItems = payload.channels.map { ch ->
            MediaItem(
                id = ch.id,
                title = "${ch.number}. ${ch.name}",
                section = "live",
                badge = ch.quality,
                rating = "LIVE 🔴",
                year = "2026",
                description = ch.currentProgram,
                posterUrl = ch.logoUrl,
                streamUrl = ch.streamUrl
            )
        }
        allMediaItems = channelMediaItems + payload.mediaItems
        updateSearchResults("")
    }

    private fun setupListeners() {
        btnBackFromSearch.setOnClickListener { finish() }

        etSearchQuery.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                updateSearchResults(s?.toString().orEmpty())
            }
        })
    }

    private fun normalizeArabic(input: String): String {
        return input.lowercase()
            .replace("[أإآٱ]".toRegex(), "ا")
            .replace("ة".toRegex(), "ه")
            .replace("ى".toRegex(), "ي")
    }

    private fun updateSearchResults(query: String) {
        val trimmed = normalizeArabic(query.trim())
        val filtered = if (trimmed.isEmpty()) {
            allMediaItems // Show all available items for instant browsing
        } else {
            allMediaItems.filter {
                normalizeArabic(it.title).contains(trimmed) ||
                    normalizeArabic(it.description).contains(trimmed) ||
                    normalizeArabic(it.badge).contains(trimmed)
            }
        }

        searchAdapter = MediaCardAdapter(filtered, prefs) { selectedItem ->
            if (selectedItem.section == "series" || (YouTubeChannelEngine.isYouTubeUrl(selectedItem.streamUrl) && !selectedItem.streamUrl.contains("/watch?v="))) {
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
        rvSearchResults.adapter = searchAdapter
    }
}
