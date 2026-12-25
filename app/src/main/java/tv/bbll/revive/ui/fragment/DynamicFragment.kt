package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import kotlinx.coroutines.launch
import tv.bbll.revive.R
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.AllDynamicResponse
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.FollowingResponse
import tv.bbll.revive.network.response.UserDynamicResponse
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import org.koin.android.ext.android.inject

class DynamicFragment : Fragment(), tv.bbll.revive.ui.view.Refreshable {

    private val networkManager: NetworkManager by inject()
    private val biliExtApi: BiliExtApi by inject()
    private val appState: tv.bbll.revive.AppState by inject()

    data class UpEntry(
        val uid: String?, // null means "全部动态"
        val name: String,
        val avatarUrl: String?
    )

    private lateinit var leftRecycler: RecyclerView
    private lateinit var rightRecycler: RecyclerView
    private lateinit var upAdapter: UpListAdapter
    private lateinit var videoAdapter: VideoGridAdapter

    private var selectedUid: String? = null
    private var currentPage = 1
    private var currentOffset: Long? = null
    private var hasMore = true
    private var loading = false
    private var pendingFocusFollowingList = false
    private val loadedUpUids = linkedSetOf<String>()
    private var followingPage = 1
    private var followingHasMore = false
    private var followingLoading = false
    private var followingLoadGeneration = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_dynamic, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        leftRecycler = view.findViewById(R.id.recyclerViewLeft)
        rightRecycler = view.findViewById(R.id.recyclerViewRight)

