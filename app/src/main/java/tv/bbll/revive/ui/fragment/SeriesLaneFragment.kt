package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import tv.bbll.revive.R
import tv.bbll.revive.model.lane.LaneInfoModel
import tv.bbll.revive.model.series.EpisodesDetailModel
import tv.bbll.revive.model.series.SeriesTypeEnum
import tv.bbll.revive.model.series.timeline.SeriesTimeLineModel
import tv.bbll.revive.model.series.timeline.TimeLineADayModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.Base2Response
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.GetLaneWrapper
import tv.bbll.revive.network.response.GetTimeLineWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.view.RefreshSpinnerOverlay
import org.koin.android.ext.android.inject
import java.util.regex.Pattern

/**
 * Vertical 3:4 poster lane browser for 番剧 (seriesType=1) and 影视 (seriesType=2),
 * faithful to original BBLL:
 *  - Uses only `getLane` (avoiding duplicate "我的追剧"/"番剧推荐" rows)
 *  - Focusable/clickable category headers (`番剧推荐 >`, `国创推荐 >`, `电影 >`, etc.) opening AllSeriesFragment
 *  - Ensures scrolling back up to row 0 always reveals the top category header
 *  - Inserts interactive 「新番更新表」 day-selector timeline row in 番剧 tab
 */
class SeriesLaneFragment : Fragment() {

    private val networkManager: NetworkManager by inject()

    private lateinit var recyclerView: RecyclerView
    private lateinit var laneAdapter: LaneListAdapter

    private var seriesType: Int = 1 // 1=番剧, 2=影视
    private var nextCursor: Long = 0L
    private var hasNext: Boolean = true
    private var loading: Boolean = false
    private var timelineInserted: Boolean = false
    private var pendingTimelineDays: List<TimeLineADayModel>? = null

    data class PosterCard(
        val title: String,
        val subtitle: String,
        val coverUrl: String,
        val badgeText: String,
        val badgeColorHex: String,
        val seasonId: Long,
        val aid: Long
    )

    sealed class LaneEntry {
        data class NormalLane(
            val moduleId: Long,
            val title: String,
            val moreSeriesType: Int, // > 0 means clickable to open AllSeriesFragment
            val items: List<PosterCard>
        ) : LaneEntry()

        data class TimelineLane(
            val days: List<TimeLineADayModel> // index 0 = 最近更新, 1..7 = 周一..周日
        ) : LaneEntry()
    }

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

        laneAdapter = LaneListAdapter(
            onCardClick = { card -> openSeriesCard(card) },
            onMoreClick = { type -> (activity as? MainActivity)?.openAllSeries(type) },
            onFirstLaneFocused = {
                // Guarantee row 0's category header is never clipped off-screen when navigating back up
                recyclerView.smoothScrollToPosition(0)
            }
        )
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

