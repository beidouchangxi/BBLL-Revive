package com.xx.blbl.ui.fragment

import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.xx.blbl.AppState
import com.xx.blbl.R
import com.xx.blbl.model.series.EpisodesDetailModel
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.Base2Response
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.network.response.GetLaneWrapper
import com.xx.blbl.network.response.MyFollowingResponseWrapper
import com.xx.blbl.ui.MainActivity
import org.koin.android.ext.android.inject

/**
 * Vertical 3:4 poster lane browser for 番剧 (seriesType=1) and 影视 (seriesType=2),
 * matching original BBLL category rows + 大会员/独家/出品 badges.
 */
class SeriesLaneFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    private lateinit var recyclerView: RecyclerView
    private lateinit var laneAdapter: LaneListAdapter

    private var seriesType: Int = 1 // 1=番剧, 2=影视
    private var nextCursor: Long = 0L
    private var hasNext: Boolean = true
    private var loading: Boolean = false

    data class PosterCard(
        val title: String,
        val subtitle: String,
        val coverUrl: String,
        val badgeText: String,
        val badgeColorHex: String,
        val seasonId: Long,
        val aid: Long
    )

    data class PosterLane(
        val title: String,
        val items: List<PosterCard>
    )

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val root = FrameLayout(requireContext()).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        inflater.inflate(R.layout.fragment_base_list, root, true)
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        seriesType = arguments?.getInt(ARG_SERIES_TYPE, 1) ?: 1

        recyclerView = view.findViewById(R.id.recyclerView)
        val lm = LinearLayoutManager(requireContext())
        recyclerView.layoutManager = lm
        recyclerView.setItemViewCacheSize(8)

        laneAdapter = LaneListAdapter { card -> openSeriesCard(card) }
        recyclerView.adapter = laneAdapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasNext && nextCursor > 0L) {
                    val last = lm.findLastVisibleItemPosition()
                    if (last >= laneAdapter.itemCount - 2) {
                        loadLanes(append = true)
                    }
                }
            }
        })

        loadInitial()
    }

    fun refresh() {
        if (!isAdded || !::recyclerView.isInitialized) return
        nextCursor = 0L
        hasNext = true
        recyclerView.animate().cancel()
        recyclerView.animate()
            .alpha(0.12f)
            .setDuration(120L)
            .withEndAction {
                if (!isAdded) return@withEndAction
                recyclerView.scrollToPosition(0)
                loadInitial()
            }
            .start()
    }

    private fun animateIn() {
        if (!isAdded) return
        recyclerView.animate().cancel()
        recyclerView.alpha = 0f
        recyclerView.translationY = 18f
        recyclerView.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(220L)
            .start()
    }

    private fun loadInitial() {
        nextCursor = 0L
        hasNext = true
        laneAdapter.clear()
        if (appState.isLogin && appState.userMid > 0L) {
            networkManager.getMyFollowingSeries(
                seriesType,
                1,
                15,
                appState.userMid,
                object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                    override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                        if (!isAdded) return
                        val cards = response?.data?.list.orEmpty()
                            .filter { !it.title.isNullOrBlank() && !it.cover.isNullOrBlank() }
                            .map { s ->
                                PosterCard(
                                    title = s.title.orEmpty(),
                                    subtitle = s.progress.orEmpty().ifEmpty { s.new_ep?.index_show.orEmpty() },
                                    coverUrl = s.cover.orEmpty(),
                                    badgeText = s.badge_info?.text.orEmpty().ifEmpty { s.badge.orEmpty() },
                                    badgeColorHex = s.badge_info?.bg_color.orEmpty(),
                                    seasonId = s.season_id,
                                    aid = s.first_ep
                                )
                            }
                        if (cards.isNotEmpty()) {
                            val title = if (seriesType == 1) "我的追番" else "我的追剧"
                            laneAdapter.prependLane(PosterLane(title, cards))
                        }
                    }

                    override fun onFailure(th: Throwable?) {}
                }
            )
        }
        loadLanes(append = false)
    }

    private fun loadLanes(append: Boolean) {
        loading = true
        networkManager.getLane(
            seriesType,
            0,
            nextCursor,
            object : NetResultCallback<BaseResponse<GetLaneWrapper>> {
                override fun onResponse(response: BaseResponse<GetLaneWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val data = response?.data
                    hasNext = (data?.has_next ?: 0) == 1
                    nextCursor = data?.next_cursor ?: 0L
                    val lanes = data?.modules.orEmpty().mapNotNull { mod ->
                        val items = mod.items.orEmpty()
                            .filter { !it.title.isNullOrBlank() && !it.cover.isNullOrBlank() }
                            .map { it ->
                                PosterCard(
                                    title = it.title.orEmpty(),
                                    subtitle = it.subTitle.orEmpty()
                                        .ifEmpty { it.desc.orEmpty() }
                                        .ifEmpty { it.new_ep?.index_show.orEmpty() },
                                    coverUrl = it.cover.orEmpty(),
                                    badgeText = it.badge_info?.text.orEmpty(),
                                    badgeColorHex = it.badge_info?.bg_color.orEmpty(),
                                    seasonId = it.season_id,
                                    aid = it.oid
                                )
                            }
                        if (items.isEmpty()) null
                        else PosterLane(
                            title = mod.title.orEmpty().ifEmpty { if (seriesType == 1) "番剧推荐" else "影视推荐" },
                            items = items
                        )
                    }
                    laneAdapter.appendLanes(lanes)
                    if (!append) animateIn()
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (!isAdded) return
                    recyclerView.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                    Toast.makeText(requireContext(), "加载失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun openSeriesCard(card: PosterCard) {
        val act = activity as? MainActivity ?: return
        if (card.seasonId > 0L) {
            networkManager.getVideoEpisodes(card.seasonId, null, object : NetResultCallback<Base2Response<EpisodesDetailModel>> {
                override fun onResponse(response: Base2Response<EpisodesDetailModel>?) {
                    if (!isAdded) return
                    val firstEp = response?.result?.episodes?.firstOrNull()
                    if (firstEp != null) {
                        act.openVideoPlayer(
                            firstEp.bvid.orEmpty(),
                            firstEp.aid,
                            firstEp.cid,
                            "${card.title} ${firstEp.long_title.orEmpty()}".trim(),
                            card.title
                        )
                    } else if (card.aid > 0L) {
                        act.openVideoPlayer("", card.aid, 0L, card.title, "")
                    } else {
                        Toast.makeText(requireContext(), "暂无可播放剧集", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (!isAdded) return
                    if (card.aid > 0L) {
                        act.openVideoPlayer("", card.aid, 0L, card.title, "")
                    } else {
                        Toast.makeText(requireContext(), "获取剧集详情失败", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        } else if (card.aid > 0L) {
            act.openVideoPlayer("", card.aid, 0L, card.title, "")
        }
    }

    private class LaneListAdapter(
        private val onCardClick: (PosterCard) -> Unit
    ) : RecyclerView.Adapter<LaneListAdapter.LaneVH>() {

        private val lanes = mutableListOf<PosterLane>()
        private val sharedPool = RecyclerView.RecycledViewPool()

        fun clear() {
            lanes.clear()
            notifyDataSetChanged()
        }

        fun prependLane(lane: PosterLane) {
            lanes.add(0, lane)
            notifyItemInserted(0)
        }

        fun appendLanes(newLanes: List<PosterLane>) {
            if (newLanes.isEmpty()) return
            val start = lanes.size
            lanes.addAll(newLanes)
            notifyItemRangeInserted(start, newLanes.size)
        }

        class LaneVH(val root: LinearLayout, val titleTv: TextView, val rowRv: RecyclerView) : RecyclerView.ViewHolder(root)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): LaneVH {
            val ctx = parent.context
            val dp = ctx.resources.displayMetrics.density
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (14f * dp).toInt() }
            }
            val titleTv = TextView(ctx).apply {
                textSize = 20f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding((16f * dp).toInt(), (8f * dp).toInt(), (16f * dp).toInt(), (6f * dp).toInt())
            }
            val rowRv = RecyclerView(ctx).apply {
                layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
                setRecycledViewPool(sharedPool)
                setHasFixedSize(true)
                clipChildren = false
                clipToPadding = false
                setPadding((8f * dp).toInt(), 0, (24f * dp).toInt(), 0)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            root.addView(titleTv)
            root.addView(rowRv)
            return LaneVH(root, titleTv, rowRv)
        }

        override fun onBindViewHolder(holder: LaneVH, position: Int) {
            val lane = lanes[position]
            holder.titleTv.text = lane.title
            holder.rowRv.adapter = PosterRowAdapter(lane.items, onCardClick)
        }

        override fun getItemCount(): Int = lanes.size
    }

    private class PosterRowAdapter(
        private val items: List<PosterCard>,
        private val onClick: (PosterCard) -> Unit
    ) : RecyclerView.Adapter<PosterRowAdapter.VH>() {

        class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
            val clickView: View = itemView.findViewById(R.id.click_view)
            val image: AppCompatImageView = itemView.findViewById(R.id.imageView)
            val badge: AppCompatTextView = itemView.findViewById(R.id.text_badge)
            val title: AppCompatTextView = itemView.findViewById(R.id.textView)
            val sub: AppCompatTextView = itemView.findViewById(R.id.text_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_series, parent, false)
            val vh = VH(v)
            val radiusPx = 8f * parent.resources.displayMetrics.density
            vh.image.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                }
            }
            vh.image.clipToOutline = true
            return vh
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val dp = holder.itemView.resources.displayMetrics.density
            holder.title.text = item.title
            holder.title.setTextColor(Color.WHITE)
            holder.sub.text = item.subtitle
            holder.sub.setTextColor(Color.parseColor("#B8FFFFFF"))

            if (item.badgeText.isNotEmpty()) {
                holder.badge.visibility = View.VISIBLE
                holder.badge.text = item.badgeText
                holder.badge.setTextColor(Color.WHITE)
                val bgColor = runCatching {
                    if (item.badgeColorHex.startsWith("#")) Color.parseColor(item.badgeColorHex)
                    else throw IllegalArgumentException()
                }.getOrElse {
                    when {
                        item.badgeText.contains("会员") -> Color.parseColor("#FFFB7299")
                        item.badgeText.contains("独家") || item.badgeText.contains("出品") -> Color.parseColor("#FF00A1D6")
                        else -> Color.parseColor("#FFFB7299")
                    }
                }
                holder.badge.background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadii = floatArrayOf(0f, 0f, 8f * dp, 8f * dp, 0f, 0f, 6f * dp, 6f * dp)
                }
            } else {
                holder.badge.visibility = View.GONE
            }

            val normUrl = when {
                item.coverUrl.startsWith("//") -> "https:${item.coverUrl}"
                item.coverUrl.startsWith("http://") -> item.coverUrl.replaceFirst("http://", "https://")
                else -> item.coverUrl
            }
            val finalUrl = if (normUrl.contains("hdslb.com") && !normUrl.contains("@")) {
                "${normUrl}@360w_480h_1c.webp"
            } else normUrl
            Glide.with(holder.image.context)
                .load(finalUrl)
                .override(360, 480)
                .diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .placeholder(R.drawable.video_placeholder_bg)
                .error(R.drawable.video_placeholder_bg)
                .centerCrop()
                .dontAnimate()
                .into(holder.image)

            holder.clickView.setOnClickListener { onClick(item) }
            holder.clickView.setOnFocusChangeListener { v, hasFocus ->
                val scale = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(90L).withLayer().start()
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val ARG_SERIES_TYPE = "series_type"
        fun newInstance(seriesType: Int): SeriesLaneFragment = SeriesLaneFragment().apply {
            arguments = Bundle().apply { putInt(ARG_SERIES_TYPE, seriesType) }
        }
    }
}
