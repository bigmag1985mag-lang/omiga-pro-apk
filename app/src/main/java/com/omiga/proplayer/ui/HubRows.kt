package com.omiga.proplayer.ui

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.omiga.proplayer.R

class HubRowsAdapter(private val ctx: Context, private val onPick: (StreamChannel) -> Unit) : RecyclerView.Adapter<HubRowsAdapter.RV>() {
    private var rows: List<Pair<String, List<StreamChannel>>> = emptyList()

    fun submit(all: List<StreamChannel>) {
        val m = LinkedHashMap<String, MutableList<StreamChannel>>()
        for (c in all) m.getOrPut(if (c.groupName.isBlank()) "أخرى" else c.groupName) { ArrayList() }.add(c)
        rows = m.entries.map { Pair(it.key, it.value) }
        notifyDataSetChanged()
    }

    inner class RV(v: View) : RecyclerView.ViewHolder(v) {
        val icon: ImageView = v.findViewById(R.id.ivRowIcon)
        val title: TextView = v.findViewById(R.id.tvRowTitle)
        val count: TextView = v.findViewById(R.id.tvRowCount)
        val list: RecyclerView = v.findViewById(R.id.rvRowItems)
        val ad = HubPosterAdapter(emptyList(), onPick)
        init {
            list.layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
            list.adapter = ad
            list.clipChildren = false
            list.clipToPadding = false
        }
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): RV =
        RV(LayoutInflater.from(p.context).inflate(R.layout.item_hub_row, p, false))

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(h: RV, pos: Int) {
        val r = rows[pos]
        h.icon.setImageResource(R.drawable.custom_logo)
        h.title.text = r.first
        h.count.text = r.second.size.toString()
        h.ad.submit(r.second)
    }
}

class HubPosterAdapter(private var items: List<StreamChannel>, private val onPick: (StreamChannel) -> Unit) : RecyclerView.Adapter<HubPosterAdapter.PV>() {
    fun submit(n: List<StreamChannel>) { items = n; notifyDataSetChanged() }

    inner class PV(v: View) : RecyclerView.ViewHolder(v) {
        val img: ImageView = v.findViewById(R.id.ivRowPoster)
        val name: TextView = v.findViewById(R.id.tvRowPosterName)
    }

    override fun onCreateViewHolder(p: ViewGroup, t: Int): PV =
        PV(LayoutInflater.from(p.context).inflate(R.layout.item_hub_poster, p, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(h: PV, pos: Int) {
        val c = items[pos]
        h.name.text = c.name
        if (c.logo.isNotEmpty()) Glide.with(h.img.context).load(c.logo).placeholder(R.drawable.custom_logo).into(h.img)
        else h.img.setImageResource(R.drawable.custom_logo)
        h.itemView.setOnFocusChangeListener { v, f ->
            if (f) {
                
                v.elevation = 40f
                v.animate().scaleX(1.12f).scaleY(1.12f).setDuration(130).start()
                h.name.setTextColor(android.graphics.Color.parseColor("#FFFFD700"))
            } else {
                v.elevation = 2f
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(130).start()
                h.name.setTextColor(android.graphics.Color.WHITE)
            }
        }
        h.itemView.setOnClickListener { onPick(c) }
    }
}
