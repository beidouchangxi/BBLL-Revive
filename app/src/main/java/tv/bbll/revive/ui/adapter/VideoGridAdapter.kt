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
import tv.bbll.revive.util.PrefUtil
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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

        val normalizedUrl = when {
            item.coverUrl.startsWith("//") -> "https:${item.coverUrl}"
            item.coverUrl.startsWith("http://") -> item.coverUrl.replaceFirst("http://", "https://")
            else -> item.coverUrl
        }
        val qualityLevel = PrefUtil.getInt(holder.image.context, "imageQualityLevel", 1)
        val (targetW, targetH, finalUrl) = if (normalizedUrl.contains("hdslb.com") && !normalizedUrl.contains("@")) {
            when (qualityLevel) {
                0 -> Triple(384, 240, "${normalizedUrl}@384w_240h_1c.webp")
                1 -> Triple(672, 378, "${normalizedUrl}@672w_378h_1c.webp")
                else -> Triple(960, 540, normalizedUrl)
            }
        } else {
            Triple(672, 378, normalizedUrl)
        }
        Glide.with(holder.image.context)
            .load(finalUrl)
            .override(targetW, targetH)
            .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
            .placeholder(R.drawable.video_placeholder_bg)
            .error(R.drawable.video_placeholder_bg)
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
        fun formatCount(n: Long): String = when {
            n >= 100_000_000L -> String.format(Locale.US, "%.1f亿", n / 100_000_000.0)
            n >= 10_000L -> String.format(Locale.US, "%.1f万", n / 10_000.0)
            else -> n.toString()
        }

        fun formatDuration(sec: Long): String {
            if (sec <= 0L) return ""
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
            else String.format(Locale.US, "%02d:%02d", m, s)
        }

        fun formatRelativeTime(epochSec: Long): String {
            if (epochSec <= 0L) return ""
            val nowSec = System.currentTimeMillis() / 1000L
            val diff = nowSec - epochSec
            if (diff < 60L) return "刚刚"
            if (diff < 3600L) return "${diff / 60L}分钟前"
            if (diff < 86400L) return "${diff / 3600L}小时前"
            val nowCal = Calendar.getInstance()
            val itemCal = Calendar.getInstance().apply { timeInMillis = epochSec * 1000L }
            val pattern = if (nowCal.get(Calendar.YEAR) == itemCal.get(Calendar.YEAR)) "MM-dd" else "yyyy-MM-dd"
            return SimpleDateFormat(pattern, Locale.CHINA).format(Date(epochSec * 1000L))
        }
    }
}
