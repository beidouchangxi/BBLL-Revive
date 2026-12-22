package com.xx.blbl.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xx.blbl.R

class EpisodePickerDialog(
    context: Context,
    private val title: String,
    private val episodes: List<EpisodeItem>,
    private val currentCid: Long,
    private val onSelect: (EpisodeItem) -> Unit
) : Dialog(context) {

    data class EpisodeItem(
        val label: String,
        val aid: Long,
        val bvid: String,
        val cid: Long
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.dialog_choose_episode)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        findViewById<TextView>(R.id.top_title).text = title
        val rv = findViewById<RecyclerView>(R.id.recyclerView)
        rv.layoutManager = LinearLayoutManager(context)
        rv.adapter = object : RecyclerView.Adapter<VH>() {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
                val tv = TextView(parent.context).apply {
                    textSize = 18f
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER_VERTICAL
                    isFocusable = true
                    isClickable = true
                    setBackgroundResource(R.drawable.cell_background)
                    setPadding(28, 22, 28, 22)
                    layoutParams = RecyclerView.LayoutParams(
                        RecyclerView.LayoutParams.MATCH_PARENT,
                        RecyclerView.LayoutParams.WRAP_CONTENT
                    ).apply { setMargins(0, 6, 0, 6) }
                }
                return VH(tv)
            }

            override fun onBindViewHolder(holder: VH, position: Int) {
                val ep = episodes[position]
                val isCur = ep.cid == currentCid && currentCid > 0L
                holder.tv.text = if (isCur) "▶ ${ep.label}" else ep.label
                holder.tv.setTextColor(if (isCur) Color.parseColor("#FFFB7299") else Color.WHITE)
                holder.tv.setOnClickListener {
                    dismiss()
                    onSelect(ep)
                }
            }

            override fun getItemCount(): Int = episodes.size
        }

        val activeIdx = episodes.indexOfFirst { it.cid == currentCid }.coerceAtLeast(0)
        rv.scrollToPosition(activeIdx)
        rv.post {
            rv.findViewHolderForAdapterPosition(activeIdx)?.itemView?.requestFocus()
        }
    }

    private class VH(val tv: TextView) : RecyclerView.ViewHolder(tv)
}