        RefreshSpinnerOverlay.show(view)
        loadInitial()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        RefreshSpinnerOverlay.hide(view)
    }

    fun refresh() {
        if (!isAdded || !::recyclerView.isInitialized) return
        nextCursor = 0L
        hasNext = true
        timelineInserted = false
        pendingTimelineDays = null
        RefreshSpinnerOverlay.show(view)
        recyclerView.scrollToPosition(0)
        loadInitial()
    }

    private fun loadInitial() {
        nextCursor = 0L
        hasNext = true
        timelineInserted = false
        pendingTimelineDays = null
        laneAdapter.clear()
        loadLanes(append = false)
        if (seriesType == 1) {
            loadBangumiTimeline()
        }
    }

    private fun loadBangumiTimeline() {
        networkManager.getSeriesTimeLine(object : NetResultCallback<GetTimeLineWrapper> {
            override fun onResponse(response: GetTimeLineWrapper?) {
                if (!isAdded) return
                val rawDays = response?.result.orEmpty()
                if (rawDays.isEmpty()) return

                // Build 8-slot list: [最近更新, 周一, 周二, 周三, 周四, 周五, 周六, 周日]
                val recentEpisodes = mutableListOf<SeriesTimeLineModel>()
                val byWeekday = arrayOfNulls<TimeLineADayModel>(8)
                for (day in rawDays) {
                    val dow = day.day_of_week
                    val eps = day.episodes.orEmpty()
                    for (ep in eps) {
                        ep.dayOfWeek = dow
                        if (ep.published == 1) {
                            recentEpisodes.add(ep)
                        }
                    }
                    if (dow in 1..7) {
                        // Prefer today / latest week entry if multiple weeks exist
                        if (byWeekday[dow] == null || day.is_today() == 1 || day.date_ts > (byWeekday[dow]?.date_ts ?: 0L)) {
                            byWeekday[dow] = day
                        }
                    }
                }
                recentEpisodes.sortByDescending { it.pub_ts }
                val recentDay = TimeLineADayModel().apply {
                    day_of_week = 0
                    episodes = recentEpisodes.take(20)
                }
                val ordered = mutableListOf(recentDay)
                for (d in 1..7) {
                    ordered.add(byWeekday[d] ?: TimeLineADayModel().apply {
                        day_of_week = d
                        episodes = emptyList()
                    })
                }
                pendingTimelineDays = ordered
                maybeInsertTimeline()
            }

            override fun onFailure(th: Throwable?) {}
        })
    }

    private fun maybeInsertTimeline() {
        if (timelineInserted) return
        val days = pendingTimelineDays ?: return
        if (laneAdapter.itemCount >= 1) {
            timelineInserted = true
            laneAdapter.insertAt(1, LaneEntry.TimelineLane(days))
        }
    }

    private fun parseMoreSeriesType(mod: LaneInfoModel): Int {
        val header = mod.headers?.firstOrNull() ?: return 0
        val url = header.url.orEmpty()
        if (!url.contains("index_type")) return 0
        var type = 0
        val m = INDEX_TYPE_PATTERN.matcher(url)
        while (m.find()) {
            type = m.group().toIntOrNull() ?: type
        }
        if (type == SeriesTypeEnum.Anime.type) {
            val am = AREA_PATTERN.matcher(url)
            while (am.find()) {
                if (am.group() == "1,6,7") {
                    type = SeriesTypeEnum.ChinaAnime.type
                }
            }
        }
        return type
    }

    private fun loadLanes(append: Boolean) {
        loading = true
        networkManager.getLane(
            seriesType,
            if (append) 1 else 0,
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
                        val title = mod.title.orEmpty().trim()
                        if (items.isEmpty() || title.isEmpty()) null
                        else LaneEntry.NormalLane(
                            moduleId = mod.module_id,
                            title = title,
                            moreSeriesType = parseMoreSeriesType(mod),
                            items = items
                        )
                    }
                    laneAdapter.appendLanes(lanes)
                    if (!append) {
                        RefreshSpinnerOverlay.hide(view)
                        maybeInsertTimeline()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (!isAdded) return
                    RefreshSpinnerOverlay.hide(view)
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
        private val onCardClick: (PosterCard) -> Unit,
        private val onMoreClick: (Int) -> Unit,
        private val onFirstLaneFocused: () -> Unit
    ) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

        private val entries = mutableListOf<LaneEntry>()
        private val seenTitles = HashSet<String>()
        private val sharedPool = RecyclerView.RecycledViewPool()

        fun clear() {
            entries.clear()
            seenTitles.clear()
            notifyDataSetChanged()
        }

        fun insertAt(index: Int, entry: LaneEntry) {
            val safeIdx = index.coerceIn(0, entries.size)
            entries.add(safeIdx, entry)
            notifyItemInserted(safeIdx)
        }

        fun appendLanes(newLanes: List<LaneEntry.NormalLane>) {
            val filtered = newLanes.filter { lane ->
                seenTitles.add(lane.title)
            }
            if (filtered.isEmpty()) return
            val start = entries.size
            entries.addAll(filtered)
            notifyItemRangeInserted(start, filtered.size)
        }

        override fun getItemViewType(position: Int): Int = when (entries[position]) {
            is LaneEntry.NormalLane -> VIEW_TYPE_NORMAL
            is LaneEntry.TimelineLane -> VIEW_TYPE_TIMELINE
        }

        class NormalLaneVH(itemView: View, pool: RecyclerView.RecycledViewPool) : RecyclerView.ViewHolder(itemView) {
            val titleTv: AppCompatTextView = itemView.findViewById(R.id.top_title)
            val moreTv: AppCompatTextView = itemView.findViewById(R.id.button_more)
            val rowRv: RecyclerView = itemView.findViewById(R.id.recyclerView)

            init {
                val dp = itemView.resources.displayMetrics.density
                rowRv.layoutManager = LinearLayoutManager(itemView.context, LinearLayoutManager.HORIZONTAL, false)
                rowRv.setRecycledViewPool(pool)
                rowRv.setHasFixedSize(true)
                rowRv.clipChildren = false
                rowRv.clipToPadding = false
                rowRv.setPadding((8f * dp).toInt(), 0, (24f * dp).toInt(), (10f * dp).toInt())
            }
        }

        class TimelineLaneVH(itemView: View, pool: RecyclerView.RecycledViewPool) : RecyclerView.ViewHolder(itemView) {
            val titleTv: AppCompatTextView = itemView.findViewById(R.id.top_title)
            val radioGroup: RadioGroup = itemView.findViewById(R.id.radio_group)
            val rowRv: RecyclerView = itemView.findViewById(R.id.recyclerView)
            val emptyImg: View = itemView.findViewById(R.id.image_empty)
            val radioButtons: List<RadioButton> = listOf(
                itemView.findViewById(R.id.button_radio_0),
                itemView.findViewById(R.id.button_radio_1),
                itemView.findViewById(R.id.button_radio_2),
                itemView.findViewById(R.id.button_radio_3),
                itemView.findViewById(R.id.button_radio_4),
                itemView.findViewById(R.id.button_radio_5),
                itemView.findViewById(R.id.button_radio_6),
                itemView.findViewById(R.id.button_radio_7)
            )
            var selectedDayIndex: Int = 0

            init {
                val dp = itemView.resources.displayMetrics.density
                titleTv.isFocusable = false
                titleTv.isClickable = false
                rowRv.layoutManager = LinearLayoutManager(itemView.context, LinearLayoutManager.HORIZONTAL, false)
                rowRv.setRecycledViewPool(pool)
                rowRv.setHasFixedSize(true)
                rowRv.clipChildren = false
                rowRv.clipToPadding = false
                rowRv.setPadding((8f * dp).toInt(), 0, (24f * dp).toInt(), (10f * dp).toInt())
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val inflater = LayoutInflater.from(parent.context)
            return if (viewType == VIEW_TYPE_TIMELINE) {
                val v = inflater.inflate(R.layout.cell_lane_series_time_line, parent, false)
                TimelineLaneVH(v, sharedPool)
            } else {
                val v = inflater.inflate(R.layout.cell_lane_scrollable, parent, false)
                NormalLaneVH(v, sharedPool)
            }
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            when (val entry = entries[position]) {
                is LaneEntry.NormalLane -> bindNormalLane(holder as NormalLaneVH, entry, position)
                is LaneEntry.TimelineLane -> bindTimelineLane(holder as TimelineLaneVH, entry)
            }
        }

        private fun bindNormalLane(holder: NormalLaneVH, lane: LaneEntry.NormalLane, position: Int) {
            holder.titleTv.text = lane.title
            holder.titleTv.setTextColor(Color.WHITE)

            if (lane.moreSeriesType > 0) {
                holder.moreTv.visibility = View.VISIBLE
                holder.moreTv.isFocusable = false
                holder.titleTv.isFocusable = true
                holder.titleTv.isClickable = true
                holder.titleTv.setOnClickListener { onMoreClick(lane.moreSeriesType) }
                holder.moreTv.setOnClickListener { onMoreClick(lane.moreSeriesType) }
                holder.titleTv.setOnFocusChangeListener { _, hasFocus ->
                    if (hasFocus && position == 0) onFirstLaneFocused()
                }
            } else {
                holder.moreTv.visibility = View.GONE
                holder.titleTv.isFocusable = false
                holder.titleTv.isClickable = false
                holder.titleTv.setOnClickListener(null)
            }

            holder.rowRv.adapter = PosterRowAdapter(
                items = lane.items,
                onClick = onCardClick,
                onAnyCardFocused = if (position == 0) onFirstLaneFocused else null
            )
        }

        private fun bindTimelineLane(holder: TimelineLaneVH, lane: LaneEntry.TimelineLane) {
            fun showDay(dayIdx: Int) {
                holder.selectedDayIndex = dayIdx
                val day = lane.days.getOrNull(dayIdx)
                val eps = day?.episodes.orEmpty()
                if (eps.isEmpty()) {
                    holder.emptyImg.visibility = View.VISIBLE
                    holder.rowRv.visibility = View.GONE
                } else {
                    holder.emptyImg.visibility = View.GONE
                    holder.rowRv.visibility = View.VISIBLE
                    val cards = eps.map { ep ->
                        val dayLabel = WEEKDAY_LABELS.getOrNull(ep.dayOfWeek).orEmpty()
                        val badge = if (dayLabel.isNotEmpty() && !ep.pub_time.isNullOrBlank()) {
                            "$dayLabel ${ep.pub_time}"
                        } else {
                            ep.pub_time.orEmpty()
                        }
                        val sub = if (ep.delay == 1 && !ep.delay_reason.isNullOrBlank()) {
                            ep.delay_reason.orEmpty()
                        } else if (!ep.pub_index.isNullOrBlank()) {
                            "更新到${ep.pub_index}"
                        } else {
                            ""
                        }
                        PosterCard(
                            title = ep.title.orEmpty(),
                            subtitle = sub,
                            coverUrl = ep.cover.orEmpty().ifEmpty { ep.square_cover.orEmpty() },
                            badgeText = badge,
                            badgeColorHex = "#CCFB7299",
                            seasonId = ep.season_id,
                            aid = 0L
                        )
                    }
                    holder.rowRv.adapter = PosterRowAdapter(cards, onCardClick, null)
                }
            }

            holder.radioButtons.forEachIndexed { idx, rb ->
                rb.setOnCheckedChangeListener(null)
                rb.isChecked = (idx == holder.selectedDayIndex)
                rb.setOnFocusChangeListener { v, hasFocus ->
                    if (hasFocus) {
                        rb.isChecked = true
                        showDay(idx)
                    }
                    v.animate().scaleX(if (hasFocus) 1.06f else 1f).scaleY(if (hasFocus) 1.06f else 1f).setDuration(80L).start()
                }
                rb.setOnClickListener {
                    rb.isChecked = true
                    showDay(idx)
                }
            }
            showDay(holder.selectedDayIndex)
        }

        override fun getItemCount(): Int = entries.size

        companion object {
            private const val VIEW_TYPE_NORMAL = 0
            private const val VIEW_TYPE_TIMELINE = 1
            private val WEEKDAY_LABELS = listOf("", "周一", "周二", "周三", "周四", "周五", "周六", "周日")
        }
    }

    private class PosterRowAdapter(
        private val items: List<PosterCard>,
        private val onClick: (PosterCard) -> Unit,
        private val onAnyCardFocused: (() -> Unit)?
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
                if (hasFocus) onAnyCardFocused?.invoke()
                val scale = if (hasFocus) 1.05f else 1.0f
                v.animate().scaleX(scale).scaleY(scale).setDuration(90L).withLayer().start()
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val ARG_SERIES_TYPE = "series_type"
        private val INDEX_TYPE_PATTERN = Pattern.compile("(?<=index_type=).*?(?=&|$)")
        private val AREA_PATTERN = Pattern.compile("(?<=area=).*?(?=&|$)")

        fun newInstance(seriesType: Int): SeriesLaneFragment = SeriesLaneFragment().apply {
            arguments = Bundle().apply { putInt(ARG_SERIES_TYPE, seriesType) }
        }
    }
}
