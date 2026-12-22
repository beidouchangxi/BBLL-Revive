package com.xx.blbl.ui.fragment

import android.os.Bundle
import android.util.SparseArray
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentStatePagerAdapter
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager.widget.ViewPager
import com.google.android.material.tabs.TabLayout
import com.xx.blbl.R
import com.xx.blbl.model.live.LiveRoomItem
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.network.response.LiveCategoryDetailListWrapper
import com.xx.blbl.network.response.LiveListWrapper
import com.xx.blbl.ui.MainActivity
import com.xx.blbl.ui.adapter.MediaCardItem
import com.xx.blbl.ui.adapter.VideoGridAdapter
import org.koin.android.ext.android.inject

class LiveFragment : Fragment() {

    private val areas = listOf(
        "推荐" to 0L,
        "网游" to 2L,
        "手游" to 3L,
        "单机游戏" to 6L,
        "娱乐" to 1L,
        "电台" to 5L,
        "虚拟主播" to 9L,
        "生活" to 10L,
        "知识" to 11L,
        "赛事" to 13L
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
        val viewPager = view.findViewById<ViewPager>(R.id.viewPager)

        viewPager.adapter = object : FragmentStatePagerAdapter(
            childFragmentManager,
            BEHAVIOR_RESUME_ONLY_CURRENT_FRAGMENT
        ) {
            override fun getCount(): Int = areas.size
            override fun getItem(position: Int): Fragment =
                LiveCategoryFeedFragment.newInstance(areas[position].second)

            override fun getPageTitle(position: Int): CharSequence = areas[position].first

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
        viewPager.offscreenPageLimit = 1
        tabLayout.setupWithViewPager(viewPager)
        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab?) {}
            override fun onTabUnselected(tab: TabLayout.Tab?) {}
            override fun onTabReselected(tab: TabLayout.Tab?) {
                val pos = tab?.position ?: return
                registeredFragments.get(pos)?.refresh()
            }
        })
    }

    class LiveCategoryFeedFragment : Fragment() {

        private val networkManager: NetworkManager by inject()
        private lateinit var recyclerView: RecyclerView
        private lateinit var adapter: VideoGridAdapter

        private var parentAreaId: Long = 0L
        private var page = 1
        private var hasMore = true
        private var loading = false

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
            parentAreaId = arguments?.getLong(ARG_PARENT_ID, 0L) ?: 0L

            recyclerView = view.findViewById(R.id.recyclerView)
            val grid = GridLayoutManager(requireContext(), 4)
            recyclerView.layoutManager = grid
            recyclerView.setHasFixedSize(true)
            recyclerView.setItemViewCacheSize(16)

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

            loadRooms(append = false)
        }

        fun refresh() {
            if (!isAdded || loading) return
            page = 1
            hasMore = true
            recyclerView.animate().cancel()
            recyclerView.animate()
                .alpha(0.12f)
                .setDuration(120L)
                .withEndAction {
                    if (!isAdded) return@withEndAction
                    recyclerView.scrollToPosition(0)
                    loadRooms(append = false)
                }
                .start()
        }

        private fun animateIn(append: Boolean) {
            if (!append && isAdded) {
                recyclerView.animate().cancel()
                recyclerView.alpha = 0f
                recyclerView.translationY = 18f
                recyclerView.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220L)
                    .start()
            }
        }

        private fun loadRooms(append: Boolean) {
            loading = true
            networkManager.getLiveCategoryDetailList(
                0L,
                parentAreaId,
                page,
                object : NetResultCallback<BaseResponse<LiveCategoryDetailListWrapper>> {
                    override fun onResponse(response: BaseResponse<LiveCategoryDetailListWrapper>?) {
                        loading = false
                        if (!isAdded) return
                        val data = response?.data
                        val rooms = data?.list.orEmpty()
                        if (rooms.isNotEmpty()) {
                            hasMore = (data?.has_more ?: 1) == 1
                            adapter.submitList(rooms.map { it.toCard() }, append)
                            animateIn(append)
                        } else if (!append && parentAreaId == 0L) {
                            // Fallback to getLiveList combining recommend + all module room_lists
                            loadFallbackRecommendRooms()
                        } else {
                            hasMore = false
                            animateIn(append)
                        }
                    }

                    override fun onFailure(th: Throwable?) {
                        loading = false
                        if (!isAdded) return
                        if (!append && parentAreaId == 0L) {
                            loadFallbackRecommendRooms()
                        } else if (append) {
                            hasMore = false
                        } else {
                            recyclerView.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                            Toast.makeText(requireContext(), "加载直播失败，请稍后重试", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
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
                    adapter.submitList(merged.values.map { it.toCard() }, false)
                    animateIn(false)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (isAdded) {
                        recyclerView.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                    }
                }
            })
        }

        private fun LiveRoomItem.toCard(): MediaCardItem = MediaCardItem(
            title = this.title.orEmpty(),
            coverUrl = this.cover.orEmpty(),
            upName = this.uname.orEmpty(),
            playCountText = VideoGridAdapter.formatCount(this.online),
            durationText = this.area_v2_name.orEmpty(),
            bvid = this.uid.orEmpty(),
            isLive = true,
            roomId = this.roomid
        )

        companion object {
            private const val ARG_PARENT_ID = "parent_area_id"
            fun newInstance(parentAreaId: Long): LiveCategoryFeedFragment = LiveCategoryFeedFragment().apply {
                arguments = Bundle().apply { putLong(ARG_PARENT_ID, parentAreaId) }
            }
        }
    }
}