        val leftLayoutManager = LinearLayoutManager(requireContext())
        leftRecycler.layoutManager = leftLayoutManager
        upAdapter = UpListAdapter(
            recyclerView = leftRecycler,
            onNearEnd = { loadNextFollowingPage() }
        ) { entry ->
            val isRefresh = (selectedUid == entry.uid)
            selectedUid = entry.uid
            currentPage = 1
            currentOffset = null
            hasMore = true
            tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
            rightRecycler.scrollToPosition(0)
            if (isRefresh && entry.uid == null) {
                loadFollowingUps()
            }
            loadVideos(append = false)
        }
        leftRecycler.adapter = upAdapter
        leftRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !followingLoading && followingHasMore) {
                    val last = leftLayoutManager.findLastVisibleItemPosition()
                    if (last >= upAdapter.itemCount - 10) {
                        loadNextFollowingPage()
                    }
                }
            }
        })

        val grid = GridLayoutManager(requireContext(), 3)
        rightRecycler.layoutManager = grid
        rightRecycler.setHasFixedSize(true)
        rightRecycler.setItemViewCacheSize(16)
        videoAdapter = VideoGridAdapter { item ->
            (activity as? MainActivity)?.openVideoPlayer(
                item.bvid,
                item.aid,
                item.cid,
                item.title,
                item.upName
            )
        }
        rightRecycler.adapter = videoAdapter

        rightRecycler.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasMore) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= videoAdapter.itemCount - 6) {
                        currentPage++
                        loadVideos(append = true)
                    }
                }
            }
        })

        // Initial entry: "全部动态"
        pendingFocusFollowingList = arguments?.getBoolean(ARG_FOCUS_FOLLOWING_LIST, false) == true
        upAdapter.submitList(listOf(UpEntry(null, "全部动态", null)))
        if (pendingFocusFollowingList) {
            focusLeftItem(0)
        }
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
        loadFollowingUps()
        loadVideos(append = false)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
    }

    override fun refreshCurrentPage() {
        if (!isAdded || !::rightRecycler.isInitialized) return
        currentPage = 1
        currentOffset = null
        hasMore = true
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.show(view)
        rightRecycler.scrollToPosition(0)
        if (selectedUid == null) {
            loadFollowingUps()
        }
        loadVideos(append = false)
    }

    private fun loadFollowingUps() {
        val gen = ++followingLoadGeneration
        loadedUpUids.clear()
        followingPage = 1
        followingLoading = false
        followingHasMore = appState.userMid > 0L

        networkManager.getFollowing(object : NetResultCallback<BaseResponse<FollowingResponse>> {
            override fun onResponse(response: BaseResponse<FollowingResponse>?) {
                if (!isAdded || gen != followingLoadGeneration) return
                val list = mutableListOf(UpEntry(null, "全部动态", null))
                response?.data?.items.orEmpty().forEach { wrapper ->
                    val info = wrapper.user_profile?.info ?: return@forEach
                    val uid = info.uid
                    val name = info.uname
                    if (!uid.isNullOrEmpty() && !name.isNullOrEmpty() && loadedUpUids.add(uid)) {
                        list.add(UpEntry(uid, name, info.face))
                    }
                }
                upAdapter.submitList(list)
                if (pendingFocusFollowingList && list.size > 1) {
                    pendingFocusFollowingList = false
                    focusLeftItem(1)
                }
                loadNextFollowingPage(gen)
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded || gen != followingLoadGeneration) return
                loadNextFollowingPage(gen)
            }
        })
    }

    private fun loadNextFollowingPage(gen: Int = followingLoadGeneration) {
        if (followingLoading || !followingHasMore || gen != followingLoadGeneration) return
        val myMid = appState.userMid
        if (myMid <= 0L) {
            followingHasMore = false
            return
        }
        followingLoading = true
        val pageToFetch = followingPage
        viewLifecycleOwner.lifecycleScope.launch {
            val res = biliExtApi.fetchFollowings(vmid = myMid, page = pageToFetch, pageSize = 50)
            if (!isAdded || gen != followingLoadGeneration) {
                followingLoading = false
                return@launch
            }
            followingLoading = false
            if (!res.ok) {
                followingHasMore = false
                if (pendingFocusFollowingList) {
                    pendingFocusFollowingList = false
                    focusLeftItem(if (upAdapter.itemCount > 1) 1 else 0)
                }
                return@launch
            }
            followingPage = pageToFetch + 1
            followingHasMore = res.hasMore
            val appended = mutableListOf<UpEntry>()
            for (entry in res.entries) {
                val uidStr = entry.mid.toString()
                if (loadedUpUids.add(uidStr)) {
                    appended.add(UpEntry(uidStr, entry.uname, entry.face))
                }
            }
            if (appended.isNotEmpty()) {
                upAdapter.appendItems(appended)
                if (pendingFocusFollowingList) {
                    pendingFocusFollowingList = false
                    focusLeftItem(if (upAdapter.itemCount > 1) 1 else 0)
                }
            } else if (followingHasMore) {
                loadNextFollowingPage(gen)
            } else if (pendingFocusFollowingList) {
                pendingFocusFollowingList = false
                focusLeftItem(if (upAdapter.itemCount > 1) 1 else 0)
            }
        }
    }

    private fun loadVideos(append: Boolean) {
        loading = true
        val uid = selectedUid
        if (uid == null) {
            networkManager.getAllDynamic(currentPage, currentOffset, object : NetResultCallback<BaseResponse<AllDynamicResponse>> {
                override fun onResponse(response: BaseResponse<AllDynamicResponse>?) {
                    loading = false
                    if (!isAdded) return
                    val data = response?.data
                    if (data != null) {
                        hasMore = data.has_more
                        if (data.offset > 0L) {
                            currentOffset = data.offset
                        }
                        val cards = data.items.orEmpty().map { it.toCard() }
                        videoAdapter.submitList(cards, append)
                    } else if (!append) {
                        videoAdapter.submitList(emptyList(), false)
                    }
                    if (!append) animateRightIn()
                }

                override fun onFailure(th: Throwable?) {
                    loading = false
                    if (isAdded) {
                        rightRecycler.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                        Toast.makeText(requireContext(), "加载动态失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            })
        } else {
            val uidLong = uid.toLongOrNull() ?: 0L
            viewLifecycleOwner.lifecycleScope.launch {
                val res = if (uidLong > 0L) biliExtApi.fetchUserVideos(uidLong, currentPage, 30) else null
                if (!isAdded || selectedUid != uid) {
                    loading = false
                    return@launch
                }
                if (res != null && res.ok) {
                    loading = false
                    hasMore = res.hasMore
                    val cards = res.entries.map { v ->
                        MediaCardItem(
                            title = v.title,
                            coverUrl = v.cover,
                            upName = v.author,
                            pubTimeText = tv.bbll.revive.util.FormatUtils.formatRelativeTime(v.createdSec),
                            playCountText = VideoGridAdapter.formatCount(v.playCount),
                            danmakuText = VideoGridAdapter.formatCount(v.danmakuCount),
                            durationText = v.durationText,
                            bvid = v.bvid,
                            aid = v.aid,
                            cid = 0L
                        )
                    }
                    videoAdapter.submitList(cards, append)
                    if (!append) animateRightIn()
                    return@launch
                }
                networkManager.getUserDynamic(uid, currentPage, 20, object : NetResultCallback<BaseResponse<UserDynamicResponse>> {
                    override fun onResponse(response: BaseResponse<UserDynamicResponse>?) {
                        loading = false
                        if (!isAdded) return
                        val data = response?.data
                        if (data != null) {
                            hasMore = data.has_more
                            val cards = data.archives.orEmpty().map { it.toCard() }
                            videoAdapter.submitList(cards, append)
                        } else if (!append) {
                            videoAdapter.submitList(emptyList(), false)
                        }
                        if (!append) animateRightIn()
                    }

                    override fun onFailure(th: Throwable?) {
                        loading = false
                        if (isAdded) {
                            rightRecycler.animate().alpha(1f).translationY(0f).setDuration(150L).start()
                            Toast.makeText(requireContext(), "加载 UP 动态失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                        }
                    }
                })
            }
        }
    }

    fun focusFollowingList() {
        if (!isAdded || !::leftRecycler.isInitialized) return
        if (upAdapter.itemCount > 1) {
            focusLeftItem(1)
        } else {
            pendingFocusFollowingList = true
            focusLeftItem(0)
        }
    }

    private fun focusLeftItem(targetPos: Int) {
        if (!::leftRecycler.isInitialized) return
        leftRecycler.scrollToPosition(targetPos)
        leftRecycler.post {
            if (!isAdded) return@post
            leftRecycler.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                ?: leftRecycler.getChildAt(0)?.requestFocus()
        }
    }

    private fun animateRightIn() {
        tv.bbll.revive.ui.view.RefreshSpinnerOverlay.hide(view)
    }

    private fun VideoModel.toCard(): MediaCardItem = MediaCardMapper.fromVideo(this)

    private class UpListAdapter(
        private val recyclerView: RecyclerView,
        private val onNearEnd: () -> Unit,
        private val onSelect: (UpEntry) -> Unit
    ) : RecyclerView.Adapter<UpListAdapter.VH>() {

        private val items = mutableListOf<UpEntry>()
        private var selectedPos = 0

        fun submitList(newItems: List<UpEntry>) {
            items.clear()
            items.addAll(newItems)
            notifyDataSetChanged()
        }

        fun appendItems(moreItems: List<UpEntry>) {
            if (moreItems.isEmpty()) return
            val start = items.size
            items.addAll(moreItems)
            notifyItemRangeInserted(start, moreItems.size)
        }

        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val clickView: View = view.findViewById(R.id.click_view)
            val indicator: View = view.findViewById(R.id.indicator)
            val avatar: AppCompatImageView = view.findViewById(R.id.image_avatar)
            val name: AppCompatTextView = view.findViewById(R.id.text_name)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_following, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val entry = items[position]
            val isActive = (position == selectedPos)
            holder.name.text = entry.name
            holder.indicator.visibility = if (entry.uid == null) View.VISIBLE else View.INVISIBLE
            holder.clickView.isSelected = isActive
            holder.name.setTextColor(Color.WHITE)

            if (entry.uid == null) {
                holder.avatar.setImageResource(R.drawable.tab_dynamic)
                holder.avatar.setColorFilter(Color.WHITE)
            } else {
                holder.avatar.clearColorFilter()
                val url = when {
                    entry.avatarUrl.isNullOrEmpty() -> ""
                    entry.avatarUrl.startsWith("//") -> "https:${entry.avatarUrl}"
                    entry.avatarUrl.startsWith("http://") -> entry.avatarUrl.replaceFirst("http://", "https://")
                    else -> entry.avatarUrl
                }
                if (url.isNotEmpty()) {
                    Glide.with(holder.avatar.context)
                        .load(url)
                        .apply(RequestOptions.circleCropTransform())
                        .placeholder(R.mipmap.default_avatar)
                        .error(R.mipmap.default_avatar)
                        .into(holder.avatar)
                } else {
                    holder.avatar.setImageResource(R.mipmap.default_avatar)
                }
            }

            holder.clickView.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                val pos = holder.bindingAdapterPosition
                if (pos == RecyclerView.NO_POSITION) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        val nextPos = pos + 1
                        if (nextPos >= items.size - 10) {
                            onNearEnd()
                        }
                        if (nextPos < items.size) {
                            view.playSoundEffect(SoundEffectConstants.NAVIGATION_DOWN)
                            focusPosition(nextPos)
                        }
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        val prevPos = pos - 1
                        if (prevPos >= 0) {
                            view.playSoundEffect(SoundEffectConstants.NAVIGATION_UP)
                            focusPosition(prevPos)
                        }
                        true
                    }
                    else -> false
                }
            }

            holder.clickView.setOnClickListener {
                val old = selectedPos
                val now = holder.bindingAdapterPosition
                if (now != RecyclerView.NO_POSITION) {
                    selectedPos = now
                    notifyItemChanged(old)
                    notifyItemChanged(now)
                    onSelect(items[now])
                }
            }
        }

        private fun focusPosition(targetPos: Int) {
            val vh = recyclerView.findViewHolderForAdapterPosition(targetPos)
            if (vh != null) {
                vh.itemView.requestFocus()
                recyclerView.scrollToPosition(targetPos)
            } else {
                recyclerView.scrollToPosition(targetPos)
                recyclerView.post {
                    recyclerView.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    companion object {
        private const val ARG_FOCUS_FOLLOWING_LIST = "focus_following_list"

        fun newInstance(focusFollowingList: Boolean = false): DynamicFragment =
            DynamicFragment().apply {
                arguments = Bundle().apply {
                    putBoolean(ARG_FOCUS_FOLLOWING_LIST, focusFollowingList)
                }
            }
    }
}
