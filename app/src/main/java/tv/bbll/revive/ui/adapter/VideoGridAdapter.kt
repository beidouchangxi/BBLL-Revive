package tv.bbll.revive.ui.adapter

import android.graphics.Outline
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import tv.bbll.revive.R
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

data class MediaCardItem(
    val title: String,
    val coverUrl: String,
    val upName: String,
    val pubTimeText: String = "",
    val playCountText: String = "",
    val danmakuText: String = "",
    val durationText: String = "",
    val bvid: String = "",
    val aid: Long = 0L,
    val cid: Long = 0L,
    val resumeSec: Long = 0L,
    val seasonId: Long = 0L,
    val extraId: String = "",
    val isLive: Boolean = false,
    val roomId: Long = 0L
)

class VideoGridAdapter(
    private val itemWidthPx: Int = 0,
    private val onLongClick: ((MediaCardItem, Int) -> Boolean)? = null,
    private val onClick: (MediaCardItem) -> Unit
) : RecyclerView.Adapter<VideoGridAdapter.VH>() {

    private val items = mutableListOf<MediaCardItem>()

    fun removeItemAt(position: Int) {
        if (position in items.indices) {
            items.removeAt(position)
            notifyItemRemoved(position)
        }
    }

    fun submitList(newItems: List<MediaCardItem>, append: Boolean = false) {
        if (!append) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        } else {
            val start = items.size
            items.addAll(newItems)
            notifyItemRangeInserted(start, newItems.size)
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.cell_video, parent, false)
        if (itemWidthPx > 0) {
            view.layoutParams = RecyclerView.LayoutParams(itemWidthPx, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val vh = VH(view)
        val radiusPx = 8f * parent.resources.displayMetrics.density
        vh.image.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
            }
        }
        vh.image.clipToOutline = true
        return vh
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.title.text = item.title
        holder.owner.text = if (item.pubTimeText.isNotEmpty() && item.upName.isNotEmpty()) {
            "${item.upName} · ${item.pubTimeText}"
        } else {
            item.upName.ifEmpty { item.pubTimeText }
        }
        holder.playCount.text = item.playCountText
        holder.danmakuCount.text = item.danmakuText
        holder.duration.text = item.durationText

        val placeholderRes = ThemePalette.videoPlaceholderRes(holder.image.context)
        holder.image.setBackgroundResource(placeholderRes)
        val thumb = ImageUrlUtils.videoThumb(holder.image.context, item.coverUrl)
        Glide.with(holder.image.context)
            .load(thumb.url)
            .override(thumb.width, thumb.height)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .placeholder(placeholderRes)
            .error(placeholderRes)
            .centerCrop()
            .dontAnimate()
            .into(holder.image)

        holder.clickView.setOnClickListener { onClick(item) }
        holder.clickView.isLongClickable = (onLongClick != null)
        if (onLongClick != null) {
            holder.clickView.setOnLongClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onLongClick.invoke(items[pos], pos) else false
            }
        } else {
            holder.clickView.setOnLongClickListener(null)
        }
        holder.clickView.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.05f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(90).withLayer().start()
        }
    }

    override fun getItemCount(): Int = items.size

    class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val clickView: View = itemView.findViewById(R.id.click_view)
        val image: AppCompatImageView = itemView.findViewById(R.id.imageView)
        val title: AppCompatTextView = itemView.findViewById(R.id.textView)
        val owner: AppCompatTextView = itemView.findViewById(R.id.textView_owner)
        val playCount: AppCompatTextView = itemView.findViewById(R.id.text_play_count)
        val danmakuCount: AppCompatTextView = itemView.findViewById(R.id.text_danmaku_count)
        val duration: AppCompatTextView = itemView.findViewById(R.id.text_duration)
    }

    companion object {
        fun formatCount(n: Long): String = FormatUtils.formatCount(n)

        fun formatDuration(sec: Long): String = FormatUtils.formatDuration(sec)

        fun formatRelativeTime(epochSec: Long): String = FormatUtils.formatRelativeTime(epochSec)
    }
}
