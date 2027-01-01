package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.SparseArray
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.live.LiveRoomItem
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.LiveListWrapper
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

class LiveFragment : Fragment(), tv.bbll.revive.ui.view.Refreshable {

    private val biliExtApi: BiliExtApi by inject()
    private lateinit var viewPager: ViewPager
    private lateinit var pagerAdapter: FragmentStatePagerAdapter

    enum class FeedKind { FOLLOWING, RECOMMEND, AREA }

    private data class LiveTabSpec(
        val title: String,
        val kind: FeedKind,
        val parentAreaId: Long = 0L
    )

    private val tabs = mutableListOf(
        LiveTabSpec("关注", FeedKind.FOLLOWING),
        LiveTabSpec("推荐", FeedKind.RECOMMEND)
    )

    private val registeredFragments = SparseArray<LiveCategoryFeedFragment>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_category, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val tabLayout = view.findViewById<TabLayout>(R.id.tabLayout)
        viewPager = view.findViewById(R.id.viewPager)

        if (cachedAreas.isNotEmpty()) {
            cachedAreas.forEach { area ->
                tabs.add(LiveTabSpec(area.name, FeedKind.AREA, parentAreaId = area.id))
            }
        }

        pagerAdapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = tabs.size
            override fun getItem(position: Int): Fragment {
                val spec = tabs[position]
                return LiveCategoryFeedFragment.newInstance(spec.kind, spec.parentAreaId)
            }

            override fun getPageTitle(position: Int): CharSequence = tabs[position].title

            override fun instantiateItem(container: ViewGroup, position: Int): Any {
                val f = super.instantiateItem(container, position) as LiveCategoryFeedFragment
                registeredFragments.put(position, f)
                return f
            }

