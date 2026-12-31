package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.util.SparseArray
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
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
import tv.bbll.revive.util.ThemePalette

class LiveFragment : Fragment(), tv.bbll.revive.ui.view.Refreshable {

    private val biliExtApi: BiliExtApi by inject()
    private lateinit var viewPager: ViewPager
    private lateinit var pagerAdapter: FragmentStatePagerAdapter

    enum class FeedKind { FOLLOWING, RECOMMEND, AREA }

    private data class LiveTabSpec(
        val title: String,
        val kind: FeedKind,
        val parentAreaId: Long = 0L,
        val areaId: Long = 0L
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
                return LiveCategoryFeedFragment.newInstance(spec.kind, spec.parentAreaId, spec.areaId)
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

    companion object {
        @Volatile
        private var cachedAreas: List<BiliExtApi.LiveParentArea> = emptyList()
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::viewPager.isInitialized) return
        registeredFragments.get(viewPager.currentItem)?.refresh()
    }

    class LiveCategoryFeedFragment : Fragment() {

        private val networkManager: NetworkManager by inject()
        private val biliExtApi: BiliExtApi by inject()
        private val appState: AppState by inject()
        private lateinit var recyclerView: RecyclerView
        private lateinit var emptyView: TextView
        private lateinit var adapter: VideoGridAdapter

        private var feedKind: FeedKind = FeedKind.AREA
        private var parentAreaId: Long = 0L
        private var areaId: Long = 0L
        private var page = 1
        private var hasMore = true
        private var loading = false
        private val seenRoomIds = HashSet<Long>()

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
            emptyView = TextView(requireContext()).apply {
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
            root.addView(emptyView)
            return root
        }

        override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
            super.onViewCreated(view, savedInstanceState)
            feedKind = runCatching {
                FeedKind.valueOf(arguments?.getString(ARG_FEED_KIND).orEmpty())
            }.getOrDefault(FeedKind.AREA)
            parentAreaId = arguments?.getLong(ARG_PARENT_ID, 0L) ?: 0L
            areaId = arguments?.getLong(ARG_AREA_ID, 0L) ?: 0L

            recyclerView = view.findViewById(R.id.recyclerView)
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

            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
            loadRooms(append = false)
        }

        override fun onDestroyView() {
            super.onDestroyView()
            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
        }

        fun refresh() {
            if (!isAdded || loading) return
            page = 1
            hasMore = true
            seenRoomIds.clear()
            emptyView.visibility = View.GONE
            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
            recyclerView.scrollToPosition(0)
            loadRooms(append = false)
        }

        private fun hideSpinner(append: Boolean) {
            if (!append && isAdded) {
                tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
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
                    FeedKind.AREA -> biliExtApi.fetchLiveAreaRooms(parentAreaId, areaId, page)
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
                        if (!append && adapter.itemCount == 0) {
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

        companion object {
            private const val ARG_FEED_KIND = "feed_kind"
            private const val ARG_PARENT_ID = "parent_area_id"
            private const val ARG_AREA_ID = "area_id"

            fun newInstance(
                kind: FeedKind,
                parentAreaId: Long = 0L,
                areaId: Long = 0L
            ): LiveCategoryFeedFragment = LiveCategoryFeedFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_FEED_KIND, kind.name)
                    putLong(ARG_PARENT_ID, parentAreaId)
                    putLong(ARG_AREA_ID, areaId)
                }
            }
        }
    }
}
