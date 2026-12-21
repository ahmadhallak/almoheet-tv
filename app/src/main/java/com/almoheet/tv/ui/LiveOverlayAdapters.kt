package com.almoheet.tv.ui

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import coil.load
import coil.transform.RoundedCornersTransformation
import com.almoheet.tv.R
import com.almoheet.tv.data.YouTubeChannelEngine
import com.almoheet.tv.model.Channel
import com.almoheet.tv.model.ChannelCategory

class CategoryOverlayAdapter(
    private var categories: List<ChannelCategory>,
    private var selectedCategoryId: String,
    private val countProvider: (String) -> Int,
    private val onCategoryFocused: (ChannelCategory, Int) -> Unit,
    private val onCategoryClicked: (ChannelCategory, Int) -> Unit
) : RecyclerView.Adapter<CategoryOverlayAdapter.CategoryViewHolder>() {

    companion object {
        const val PAYLOAD_STATE = "PAYLOAD_STATE"
    }

    fun updateCategories(newCategories: List<ChannelCategory>, activeCatId: String) {
        categories = newCategories
        selectedCategoryId = activeCatId
        notifyDataSetChanged()
    }

    fun setSelectedCategory(categoryId: String) {
        if (selectedCategoryId == categoryId) {
            notifyItemRangeChanged(0, categories.size, PAYLOAD_STATE)
            return
        }
        val oldId = selectedCategoryId
        selectedCategoryId = categoryId
        val oldIdx = categories.indexOfFirst { it.id == oldId }
        val newIdx = categories.indexOfFirst { it.id == categoryId }
        if (oldIdx >= 0) notifyItemChanged(oldIdx, PAYLOAD_STATE)
        if (newIdx >= 0) notifyItemChanged(newIdx, PAYLOAD_STATE)
    }

    fun refreshCountsInPlace() {
        notifyItemRangeChanged(0, categories.size, PAYLOAD_STATE)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CategoryViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_overlay_category, parent, false)
        return CategoryViewHolder(view)
    }

    override fun onBindViewHolder(holder: CategoryViewHolder, position: Int) {
        holder.bind(categories[position], fullBind = true)
    }

    override fun onBindViewHolder(
        holder: CategoryViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isNotEmpty()) {
            holder.bind(categories[position], fullBind = false)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun getItemCount(): Int = categories.size

    inner class CategoryViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvIcon: TextView = itemView.findViewById(R.id.tvCategoryIcon)
        private val tvName: TextView = itemView.findViewById(R.id.tvCategoryName)
        private val tvCount: TextView = itemView.findViewById(R.id.tvCategoryCount)

        fun bind(category: ChannelCategory, fullBind: Boolean) {
            if (fullBind) {
                tvIcon.text = category.icon
                tvName.text = category.name
            }
            tvCount.text = countProvider(category.id).toString()

            val isSelected = category.id == selectedCategoryId
            itemView.isSelected = isSelected
            tvName.setTextColor(
                ContextCompat.getColor(
                    itemView.context,
                    if (isSelected) R.color.accent_live else R.color.white
                )
            )

            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onCategoryFocused(categories[pos], pos)
                    }
                }
            }

            itemView.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onCategoryClicked(categories[pos], pos)
                }
            }
        }
    }
}