            override fun destroyItem(container: ViewGroup, position: Int, `object`: Any) {
                registeredFragments.remove(position)
                super.destroyItem(container, position, `object`)
            }
        }
        viewPager.adapter = pagerAdapter
        viewPager.offscreenPageLimit = 1
        tabLayout.setupWithViewPager(viewPager)
        // Default to "推荐" (index 1) so "关注" sits at the very front while opening straight into recommendations
        viewPager.setCurrentItem(1, false)
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {}
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {
                refreshCurrentPage()
            }
        })

        if (cachedAreas.isEmpty()) {
            loadDynamicAreas()
        }
    }

    private fun loadDynamicAreas() {
        viewLifecycleOwner.lifecycleScope.launch {
            val remote = biliExtApi.fetchLiveWebAreaList()
            if (!isAdded || remote.isEmpty()) return@launch
            cachedAreas = remote
            val currentIdx = viewPager.currentItem
            val existingIds = tabs.mapNotNullTo(HashSet()) {
                if (it.kind == FeedKind.AREA) it.parentAreaId else null
            }
            var added = false
            for (area in remote) {
                if (existingIds.add(area.id)) {
                    tabs.add(LiveTabSpec(area.name, FeedKind.AREA, parentAreaId = area.id))
                    added = true
                }
            }
            if (added) {
                pagerAdapter.notifyDataSetChanged()
                viewPager.setCurrentItem(currentIdx.coerceIn(0, tabs.lastIndex), false)
            }
        }
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::viewPager.isInitialized) return
        registeredFragments.get(viewPager.currentItem)?.refresh()
    }

    companion object {
        @Volatile
        private var cachedAreas: List<BiliExtApi.LiveParentArea> = emptyList()

        internal fun subAreasFor(parentAreaId: Long): List<BiliExtApi.LiveSubArea> =
            cachedAreas.firstOrNull { it.id == parentAreaId }?.subAreas.orEmpty()
    }

    class LiveCategoryFeedFragment : Fragment() {

        private val networkManager: NetworkManager by inject()
        private val biliExtApi: BiliExtApi by inject()
        private val appState: AppState by inject()
        private lateinit var contentFrame: FrameLayout
        private lateinit var subAreaRecycler: RecyclerView
        private lateinit var recyclerView: RecyclerView
        private lateinit var emptyView: TextView
        private lateinit var adapter: VideoGridAdapter
        private var subAreaAdapter: SubAreaChipAdapter? = null

        private var feedKind: FeedKind = FeedKind.AREA
        private var parentAreaId: Long = 0L
        private var selectedAreaId: Long = 0L
        private var allSubAreas: List<BiliExtApi.LiveSubArea> = emptyList()
        private var page = 1
        private var hasMore = true
        private var loading = false
        private val seenRoomIds = HashSet<Long>()

        override fun onCreateView(
            inflater: LayoutInflater,
            container: ViewGroup?,
            savedInstanceState: Bundle?
        ): View {
            val ctx = requireContext()
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            subAreaRecycler = RecyclerView(ctx).apply {
                layoutManager = LinearLayoutManager(ctx, LinearLayoutManager.HORIZONTAL, false)
                clipToPadding = false
                setPadding(ctx.dp(16f), ctx.dp(6f), ctx.dp(16f), ctx.dp(6f))
                visibility = View.GONE
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            root.addView(subAreaRecycler)

            contentFrame = FrameLayout(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                )
            }
            inflater.inflate(R.layout.fragment_base_list, contentFrame, true)
            emptyView = TextView(ctx).apply {
                textSize = 16f
                setTextColor(ThemePalette.textEmptyColor)
                gravity = Gravity.CENTER
                visibility = View.GONE
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER
                )
            }
            contentFrame.addView(emptyView)
            root.addView(contentFrame)
            return root
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            feedKind = runCatching {
                FeedKind.valueOf(arguments?.getString(ARG_FEED_KIND).orEmpty())
            }.getOrDefault(FeedKind.AREA)
            parentAreaId = arguments?.getLong(ARG_PARENT_ID, 0L) ?: 0L
            selectedAreaId = 0L

            setupSubAreaBar()

            recyclerView = contentFrame.findViewById(R.id.recyclerView)
            val grid = GridLayoutManager(requireContext(), 4)
            recyclerView.layoutManager = grid
            recyclerView.setHasFixedSize(true)
            recyclerView.setItemViewCacheSize(16)
            (recyclerView as? tv.bbll.revive.ui.view.GridFocusRecyclerView)?.onRequestLoadMore = {
                if (!loading && hasMore) {
                    page++
                    loadRooms(append = true)
                }
            }

            adapter = VideoGridAdapter { item ->
                (activity as? MainActivity)?.openLivePlayer(
                    item.roomId,
                    item.title,
                    item.upName,
                    item.bvid // we store upMid in bvid for live items
                )
            }
            recyclerView.adapter = adapter

            recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0 && !loading && hasMore) {
                        val last = grid.findLastVisibleItemPosition()
                        if (last >= adapter.itemCount - 8) {
                            page++
                            loadRooms(append = true)
                        }
                    }
                }
            })

            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(contentFrame)
            loadRooms(append = false)
        }

        private fun setupSubAreaBar() {
            if (feedKind != FeedKind.AREA || parentAreaId <= 0L) {
                subAreaRecycler.visibility = View.GONE
                return
            }
            allSubAreas = subAreasFor(parentAreaId)
            if (allSubAreas.isEmpty()) {
                subAreaRecycler.visibility = View.GONE
                return
            }
            subAreaRecycler.visibility = View.VISIBLE
            subAreaAdapter = SubAreaChipAdapter(
                onSelectArea = { newAreaId ->
                    if (newAreaId != selectedAreaId) {
                        selectedAreaId = newAreaId
                        refreshSubAreaChips()
                        refresh()
                    }
                },
                onOpenMore = { openAllSubAreasDialog() }
            )
            subAreaRecycler.adapter = subAreaAdapter
            refreshSubAreaChips()
        }

        private fun refreshSubAreaChips() {
            val items = ArrayList<SubAreaChipItem>()
            items.add(SubAreaChipItem(id = 0L, label = "全部", isMore = false))
            val inline = allSubAreas.take(MAX_INLINE_SUB_AREAS)
            if (selectedAreaId > 0L && inline.none { it.id == selectedAreaId }) {
                allSubAreas.firstOrNull { it.id == selectedAreaId }?.let { chosen ->
                    items.add(SubAreaChipItem(id = chosen.id, label = chosen.name, isMore = false))
                }
            }
            inline.forEach { sub ->
                items.add(SubAreaChipItem(id = sub.id, label = sub.name, isMore = false))
            }
            if (allSubAreas.size > MAX_INLINE_SUB_AREAS) {
                items.add(SubAreaChipItem(id = -1L, label = "更多 (${allSubAreas.size})", isMore = true))
            }
            subAreaAdapter?.submit(items, selectedAreaId)
        }

        private fun openAllSubAreasDialog() {
            val ctx = context ?: return
            val labels = ArrayList<String>(allSubAreas.size + 1)
            labels.add("全部")
            allSubAreas.forEach { labels.add(it.name) }
            val currentIdx = if (selectedAreaId == 0L) {
                0
            } else {
                val found = allSubAreas.indexOfFirst { it.id == selectedAreaId }
                if (found >= 0) found + 1 else 0
            }
            TvDialogs.showOptionList(
                context = ctx,
                title = "选择二级分区",
                options = labels,
                currentIndex = currentIdx
            ) { idx ->
                val newId = if (idx == 0) 0L else allSubAreas.getOrNull(idx - 1)?.id ?: 0L
                if (newId != selectedAreaId) {
                    selectedAreaId = newId
                    refreshSubAreaChips()
                    refresh()
                }
            }
        }

        override fun onDestroyView() {
            super.onDestroyView()
            if (::contentFrame.isInitialized) {
                tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(contentFrame)
            }
        }

        fun refresh() {
            if (!isAdded || loading) return
            page = 1
            hasMore = true
            seenRoomIds.clear()
            emptyView.visibility = View.GONE
            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(contentFrame)
            recyclerView.scrollToPosition(0)
            loadRooms(append = false)
        }

        private fun hideSpinner(append: Boolean) {
            if (!append && isAdded) {
                tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(contentFrame)
            }
        }

        private fun showEmpty(msg: String) {
            emptyView.text = msg
            emptyView.visibility = View.VISIBLE
        }

        private fun loadRooms(append: Boolean) {
            if (loading) return
            if (!append) {
                seenRoomIds.clear()
                emptyView.visibility = View.GONE
            }
            if (feedKind == FeedKind.FOLLOWING && !appState.isLogin) {
                hasMore = false
                adapter.submitList(emptyList(), false)
                hideSpinner(append)
                showEmpty("请先登录后查看关注的直播")
                return
            }

            loading = true
            viewLifecycleOwner.lifecycleScope.launch {
                val res = when (feedKind) {
                    FeedKind.RECOMMEND -> biliExtApi.fetchLiveUserRecommend(page)
                    FeedKind.FOLLOWING -> biliExtApi.fetchFollowingLiveRooms(page)
                    FeedKind.AREA -> biliExtApi.fetchLiveAreaRooms(parentAreaId, selectedAreaId, page)
                }

                loading = false
                if (!isAdded) return@launch

                if (res.ok) {
                    val fresh = res.entries.filter { seenRoomIds.add(it.roomId) }
                    if (fresh.isNotEmpty()) {
                        hasMore = res.hasMore
                        adapter.submitList(fresh.map { MediaCardMapper.fromLiveRoomEntry(it) }, append)
                        hideSpinner(append)
                    } else if (!append && feedKind == FeedKind.RECOMMEND) {
                        loadFallbackRecommendRooms()
                    } else {
                        hasMore = false
                        hideSpinner(append)
                        if (!append) {
                            adapter.submitList(emptyList(), false)
                            showEmpty(
                                if (feedKind == FeedKind.FOLLOWING) "暂无关注的正在开播主播" else "当前分区暂无直播"
                            )
                        }
                    }
                } else {
                    if (!append && feedKind == FeedKind.RECOMMEND) {
                        loadFallbackRecommendRooms()
                    } else if (append) {
                        hasMore = false
                    } else {
                        hideSpinner(false)
                        if (feedKind == FeedKind.FOLLOWING) {
                            showEmpty(res.errorMessage.ifEmpty { "加载关注直播失败" })
                        } else {
                            Toast.makeText(
                                requireContext(),
                                res.errorMessage.ifEmpty { "加载直播失败，请稍后重试" },
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
            }
        }

        private fun loadFallbackRecommendRooms() {
            loading = true
            networkManager.getLiveList(object : NetResultCallback<BaseResponse<LiveListWrapper>> {
                override fun onResponse(response: BaseResponse<LiveListWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val merged = LinkedHashMap<Long, LiveRoomItem>()
                    response?.data?.recommend_room_list.orEmpty().forEach { merged[it.roomid] = it }
                    response?.data?.room_list.orEmpty().forEach { wrapper ->
                        wrapper.list.orEmpty().forEach { merged[it.roomid] = it }
                    }
                    hasMore = false
                    adapter.submitList(merged.values.map { MediaCardMapper.fromLiveRoom(it) }, false)
                    hideSpinner(false)
                    if (merged.isEmpty()) showEmpty("暂无推荐直播")
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (isAdded) {
                        hideSpinner(false)
                        Toast.makeText(requireContext(), "加载直播失败，请稍后重试", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        }

        private data class SubAreaChipItem(
            val id: Long,
            val label: String,
            val isMore: Boolean
        )

        private class SubAreaChipAdapter(
            private val onSelectArea: (Long) -> Unit,
            private val onOpenMore: () -> Unit
        ) : RecyclerView.Adapter<SubAreaChipAdapter.ChipVH>() {

            private val items = mutableListOf<SubAreaChipItem>()
            private var selectedId: Long = 0L

            fun submit(newItems: List<SubAreaChipItem>, newSelectedId: Long) {
                items.clear()
                items.addAll(newItems)
                selectedId = newSelectedId
                notifyDataSetChanged()
            }

            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChipVH {
                val ctx = parent.context
                val tv = TextView(ctx).apply {
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    maxLines = 1
                    isFocusable = true
                    isClickable = true
                    setPadding(ctx.dp(14f), ctx.dp(5f), ctx.dp(14f), ctx.dp(5f))
                    layoutParams = RecyclerView.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { marginEnd = ctx.dp(8f) }
                }
                return ChipVH(tv)
            }

            override fun getItemCount(): Int = items.size

            override fun onBindViewHolder(holder: ChipVH, position: Int) {
                val item = items[position]
                val tv = holder.labelView
                val ctx = tv.context
                val focusColor = ThemePalette.focusHighlightColor(ctx)
                val activeColor = ThemePalette.activeHighlightColor(ctx)
                val radius = ctx.dpF(14f)
                val isSelected = !item.isMore && item.id == selectedId

                fun applyStyle(hasFocus: Boolean) {
                    val bg = when {
                        hasFocus -> focusColor
                        isSelected -> activeColor
                        else -> ThemePalette.surfaceButtonMutedColor
                    }
                    tv.background = ThemePalette.roundedDrawable(bg, radius)
                    val textColor = if (hasFocus || isSelected) Color.WHITE else ThemePalette.textSecondaryColor
                    tv.setTextColor(textColor)
                    androidx.core.widget.TextViewCompat.setCompoundDrawableTintList(
                        tv,
                        android.content.res.ColorStateList.valueOf(textColor)
                    )
                }

                tv.text = item.label
                tv.compoundDrawablePadding = ctx.dp(3f)
                tv.setCompoundDrawablesRelativeWithIntrinsicBounds(
                    0,
                    0,
                    if (item.isMore) R.drawable.ic_chevron_down_small else 0,
                    0
                )
                applyStyle(tv.hasFocus())
                tv.setOnFocusChangeListener { _, hasFocus -> applyStyle(hasFocus) }
                tv.setOnClickListener {
                    if (item.isMore) onOpenMore() else onSelectArea(item.id)
                }
            }

            class ChipVH(val labelView: TextView) : RecyclerView.ViewHolder(labelView)
        }

        companion object {
            private const val ARG_FEED_KIND = "feed_kind"
            private const val ARG_PARENT_ID = "parent_area_id"
            private const val MAX_INLINE_SUB_AREAS = 14

            fun newInstance(
                kind: FeedKind,
                parentAreaId: Long = 0L
            ): LiveCategoryFeedFragment = LiveCategoryFeedFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_FEED_KIND, kind.name)
                    putLong(ARG_PARENT_ID, parentAreaId)
                }
            }
        }
    }
}
