package com.xx.blbl.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xx.blbl.AppState
import com.xx.blbl.R
import com.xx.blbl.model.video.VideoModel
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.*
import com.xx.blbl.ui.MainActivity
import com.xx.blbl.ui.adapter.MediaCardItem
import com.xx.blbl.ui.adapter.VideoGridAdapter
import org.koin.android.ext.android.inject

class VideoFeedFragment : Fragment() {

    enum class FeedType {
        RECOMMEND, HOT, BANGUMI, CINEMA, RANKING, HISTORY, FAVORITE, FOLLOWING_BANGUMI, FOLLOWING_CINEMA, LATER_WATCH, DYNAMIC, LIVE
    }

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: VideoGridAdapter

    private var feedType: FeedType = FeedType.RECOMMEND
    private var zoneRid: Int = 0
    private var page = 1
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
        feedType = FeedType.valueOf(arguments?.getString(ARG_TYPE) ?: FeedType.RECOMMEND.name)
        zoneRid = arguments?.getInt(ARG_RID, 0) ?: 0

        recyclerView = view.findViewById(R.id.recyclerView)
        val grid = GridLayoutManager(requireContext(), 4)
        recyclerView.layoutManager = grid
        recyclerView.setHasFixedSize(true)
        recyclerView.setItemViewCacheSize(16)

