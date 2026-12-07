package com.ghostpanter.jsottplayer.ui

import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.ghostpanter.jsottplayer.R
import com.ghostpanter.jsottplayer.data.Channel
import com.ghostpanter.jsottplayer.data.NowNext
import java.io.File

class ChannelAdapter(
    private val logoLookup: (String) -> File?,
    private val isFavorite: (String) -> Boolean,
    private val onPlay: (Channel) -> Unit,
    private val onFavorite: (Channel) -> Unit,
    private val onFocused: (Channel) -> Unit,
    private val translucent: Boolean = false
) : RecyclerView.Adapter<ChannelAdapter.Holder>() {

    private val items = mutableListOf<Channel>()
    private val nowNext = HashMap<String, NowNext>()
    var playingKey: String = ""
        set(value) {
            if (field == value) return
            val oldKey = field
            field = value
            val a = items.indexOfFirst { it.key == oldKey }
            val b = items.indexOfFirst { it.key == value }
            if (a >= 0) notifyItemChanged(a)
            if (b >= 0) notifyItemChanged(b)
        }

    fun submit(list: List<Channel>, info: Map<String, NowNext>) {
        items.clear()
        items.addAll(list)
        nowNext.clear()
        nowNext.putAll(info)
        notifyDataSetChanged()
    }

    fun updateNowNext(info: Map<String, NowNext>) {
        nowNext.clear()
        nowNext.putAll(info)
        notifyDataSetChanged()
    }

    fun items(): List<Channel> = items

    fun indexOfKey(key: String): Int = items.indexOfFirst { it.key == key }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        val holder = Holder(view)
        if (translucent) {
            // Video-over-menu look: no solid fills, thin separators, shadowed text.
            view.setBackgroundResource(R.drawable.bg_channel_translucent)
            val shadow = androidx.core.content.ContextCompat.getColor(parent.context, R.color.text_shadow)
            for (tv in arrayOf(holder.name, holder.now, holder.next)) tv.setShadowLayer(4f, 0f, 1f, shadow)
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val ch = items[position]
        holder.name.text = ch.name
        holder.itemView.isSelected = ch.key == playingKey
        val nn = nowNext[ch.key]
        val nowTitle = nn?.now?.title
        val nextTitle = nn?.next?.title
        val ctx = holder.itemView.context
        holder.now.text = if (!nowTitle.isNullOrBlank()) {
            ctx.getString(R.string.now_prefix, nowTitle)
        } else {
            ctx.getString(R.string.no_programme)
        }
        holder.next.text = if (!nextTitle.isNullOrBlank()) {
            ctx.getString(R.string.next_prefix, nextTitle)
        } else {
            ctx.getString(R.string.next_none)
        }
        val nowProg = nn?.now
        if (nowProg != null && nowProg.stopMs > nowProg.startMs) {
            val span = nowProg.stopMs - nowProg.startMs
            val pos = (System.currentTimeMillis() - nowProg.startMs).coerceIn(0L, span)
            holder.progress.visibility = android.view.View.VISIBLE
            holder.progress.progress = ((pos * 1000L) / span).toInt()
        } else {
            holder.progress.visibility = android.view.View.GONE
        }
        holder.fav.setImageResource(if (isFavorite(ch.key)) R.drawable.ic_star else R.drawable.ic_star_outline)
        val cached = logoLookup(ch.logoUrl)
        val req = Glide.with(holder.logo.context).load(cached ?: ch.logoUrl.ifBlank { null })
        req.placeholder(R.drawable.ic_logo_placeholder)
            .error(R.drawable.ic_logo_placeholder)
            .into(holder.logo)

        holder.itemView.setOnClickListener { onPlay(ch) }
        holder.itemView.setOnLongClickListener {
            onFavorite(ch)
            true
        }
        holder.fav.setOnClickListener { onFavorite(ch) }
        holder.itemView.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) onFocused(ch)
        }
        holder.itemView.setOnKeyListener { _, keyCode, event ->
            if (event.action != KeyEvent.ACTION_UP) return@setOnKeyListener false
            when (keyCode) {
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_BOOKMARK,
                KeyEvent.KEYCODE_STAR, KeyEvent.KEYCODE_F -> {
                    onFavorite(ch)
                    true
                }
                else -> false
            }
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val logo: ImageView = view.findViewById(R.id.logoView)
        val name: TextView = view.findViewById(R.id.nameView)
        val now: TextView = view.findViewById(R.id.nowView)
        val next: TextView = view.findViewById(R.id.nextView)
        val progress: ProgressBar = view.findViewById(R.id.rowProgress)
        val fav: ImageView = view.findViewById(R.id.favView)
    }
}
