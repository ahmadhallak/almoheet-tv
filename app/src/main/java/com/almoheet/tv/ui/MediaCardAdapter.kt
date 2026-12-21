package com.almoheet.tv.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.RoundedCornersTransformation
import com.almoheet.tv.R
import com.almoheet.tv.data.AppPreferences
import com.almoheet.tv.model.MediaItem

class MediaCardAdapter(
    private var items: List<MediaItem>,
    private val prefs: AppPreferences,
    private val onClick: (MediaItem) -> Unit
) : RecyclerView.Adapter<MediaCardAdapter.Holder>() {

    fun updateItems(newItems: List<MediaItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_media_card, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivPoster: ImageView = itemView.findViewById(R.id.ivMediaPoster)
        private val pbCardProgress: android.widget.ProgressBar = itemView.findViewById(R.id.pbCardProgress)
        private val tvBadge: TextView = itemView.findViewById(R.id.tvMediaBadge)
        private val tvRating: TextView = itemView.findViewById(R.id.tvMediaRating)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvMediaTitle)
        private val tvDesc: TextView = itemView.findViewById(R.id.tvMediaDesc)

        fun bind(item: MediaItem) {
            val isKids = item.section.equals("kids", ignoreCase = true)
            if (isKids) {
                tvBadge.text = "🧸 ${item.badge}"
                tvBadge.setTextColor(itemView.context.getColor(R.color.accent_kids))
            } else {
                tvBadge.text = item.badge
                tvBadge.setTextColor(itemView.context.getColor(R.color.accent_cyan))
            }
            val (savedEp, savedPos) = prefs.getVodProgress(item.streamUrl)
            val savedDur = prefs.getVodDurationMs(item.streamUrl)
            if (savedEp > 0 || savedPos > 0L) {
                tvRating.text = "▶ متابعة ح${savedEp + 1}"
                pbCardProgress.visibility = View.VISIBLE
                pbCardProgress.progress = if (savedDur > 0L) {
                    ((savedPos * 1000L) / savedDur).toInt().coerceIn(80, 1000)
                } else {
                    250
                }
            } else {
                tvRating.text = item.rating
                pbCardProgress.visibility = View.GONE
            }
            tvTitle.text = item.title
            tvDesc.text = item.description

            ivPoster.load(item.posterUrl) {
                crossfade(true)
                placeholder(R.drawable.tv_banner)
                error(R.drawable.tv_banner)
                transformations(RoundedCornersTransformation(14f))
            }

            itemView.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.05f else 1.0f
                val elevationZ = if (hasFocus) 18f else 0f
                val rotX = if (hasFocus) -2f else 0f
                v.animate()
                    .scaleX(scale)
                    .scaleY(scale)
                    .rotationX(rotX)
                    .translationZ(elevationZ)
                    .setDuration(150)
                    .start()
            }

            itemView.setOnClickListener {
                onClick(item)
            }
        }
    }
}