class ChannelOverlayAdapter(
    private var channels: List<Channel>,
    private var playingChannelId: String?,
    private val isFavoriteProvider: (String) -> Boolean,
    private val onChannelFocused: (Int) -> Unit,
    private val onChannelClicked: (Channel) -> Unit,
    private val onToggleFavorite: (Channel, Int) -> Unit
) : RecyclerView.Adapter<ChannelOverlayAdapter.ChannelViewHolder>() {

    companion object {
        const val PAYLOAD_STATE = "PAYLOAD_CHANNEL_STATE"
    }

    private val longPressHandler = Handler(Looper.getMainLooper())
    private var longPressTriggered = false
    private var pendingLongPressRunnable: Runnable? = null

    fun updateChannels(newChannels: List<Channel>, currentPlayingId: String?) {
        channels = newChannels
        playingChannelId = currentPlayingId
        notifyDataSetChanged()
    }

    fun setPlayingChannel(channelId: String?) {
        playingChannelId = channelId
        notifyItemRangeChanged(0, channels.size, PAYLOAD_STATE)
    }

    fun refreshItemState(position: Int) {
        if (position in channels.indices) {
            notifyItemChanged(position, PAYLOAD_STATE)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChannelViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_overlay_channel, parent, false)
        return ChannelViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChannelViewHolder, position: Int) {
        holder.bind(channels[position], fullBind = true)
    }

    override fun onBindViewHolder(
        holder: ChannelViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.isNotEmpty()) {
            holder.bind(channels[position], fullBind = false)
        } else {
            super.onBindViewHolder(holder, position, payloads)
        }
    }

    override fun getItemCount(): Int = channels.size

    inner class ChannelViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvNumber: TextView = itemView.findViewById(R.id.tvChannelNumber)
        private val ivLogo: ImageView = itemView.findViewById(R.id.ivChannelLogo)
        private val tvName: TextView = itemView.findViewById(R.id.tvChannelName)
        private val tvSubStatus: TextView = itemView.findViewById(R.id.tvChannelSubStatus)
        private val tvFavStar: TextView = itemView.findViewById(R.id.tvFavoriteStar)
        private var centerKeyDownOnItem: Boolean = false

        fun bind(channel: Channel, fullBind: Boolean) {
            val isPlaying = channel.id == playingChannelId
            val isFav = isFavoriteProvider(channel.id)

            tvNumber.text = channel.number.toString()
            tvName.text = channel.name

            val isYtPlaylist = YouTubeChannelEngine.extractPlaylistId(channel.streamUrl) != null
            val qualityBadge = if (isYtPlaylist && !channel.quality.contains("24/7")) {
                "▶️ 24/7 • ${channel.quality}"
            } else {
                channel.quality
            }

            if (isPlaying) {
                itemView.setBackgroundResource(R.drawable.bg_live_channel_playing_selector)
                tvName.setTextColor(ContextCompat.getColor(itemView.context, R.color.accent_live))
                tvSubStatus.text = "🟢 قيد التشغيل • $qualityBadge"
                tvSubStatus.setTextColor(ContextCompat.getColor(itemView.context, R.color.accent_live))
            } else {
                itemView.setBackgroundResource(R.drawable.bg_live_overlay_item_selector)
                tvName.setTextColor(ContextCompat.getColor(itemView.context, R.color.white))
                tvSubStatus.text = qualityBadge
                tvSubStatus.setTextColor(ContextCompat.getColor(itemView.context, R.color.text_secondary))
            }

            tvFavStar.text = if (isFav) "★" else "☆"
            tvFavStar.setTextColor(
                ContextCompat.getColor(
                    itemView.context,
                    if (isFav) R.color.accent_live else R.color.text_muted
                )
            )

            if (fullBind) {
                ivLogo.load(channel.logoUrl) {
                    crossfade(true)
                    placeholder(R.drawable.tv_banner)
                    error(R.drawable.tv_banner)
                    transformations(RoundedCornersTransformation(8f))
                }
            }

            itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) {
                    val pos = bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        onChannelFocused(pos)
                    }
                } else {
                    centerKeyDownOnItem = false
                    cancelPendingLongPress()
                }
            }

            // Touch / standard Android long-click support
            itemView.setOnLongClickListener {
                cancelPendingLongPress()
                longPressTriggered = true
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in channels.indices) {
                    onToggleFavorite(channels[pos], pos)
                }
                true
            }

            // Normal click (only if not consumed by a long-press)
            itemView.setOnClickListener {
                if (longPressTriggered) {
                    longPressTriggered = false
                    return@setOnClickListener
                }
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos in channels.indices) {
                    onChannelClicked(channels[pos])
                }
            }

            // D-Pad OK / Enter key short-press vs long-press handling
            itemView.setOnKeyListener { _, keyCode, event ->
                val isCenterKey = keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
                    keyCode == KeyEvent.KEYCODE_ENTER ||
                    keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER

                if (isCenterKey) {
                    when (event.action) {
                        KeyEvent.ACTION_DOWN -> {
                            centerKeyDownOnItem = true
                            if (event.repeatCount == 0) {
                                longPressTriggered = false
                                cancelPendingLongPress()
                                val runnable = Runnable {
                                    if (!longPressTriggered && itemView.isFocused) {
                                        longPressTriggered = true
                                        val pos = bindingAdapterPosition
                                        if (pos != RecyclerView.NO_POSITION && pos in channels.indices) {
                                            onToggleFavorite(channels[pos], pos)
                                        }
                                    }
                                }
                                pendingLongPressRunnable = runnable
                                longPressHandler.postDelayed(runnable, 450L)
                            } else if (event.repeatCount > 0 || event.isLongPress) {
                                cancelPendingLongPress()
                                if (!longPressTriggered) {
                                    longPressTriggered = true
                                    val pos = bindingAdapterPosition
                                    if (pos != RecyclerView.NO_POSITION && pos in channels.indices) {
                                        onToggleFavorite(channels[pos], pos)
                                    }
                                }
                            }
                            return@setOnKeyListener true
                        }
                        KeyEvent.ACTION_UP -> {
                            cancelPendingLongPress()
                            val wasDownOnItem = centerKeyDownOnItem
                            centerKeyDownOnItem = false
                            if (wasDownOnItem && !longPressTriggered) {
                                val pos = bindingAdapterPosition
                                if (pos != RecyclerView.NO_POSITION && pos in channels.indices) {
                                    onChannelClicked(channels[pos])
                                }
                            }
                            longPressTriggered = false
                            return@setOnKeyListener true
                        }
                    }
                }
                false
            }
        }

        private fun cancelPendingLongPress() {
            pendingLongPressRunnable?.let { longPressHandler.removeCallbacks(it) }
            pendingLongPressRunnable = null
        }
    }
}
