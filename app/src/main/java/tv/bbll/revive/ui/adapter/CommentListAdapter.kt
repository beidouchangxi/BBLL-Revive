package tv.bbll.revive.ui.adapter

import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

/**
 * Shared TV-friendly RecyclerView adapter for Bilibili comments, used by both
 * [tv.bbll.revive.ui.player.PlayerCommentsController] and
 * [tv.bbll.revive.ui.dialog.DynamicCommentsDialog].
 * Supports pinned/LV badges, focusable comment pictures with full-screen zoom viewer,
 * inline sub-reply preview boxes, thread drill-down, and long-press liking.
 */
class CommentListAdapter(
    private val dp: Float,
    private val focusColor: Int,
    private val accentColor: Int,
    private val userAgentProvider: () -> String,
    private val cardNormalFill: Int = ThemePalette.surfaceCardColor,
    private val cardFocusedFill: Int = ThemePalette.surfaceCardFocusedColor,
    private val onOpenThread: (CommentEntry) -> Unit,
    private val onViewImages: (List<String>, Int) -> Unit,
    private val onToggleLike: (CommentEntry, Int) -> Unit
) : RecyclerView.Adapter<CommentListAdapter.VH>() {

    private val items = mutableListOf<CommentEntry>()
    private var isThreadMode = false
    private var threadRootRpid = 0L
    private var threadRootMid = 0L

    fun submit(newItems: List<CommentEntry>, isThread: Boolean, threadRoot: CommentEntry? = null) {
        isThreadMode = isThread
        threadRootRpid = if (isThread) (threadRoot?.rpid ?: 0L) else 0L
        threadRootMid = if (isThread) (threadRoot?.mid ?: 0L) else 0L
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    class VH(
        val card: LinearLayout,
        val avatar: ImageView,
        val author: TextView,
        val topBadge: TextView,
        val upBadge: TextView,
        val opBadge: TextView,
        val rootBadge: TextView,
        val level: TextView,
        val time: TextView,
        val body: TextView,
        val imagesRow: LinearLayout,
        val subBox: LinearLayout,
        val footer: TextView,
        val normalBg: GradientDrawable,
        val focusedBg: GradientDrawable
    ) : RecyclerView.ViewHolder(card)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val normalBg = ThemePalette.roundedDrawable(
            fillColor = cardNormalFill,
            cornerRadiusPx = 12f * dp,
            strokeWidthPx = (1f * dp).toInt().coerceAtLeast(1),
            strokeColor = Color.parseColor("#22FFFFFF")
        )
        val focusedBg = ThemePalette.roundedDrawable(
            fillColor = cardFocusedFill,
            cornerRadiusPx = 12f * dp,
            strokeWidthPx = (2f * dp).toInt().coerceAtLeast(1),
            strokeColor = focusColor
        )
        val card = LinearLayout(ctx).apply {
            id = View.generateViewId()
            orientation = LinearLayout.VERTICAL
            clipChildren = false
            clipToPadding = false
            isFocusable = true
            isClickable = true
            isLongClickable = true
            background = normalBg
            setPadding((14f * dp).toInt(), (11f * dp).toInt(), (14f * dp).toInt(), (11f * dp).toInt())
            layoutParams = RecyclerView.LayoutParams(
                RecyclerView.LayoutParams.MATCH_PARENT,
                RecyclerView.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8f * dp).toInt() }
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatarSz = (30f * dp).toInt()
        val avatar = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSz, avatarSz).apply {
                marginEnd = (10f * dp).toInt()
            }
        }
        val author = TextView(ctx).apply {
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val topBadge = TextView(ctx).apply {
            text = "置顶"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ThemePalette.roundedDrawable(accentColor, 4f * dp)
            setPadding((5f * dp).toInt(), (1f * dp).toInt(), (5f * dp).toInt(), (1f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6f * dp).toInt() }
            visibility = View.GONE
        }
        val upBadge = TextView(ctx).apply {
            text = "UP"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ThemePalette.roundedDrawable(UP_BADGE_BG_COLOR, 4f * dp)
            setPadding((5f * dp).toInt(), (1f * dp).toInt(), (5f * dp).toInt(), (1f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6f * dp).toInt() }
            visibility = View.GONE
        }
        val opBadge = TextView(ctx).apply {
            text = "楼主"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(OP_BADGE_TEXT_COLOR)
            background = ThemePalette.roundedDrawable(OP_BADGE_BG_COLOR, 4f * dp)
            setPadding((5f * dp).toInt(), (1f * dp).toInt(), (5f * dp).toInt(), (1f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6f * dp).toInt() }
            visibility = View.GONE
        }
        val rootBadge = TextView(ctx).apply {
            text = "主评论"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ThemePalette.roundedDrawable(ROOT_BADGE_BG_COLOR, 4f * dp)
            setPadding((5f * dp).toInt(), (1f * dp).toInt(), (5f * dp).toInt(), (1f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (6f * dp).toInt() }
            visibility = View.GONE
        }
        val level = TextView(ctx).apply {
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = ThemePalette.roundedDrawable(Color.parseColor("#CCFB7299"), 4f * dp)
            setPadding((5f * dp).toInt(), (1f * dp).toInt(), (5f * dp).toInt(), (1f * dp).toInt())
        }
        val time = TextView(ctx).apply {
            textSize = 11f
            setTextColor(ThemePalette.textMutedColor)
            setPadding((8f * dp).toInt(), 0, 0, 0)
        }
        header.addView(avatar)
        header.addView(author)
        header.addView(topBadge)
        header.addView(upBadge)
        header.addView(opBadge)
        header.addView(rootBadge)
        header.addView(level)
        header.addView(time)

        val body = TextView(ctx).apply {
            textSize = 14.5f
            setTextColor(ThemePalette.textBodyColor)
            setLineSpacing(0f, 1.22f)
            setPadding(0, (7f * dp).toInt(), 0, (5f * dp).toInt())
        }

        val imagesRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            clipChildren = false
            clipToPadding = false
            val pad = (4f * dp).toInt()
            setPadding(pad, pad, pad, (6f * dp).toInt())
            visibility = View.GONE
        }

        val subBox = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = ThemePalette.roundedDrawable(ThemePalette.surfaceSubBoxColor, 7f * dp)
            val p = (9f * dp).toInt()
            setPadding(p, p, p, p)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (3f * dp).toInt(); bottomMargin = (5f * dp).toInt() }
            visibility = View.GONE
        }

        val footer = TextView(ctx).apply {
            textSize = 12f
            setPadding(0, (4f * dp).toInt(), 0, 0)
        }

        card.addView(header)
        card.addView(body)
        card.addView(imagesRow)
        card.addView(subBox)
        card.addView(footer)

        return VH(
            card, avatar, author, topBadge, upBadge, opBadge, rootBadge, level, time, body, imagesRow, subBox, footer,
            normalBg, focusedBg
        )
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val entry = items[position]
        val role = resolveThreadRole(isThreadMode, threadRootRpid, threadRootMid, entry)

        holder.author.text = entry.author
        holder.topBadge.visibility = if (entry.isTop) View.VISIBLE else View.GONE
        holder.upBadge.visibility = if (entry.isUpper) View.VISIBLE else View.GONE
        holder.opBadge.visibility = if (role != ThreadRole.NORMAL) View.VISIBLE else View.GONE
        holder.rootBadge.visibility = if (role == ThreadRole.OP_ROOT) View.VISIBLE else View.GONE
        if (entry.level > 0) {
            holder.level.text = "LV${entry.level}"
            holder.level.visibility = View.VISIBLE
        } else {
            holder.level.visibility = View.GONE
        }
        holder.time.text = FormatUtils.formatCommentTime(entry.ctime)
        holder.body.text = entry.message

        val ua = userAgentProvider()
        if (entry.avatar.isNotEmpty()) {
            Glide.with(holder.avatar.context)
                .load(ImageUrlUtils.biliGlideUrl(entry.avatar, ua))
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(holder.avatar)
        } else {
            holder.avatar.setImageResource(R.mipmap.default_avatar)
        }

        // Comment pictures with D-pad right focus navigation
        holder.imagesRow.removeAllViews()
        val thumbViews = mutableListOf<View>()
        if (entry.pictures.isNotEmpty()) {
            holder.imagesRow.visibility = View.VISIBLE
            val thumbW = (132f * dp).toInt()
            val thumbH = (82f * dp).toInt()
            val borderPad = (3f * dp).toInt()
            val innerCorner = 6f * dp
            entry.pictures.take(4).forEachIndexed { picIdx, picUrl ->
                val imgNormalBg = ThemePalette.roundedDrawable(
                    fillColor = Color.TRANSPARENT,
                    cornerRadiusPx = 9f * dp,
                    strokeWidthPx = (1f * dp).toInt().coerceAtLeast(1),
                    strokeColor = Color.parseColor("#33FFFFFF")
                )
                val imgFocusBg = ThemePalette.roundedDrawable(
                    fillColor = focusColor,
                    cornerRadiusPx = 9f * dp,
                    strokeWidthPx = (2f * dp).toInt().coerceAtLeast(1),
                    strokeColor = focusColor
                )
                val frame = FrameLayout(holder.imagesRow.context).apply {
                    id = View.generateViewId()
                    isFocusable = true
                    isClickable = true
                    setPadding(borderPad, borderPad, borderPad, borderPad)
                    layoutParams = LinearLayout.LayoutParams(thumbW + borderPad * 2, thumbH + borderPad * 2).apply {
                        marginEnd = (8f * dp).toInt()
                    }
                    ThemePalette.bindFocusBackground(this, imgNormalBg, imgFocusBg) { hasFocus ->
                        val s = if (hasFocus) 1.05f else 1.0f
                        animate().scaleX(s).scaleY(s).setDuration(100L).start()
                    }
                    setOnClickListener { onViewImages(entry.pictures, picIdx) }
                }
                val iv = ImageView(holder.imagesRow.context).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    outlineProvider = object : ViewOutlineProvider() {
                        override fun getOutline(v: View, o: Outline) {
                            o.setRoundRect(0, 0, v.width, v.height, innerCorner)
                        }
                    }
                    clipToOutline = true
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    )
                }
                Glide.with(iv.context)
                    .load(ImageUrlUtils.biliGlideUrl(picUrl, ua))
                    .placeholder(R.drawable.video_placeholder_bg)
                    .override(thumbW, thumbH)
                    .centerCrop()
                    .into(iv)
                frame.addView(iv)
                holder.imagesRow.addView(frame)
                thumbViews.add(frame)
            }
        } else {
            holder.imagesRow.visibility = View.GONE
        }

        if (thumbViews.isNotEmpty()) {
            holder.card.nextFocusRightId = thumbViews.first().id
            holder.card.nextFocusLeftId = holder.card.id
            thumbViews.forEachIndexed { idx, tv ->
                tv.nextFocusLeftId = if (idx == 0) holder.card.id else thumbViews[idx - 1].id
                tv.nextFocusRightId = if (idx < thumbViews.lastIndex) thumbViews[idx + 1].id else tv.id
            }
        } else {
            holder.card.nextFocusRightId = holder.card.id
            holder.card.nextFocusLeftId = holder.card.id
        }

        holder.subBox.removeAllViews()
        if (!isThreadMode && entry.subReplies.isNotEmpty()) {
            holder.subBox.visibility = View.VISIBLE
            entry.subReplies.forEach { (sAuthor, sMsg) ->
                holder.subBox.addView(TextView(holder.subBox.context).apply {
                    text = "$sAuthor: $sMsg"
                    textSize = 12.5f
                    setTextColor(Color.parseColor("#DDFFFFFF"))
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, 0, 0, (3f * dp).toInt())
                })
            }
            if (entry.subReplyCount > 0) {
                holder.subBox.addView(TextView(holder.subBox.context).apply {
                    text = "共${entry.subReplyCount}条回复 >"
                    textSize = 12f
                    setTextColor(accentColor)
                })
            }
        } else {
            holder.subBox.visibility = View.GONE
        }

        holder.footer.text = formatFooterText(entry, isThreadMode)
        holder.footer.setTextColor(if (entry.isLiked) accentColor else Color.parseColor("#AAFFFFFF"))

        ThemePalette.bindFocusBackground(holder.card, holder.normalBg, holder.focusedBg)
        holder.card.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                val cur = items[pos]
                when {
                    !isThreadMode && cur.subReplyCount > 0 && cur.rpid > 0L -> onOpenThread(cur)
                    cur.pictures.isNotEmpty() -> onViewImages(cur.pictures, 0)
                }
            }
        }
        holder.card.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) {
                onToggleLike(items[pos], pos)
            }
            true
        }
    }

    override fun getItemCount(): Int = items.size

    enum class ThreadRole {
        NORMAL,
        OP_ROOT,
        OP_REPLY
    }

    companion object {
        private const val UP_BADGE_BG_COLOR = 0xCC26A69A.toInt()
        private const val OP_BADGE_BG_COLOR = 0xFFE5A93C.toInt()
        private const val OP_BADGE_TEXT_COLOR = 0xFF1A1D24.toInt()
        private const val ROOT_BADGE_BG_COLOR = 0xCC2196F3.toInt()

        internal fun formatFooterText(entry: CommentEntry, isThreadMode: Boolean): String {
            val likePrefix = if (entry.isLiked) "👍 ${entry.likes} (已赞)" else "👍 ${entry.likes}"
            val locationPart = entry.location.trim().takeIf { it.isNotEmpty() }?.let { "   ·   $it" }.orEmpty()
            val metaPrefix = "$likePrefix$locationPart"
            val longHint = if (entry.isLiked) "长按取消赞" else "长按点赞"
            return when {
                !isThreadMode && entry.subReplyCount > 0 && entry.pictures.isNotEmpty() ->
                    "$metaPrefix   ·   确定: 楼中楼  ·  右键: 选图  ·  $longHint"
                !isThreadMode && entry.subReplyCount > 0 ->
                    "$metaPrefix   ·   确定: 楼中楼  ·  $longHint"
                entry.pictures.isNotEmpty() ->
                    "$metaPrefix   ·   右键选图 / 确定大图  ·  $longHint"
                else -> "$metaPrefix   ·   $longHint"
            }
        }

        internal fun resolveThreadRole(
            isThreadMode: Boolean,
            threadRootRpid: Long,
            threadRootMid: Long,
            entry: CommentEntry
        ): ThreadRole {
            if (!isThreadMode) return ThreadRole.NORMAL
            if (threadRootRpid > 0L && entry.rpid == threadRootRpid) return ThreadRole.OP_ROOT
            if (threadRootMid > 0L && entry.mid == threadRootMid) return ThreadRole.OP_REPLY
            return ThreadRole.NORMAL
        }
    }
}
