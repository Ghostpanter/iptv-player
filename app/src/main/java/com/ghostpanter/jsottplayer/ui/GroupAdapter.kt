package com.ghostpanter.jsottplayer.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.ghostpanter.jsottplayer.R

data class GroupItem(val id: String, val title: String, val count: Int)

class GroupAdapter(
    private val onClick: (GroupItem) -> Unit,
    private val onFocused: (GroupItem) -> Unit,
    private val translucent: Boolean = false
) : RecyclerView.Adapter<GroupAdapter.Holder>() {

    private val items = mutableListOf<GroupItem>()
    var selectedId: String = GROUP_ALL
        set(value) {
            val old = field
            field = value
            val a = items.indexOfFirst { it.id == old }
            val b = items.indexOfFirst { it.id == value }
            if (a >= 0) notifyItemChanged(a)
            if (b >= 0) notifyItemChanged(b)
        }

    fun submit(list: List<GroupItem>) {
        items.clear()
        items.addAll(list)
        notifyDataSetChanged()
    }

    fun items(): List<GroupItem> = items

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_group, parent, false)
        val holder = Holder(view)
        if (translucent) {
            view.setBackgroundResource(R.drawable.bg_group_translucent)
            val shadow = androidx.core.content.ContextCompat.getColor(parent.context, R.color.text_shadow)
            holder.name.setShadowLayer(4f, 0f, 1f, shadow)
            holder.count.setShadowLayer(4f, 0f, 1f, shadow)
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = items[position]
        holder.name.text = item.title
        holder.count.text = holder.itemView.context.getString(R.string.channels_count, item.count)
        holder.itemView.isSelected = item.id == selectedId
        holder.itemView.setOnClickListener { onClick(item) }
        holder.itemView.setOnFocusChangeListener { _, hasFocus ->
            if (hasFocus) onFocused(item)
        }
    }

    override fun getItemCount(): Int = items.size

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        val name: TextView = view.findViewById(R.id.groupName)
        val count: TextView = view.findViewById(R.id.groupCount)
    }

    companion object {
        const val GROUP_ALL = "__all__"
        const val GROUP_FAV = "__fav__"
        const val GROUP_RECENT = "__recent__"
    }
}
