package tv.bbll.revive.ui.fragment

import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.series.FollowSeriesResult
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.*
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.VideoGridAdapter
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
                            resumeSec = resume,
                            extraId = "archive_${h.history?.oid ?: h.kid}"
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

    private fun showDeleteConfirmDialog(item: MediaCardItem, position: Int) {
        val ctx = context ?: return
        val dp = resources.displayMetrics.density
        val actionLabel = when (feedType) {
            FeedType.HISTORY -> "删除历史记录"
            FeedType.FAVORITE -> "移出收藏夹"
            FeedType.FOLLOWING_BANGUMI -> "取消追番"
            FeedType.FOLLOWING_CINEMA -> "取消追剧"
            FeedType.LATER_WATCH -> "移出稍后观看"
            else -> return
        }
        val dlg = Dialog(ctx)
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F02A2D34"))
                cornerRadius = 12f * dp
            }
            val p = (24f * dp).toInt()
            setPadding(p, p, p, p)
            layoutParams = ViewGroup.LayoutParams((460f * dp).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val titleTv = TextView(ctx).apply {
            text = actionLabel
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        }
        val msgTv = TextView(ctx).apply {
            text = "确定要将「${item.title}」$actionLabel 吗？"
            textSize = 15f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            setPadding(0, (10f * dp).toInt(), 0, (18f * dp).toInt())
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
        }
        fun makeBtn(label: String, danger: Boolean): TextView = TextView(ctx).apply {
            text = label
            textSize = 16f
            setTextColor(Color.WHITE)
            isFocusable = true
            isClickable = true
            setPadding((20f * dp).toInt(), (10f * dp).toInt(), (20f * dp).toInt(), (10f * dp).toInt())
            val normal = GradientDrawable().apply {
                setColor(Color.parseColor(if (danger) "#66E53935" else "#44FFFFFF"))
                cornerRadius = 8f * dp
            }
            val focused = GradientDrawable().apply {
                setColor(Color.parseColor(if (danger) "#FFE53935" else "#FF9575CD"))
                cornerRadius = 8f * dp
            }
            background = normal
            setOnFocusChangeListener { v, hasFocus -> v.background = if (hasFocus) focused else normal }
        }
        val cancelBtn = makeBtn("取消", danger = false).apply {
            setOnClickListener { dlg.dismiss() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (12f * dp).toInt() }
        }
        val confirmBtn = makeBtn("确定", danger = true).apply {
            setOnClickListener {
                dlg.dismiss()
                executeDeleteItem(item, position, actionLabel)
            }
        }
        row.addView(cancelBtn)
        row.addView(confirmBtn)
        container.addView(titleTv)
        container.addView(msgTv)
        container.addView(row)
        dlg.setContentView(container)
        dlg.show()
        confirmBtn.requestFocus()
    }

    private fun executeDeleteItem(item: MediaCardItem, position: Int, actionLabel: String) {
        val mainHandler = Handler(Looper.getMainLooper())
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

        val cookies = networkManager.cookiePersistor.loadAll()
        val csrf = cookies.firstOrNull { it.name == "bili_jct" }?.value.orEmpty()
        if (csrf.isEmpty()) {
            Toast.makeText(requireContext(), "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        val cookieHeader = cookies.joinToString("; ") { "${it.name}=${it.value}" }
        val (urlStr, formBody) = when (feedType) {
            FeedType.HISTORY -> "https://api.bilibili.com/x/v2/history/delete" to "kid=${item.extraId}&csrf=$csrf"
            FeedType.FAVORITE -> "https://api.bilibili.com/x/v3/fav/resource/batch-del" to "resources=${item.aid}:2&media_id=${appState.defaultFavoriteId}&csrf=$csrf"
            FeedType.LATER_WATCH -> "https://api.bilibili.com/x/v2/history/toview/del" to "aid=${item.aid}&csrf=$csrf"
            else -> return
        }
        Thread {
            try {
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 5000
                    readTimeout = 6000
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://www.bilibili.com")
                    setRequestProperty("Cookie", cookieHeader)
                }
                conn.outputStream.use { it.write(formBody.toByteArray(Charsets.UTF_8)) }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val json = JSONObject(body)
                val code = json.optInt("code", -1)
                mainHandler.post {
                    if (!isAdded) return@post
                    if (code == 0) {
                        onSuccess()
                    } else {
                        Toast.makeText(requireContext(), json.optString("message", "操作失败 ($code)"), Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    if (isAdded) Toast.makeText(requireContext(), "操作失败: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }.start()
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