        adapter = VideoGridAdapter { item ->
            val act = activity as? MainActivity ?: return@VideoGridAdapter
            if (item.isLive) {
                act.openLivePlayer(item.roomId, item.title, item.upName)
            } else {
                act.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName, item.resumeSec)
            }
        }
        recyclerView.adapter = adapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 8 && supportsPagination()) {
                        page++
                        loadData(append = true)
                    }
                }
            }
        })

        loadData(append = false)
    }

    fun refresh() {
        if (!isAdded || loading) return
        page = 1
        recyclerView.animate().cancel()
        recyclerView.animate()
            .alpha(0.12f)
            .setDuration(120L)
            .withEndAction {
                if (!isAdded) return@withEndAction
                recyclerView.scrollToPosition(0)
                loadData(append = false)
            }
            .start()
    }

    private fun animateListIn(append: Boolean) {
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

    private fun supportsPagination(): Boolean =
        feedType == FeedType.RECOMMEND || feedType == FeedType.HOT || feedType == FeedType.DYNAMIC ||
            feedType == FeedType.BANGUMI || feedType == FeedType.CINEMA ||
            feedType == FeedType.FOLLOWING_BANGUMI || feedType == FeedType.FOLLOWING_CINEMA

    private fun loadData(append: Boolean) {
        loading = true
        when (feedType) {
            FeedType.RECOMMEND -> networkManager.getRecommendVideos(page, 20, object : NetResultCallback<BaseResponse<RecommendListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<RecommendListDataModel<VideoModel>>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.item.orEmpty()
                        .filter { v ->
                            !v.title.isNullOrBlank() &&
                                (!v.bvid.isNullOrBlank() || v.aid > 0L || v.id > 0L) &&
                                (!v.pic.isNullOrBlank() || !v.cover.isNullOrBlank())
                        }
                        .map { it.toCard() }
                    adapter.submitList(list, append)
                    animateListIn(append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.HOT -> networkManager.getHotVideos(page, 20, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { it.toCard() }
                    adapter.submitList(list, append)
                    animateListIn(append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.BANGUMI -> networkManager.getAllSeries(1, page, emptyList(), object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { s ->
                        MediaCardItem(
                            title = s.title.orEmpty(),
                            coverUrl = s.cover.orEmpty(),
                            upName = s.subTitle.orEmpty().ifEmpty { s.desc.orEmpty() },
                            durationText = s.new_ep?.index_show.orEmpty(),
                            aid = s.oid
                        )
                    }
                    adapter.submitList(list, append)
                    animateListIn(append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.CINEMA -> networkManager.getAllSeries(2, page, emptyList(), object : NetResultCallback<BaseResponse<GetAllSeriesWrapper>> {
                override fun onResponse(response: BaseResponse<GetAllSeriesWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { s ->
                        MediaCardItem(
                            title = s.title.orEmpty(),
                            coverUrl = s.cover.orEmpty(),
                            upName = s.subTitle.orEmpty().ifEmpty { s.desc.orEmpty() },
                            durationText = s.new_ep?.index_show.orEmpty(),
                            aid = s.oid
                        )
                    }
                    adapter.submitList(list, append)
                    animateListIn(append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.RANKING -> networkManager.getRanking(zoneRid, object : NetResultCallback<BaseResponse<ListDataModel<VideoModel>>> {
                override fun onResponse(response: BaseResponse<ListDataModel<VideoModel>>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { it.toCard() }
                    adapter.submitList(list, false)
                    animateListIn(false)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.HISTORY -> networkManager.getHistory(0L, 30, object : NetResultCallback<BaseResponse<HistoryListResponse>> {
                override fun onResponse(response: BaseResponse<HistoryListResponse>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { h ->
                        val resume = if (h.progress > 0L && (h.duration <= 0L || h.progress < h.duration - 5L)) h.progress else 0L
                        val durLabel = if (h.progress > 0L && h.duration > 0L) {
                            "${VideoGridAdapter.formatDuration(h.progress)}/${VideoGridAdapter.formatDuration(h.duration)}"
                        } else {
                            VideoGridAdapter.formatDuration(h.duration)
                        }
                        MediaCardItem(
                            title = h.title.orEmpty(),
                            coverUrl = h.cover.orEmpty(),
                            upName = h.author_name.orEmpty(),
                            pubTimeText = VideoGridAdapter.formatRelativeTime(h.view_at),
                            durationText = durLabel,
                            bvid = h.history?.bvid.orEmpty(),
                            aid = h.history?.oid ?: 0L,
                            cid = h.history?.cid ?: 0L,
                            resumeSec = resume
                        )
                    }
                    adapter.submitList(list, false)
                    animateListIn(false)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.FAVORITE -> {
                if (appState.userMid <= 0L) {
                    loading = false
                    return
                }
                networkManager.getFavoriteFolders(appState.userMid, object : NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> {
                    override fun onResponse(response: BaseResponse<FavoriteFoldersWrapper>?) {
                        if (!isAdded) { loading = false; return }
                        val firstFolder = response?.data?.list?.firstOrNull()
                        if (firstFolder == null) {
                            loading = false
                            adapter.submitList(emptyList(), false)
                            return
                        }
                        appState.defaultFavoriteId = firstFolder.id
                        networkManager.getFavoriteFolderDetail(firstFolder.id, page, 20, object : NetResultCallback<BaseResponse<FavoriteFolderDetailWrapper>> {
                            override fun onResponse(detailResp: BaseResponse<FavoriteFolderDetailWrapper>?) {
                                loading = false
                                if (!isAdded) return
                                val list = detailResp?.data?.medias.orEmpty().map { m ->
                                    MediaCardItem(
                                        title = m.title.orEmpty(),
                                        coverUrl = m.cover.orEmpty(),
                                        upName = m.author_name.orEmpty(),
                                        pubTimeText = VideoGridAdapter.formatRelativeTime(m.fav_time),
                                        durationText = VideoGridAdapter.formatDuration(m.duration),
                                        bvid = m.bvid.orEmpty(),
                                        aid = m.history?.oid ?: 0L
                                    )
                                }
                                adapter.submitList(list, append)
                                animateListIn(append)
                            }

                            override fun onFailure(th: Throwable?) {
                                loading = false
                                showError(th)
                            }
                        })
                    }

                    override fun onFailure(th: Throwable?) {
                        loading = false
                        showError(th)
                    }
                })
            }

            FeedType.FOLLOWING_BANGUMI -> networkManager.getMyFollowingSeries(1, page, 20, appState.userMid, object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { s ->
                        MediaCardItem(
                            title = s.title.orEmpty(),
                            coverUrl = s.horizontal_cover_16_9.orEmpty().ifEmpty { s.cover.orEmpty() },
                            upName = s.progress.orEmpty().ifEmpty { s.new_ep?.index_show.orEmpty() },
                            durationText = s.badge.orEmpty(),
                            aid = s.first_ep
                        )
                    }
                    adapter.submitList(list, append)
                    animateListIn(append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.FOLLOWING_CINEMA -> networkManager.getMyFollowingSeries(2, page, 20, appState.userMid, object : NetResultCallback<BaseResponse<MyFollowingResponseWrapper>> {
                override fun onResponse(response: BaseResponse<MyFollowingResponseWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { s ->
                        MediaCardItem(
                            title = s.title.orEmpty(),
                            coverUrl = s.horizontal_cover_16_9.orEmpty().ifEmpty { s.cover.orEmpty() },
                            upName = s.progress.orEmpty().ifEmpty { s.new_ep?.index_show.orEmpty() },
                            durationText = s.badge.orEmpty(),
                            aid = s.first_ep
                        )
                    }
                    adapter.submitList(list, append)
                    animateListIn(append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.LATER_WATCH -> networkManager.getLaterWatch(object : NetResultCallback<BaseResponse<LaterWatchWrapper>> {
                override fun onResponse(response: BaseResponse<LaterWatchWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.list.orEmpty().map { it.toCard() }
                    adapter.submitList(list, false)
                    animateListIn(false)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.DYNAMIC -> networkManager.getAllDynamic(page, null, object : NetResultCallback<BaseResponse<AllDynamicResponse>> {
                override fun onResponse(response: BaseResponse<AllDynamicResponse>?) {
                    loading = false
                    if (!isAdded) return
                    val list = response?.data?.items.orEmpty().map { it.toCard() }
                    adapter.submitList(list, append)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })

            FeedType.LIVE -> networkManager.getLiveList(object : NetResultCallback<BaseResponse<LiveListWrapper>> {
                override fun onResponse(response: BaseResponse<LiveListWrapper>?) {
                    loading = false
                    if (!isAdded) return
                    val rooms = response?.data?.recommend_room_list.orEmpty()
                    val list = rooms.map { r ->
                        MediaCardItem(
                            title = r.title.orEmpty(),
                            coverUrl = r.cover.orEmpty(),
                            upName = r.uname.orEmpty(),
                            playCountText = VideoGridAdapter.formatCount(r.online),
                            durationText = r.area_v2_name.orEmpty(),
                            isLive = true,
                            roomId = r.roomid
                        )
                    }
                    adapter.submitList(list, false)
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    showError(th)
                }
            })
        }
    }

    private fun VideoModel.toCard(): MediaCardItem = MediaCardItem(
        title = this.title.orEmpty(),
        coverUrl = if (!this.pic.isNullOrEmpty()) this.pic else this.cover.orEmpty(),
        upName = this.owner?.name.orEmpty(),
        pubTimeText = VideoGridAdapter.formatRelativeTime(if (this.pubdate > 0L) this.pubdate else this.pub_time),
        playCountText = VideoGridAdapter.formatCount(this.stat?.view ?: 0L),
        danmakuText = VideoGridAdapter.formatCount(this.stat?.danmaku ?: 0L),
        durationText = VideoGridAdapter.formatDuration(this.duration),
        bvid = this.bvid.orEmpty(),
        aid = this.aid,
        cid = this.cid
    )

    private fun showError(th: Throwable?) {
        if (!isAdded) return
        recyclerView.animate().alpha(1f).translationY(0f).setDuration(150L).start()
        Toast.makeText(requireContext(), "加载失败: ${th?.message ?: "网络异常"}", Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val ARG_TYPE = "feed_type"
        private const val ARG_RID = "zone_rid"
        fun newInstance(type: FeedType, rid: Int = 0): VideoFeedFragment = VideoFeedFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_TYPE, type.name)
                putInt(ARG_RID, rid)
            }
        }
    }
}
