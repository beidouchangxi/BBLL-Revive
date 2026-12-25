package tv.bbll.revive.ui.fragment

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.series.FollowSeriesResult
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.*
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.ui.dialog.TvDialogs
import org.koin.android.ext.android.inject

class VideoFeedFragment : Fragment() {

    enum class FeedType {
        RECOMMEND, HOT, BANGUMI, CINEMA, RANKING, HISTORY, FAVORITE, FOLLOWING_BANGUMI, FOLLOWING_CINEMA, LATER_WATCH
    }

    private val networkManager: NetworkManager by inject()
    private val extApi: BiliExtApi by inject()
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

        val supportsDelete = feedType == FeedType.HISTORY ||
            feedType == FeedType.FAVORITE ||
            feedType == FeedType.FOLLOWING_BANGUMI ||
            feedType == FeedType.FOLLOWING_CINEMA ||
            feedType == FeedType.LATER_WATCH

        adapter = VideoGridAdapter(
            onLongClick = if (supportsDelete) { item, pos ->
                showDeleteConfirmDialog(item, pos)
                true
            } else null
        ) { item ->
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

        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
        loadData(append = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
    }

    fun refresh() {
        if (!isAdded || loading) return
        page = 1
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
        recyclerView.scrollToPosition(0)
        loadData(append = false)
    }

    private fun animateListIn(append: Boolean) {
        if (!append && isAdded) {
            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
        }
    }

    private fun supportsPagination(): Boolean =
        feedType == FeedType.RECOMMEND || feedType == FeedType.HOT ||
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
                    val list = response?.data?.list.orEmpty().map { MediaCardMapper.fromHistory(it) }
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
                                val list = detailResp?.data?.medias.orEmpty().map { MediaCardMapper.fromFavorite(it) }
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
                            aid = s.first_ep,
                            seasonId = s.season_id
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
                            aid = s.first_ep,
                            seasonId = s.season_id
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
        }
    }

    private fun VideoModel.toCard(): MediaCardItem = MediaCardMapper.fromVideo(this)

    private fun showDeleteConfirmDialog(item: MediaCardItem, position: Int) {
        val ctx = context ?: return
        val actionLabel = when (feedType) {
            FeedType.HISTORY -> "删除历史记录"
            FeedType.FAVORITE -> "移出收藏夹"
            FeedType.FOLLOWING_BANGUMI -> "取消追番"
            FeedType.FOLLOWING_CINEMA -> "取消追剧"
            FeedType.LATER_WATCH -> "移出稍后观看"
            else -> return
        }
        TvDialogs.showConfirm(
            context = ctx,
            title = actionLabel,
            message = "确定要将「${item.title}」$actionLabel 吗？",
            confirmLabel = "确定",
            cancelLabel = "取消",
            isDanger = true
        ) {
            executeDeleteItem(item, position, actionLabel)
        }
    }

    private fun executeDeleteItem(item: MediaCardItem, position: Int, actionLabel: String) {
        fun onSuccess() {
            if (!isAdded) return
            adapter.removeItemAt(position)
            Toast.makeText(requireContext(), "已$actionLabel", Toast.LENGTH_SHORT).show()
            if (adapter.itemCount > 0) {
                val targetPos = position.coerceIn(0, adapter.itemCount - 1)
                recyclerView.post {
                    recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                        ?: recyclerView.getChildAt(0)?.requestFocus()
                }
            }
        }

        if (feedType == FeedType.FOLLOWING_BANGUMI || feedType == FeedType.FOLLOWING_CINEMA) {
            if (item.seasonId <= 0L) return
            networkManager.cancelFollowSeries(item.seasonId, object : NetResultCallback<Base2Response<FollowSeriesResult>> {
                override fun onResponse(response: Base2Response<FollowSeriesResult>?) {
                    if (!isAdded) return
                    if (response != null && response.code == 0) {
                        onSuccess()
                    } else {
                        Toast.makeText(requireContext(), response?.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isAdded) Toast.makeText(requireContext(), "操作失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
            return
        }

        viewLifecycleOwner.lifecycleScope.launch {
            val result = when (feedType) {
                FeedType.HISTORY -> extApi.deleteHistory(item.extraId)
                FeedType.FAVORITE -> extApi.deleteFavorite(item.aid, appState.defaultFavoriteId)
                FeedType.LATER_WATCH -> extApi.deleteLaterWatch(item.aid)
                else -> return@launch
            }
            if (!isAdded) return@launch
            if (result.ok) {
                onSuccess()
            } else {
                Toast.makeText(requireContext(), result.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showError(th: Throwable?) {
        if (!isAdded) return
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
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
