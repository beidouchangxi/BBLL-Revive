package tv.bbll.revive.ui.fragment

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.UserDynamicResponse
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import org.koin.android.ext.android.inject

class UpSpaceFragment : Fragment() {

    private val networkManager: NetworkManager by inject()

    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: VideoGridAdapter
    private var upMid: String = ""
    private var upName: String = ""
    private var upFace: String = ""
    private var page = 1
    private var hasMore = true
    private var loading = false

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
            setPadding(24, 24, 24, 16)
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 16, 20)
        }

        val avatar = ImageView(ctx).apply {
            id = R.id.image_avatar
            layoutParams = LinearLayout.LayoutParams(84, 84)
        }
        val title = TextView(ctx).apply {
            id = R.id.text_name
            textSize = 24f
            setTextColor(Color.WHITE)
            setPadding(20, 0, 0, 0)
        }
        header.addView(avatar)
        header.addView(title)
        root.addView(header)

        recyclerView = RecyclerView(ctx).apply {
            id = R.id.recyclerView
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            clipToPadding = false
            setPadding(0, 0, 0, 48)
        }
        root.addView(recyclerView)
        return root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        upMid = arguments?.getString(ARG_MID).orEmpty()
        upName = arguments?.getString(ARG_NAME).orEmpty()
        upFace = arguments?.getString(ARG_FACE).orEmpty()

        view.findViewById<TextView>(R.id.text_name).text = "${upName.ifEmpty { "UP主" }} 的投稿视频"
        val avatarView = view.findViewById<ImageView>(R.id.image_avatar)
        if (upFace.isNotEmpty()) {
            val norm = if (upFace.startsWith("http://")) upFace.replaceFirst("http://", "https://") else upFace
            Glide.with(this)
                .load(norm)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .into(avatarView)
        } else {
            avatarView.setImageResource(R.mipmap.default_avatar)
        }

        val grid = GridLayoutManager(requireContext(), 4)
        recyclerView.layoutManager = grid
        adapter = VideoGridAdapter { item ->
            (activity as? MainActivity)?.openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
        }
        recyclerView.adapter = adapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasMore) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 8) {
                        page++
                        loadVideos(append = true)
                    }
                }
            }
        })

        loadVideos(append = false)
    }

    private fun loadVideos(append: Boolean) {
        if (upMid.isEmpty()) return
        loading = true
        networkManager.getUserDynamic(upMid, page, 20, object : NetResultCallback<BaseResponse<UserDynamicResponse>> {
            override fun onResponse(response: BaseResponse<UserDynamicResponse>?) {
                loading = false
                if (!isAdded) return
                val data = response?.data ?: return
                hasMore = data.has_more
                val cards = data.archives.orEmpty().map { v ->
                    MediaCardItem(
                        title = v.title.orEmpty(),
                        coverUrl = if (!v.pic.isNullOrEmpty()) v.pic else v.cover.orEmpty(),
                        upName = v.owner?.name.orEmpty().ifEmpty { upName },
                        pubTimeText = VideoGridAdapter.formatRelativeTime(if (v.pubdate > 0L) v.pubdate else v.pub_time),
                        playCountText = VideoGridAdapter.formatCount(v.stat?.view ?: 0L),
                        danmakuText = VideoGridAdapter.formatCount(v.stat?.danmaku ?: 0L),
                        durationText = VideoGridAdapter.formatDuration(v.duration),
                        bvid = v.bvid.orEmpty(),
                        aid = v.aid,
                        cid = v.cid
                    )
                }
                adapter.submitList(cards, append)
            }

            override fun onFailure(th: Throwable?) {
                loading = false
                if (isAdded) {
                    Toast.makeText(requireContext(), "加载 UP 主视频失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }

    companion object {
        private const val ARG_MID = "up_mid"
        private const val ARG_NAME = "up_name"
        private const val ARG_FACE = "up_face"

        fun newInstance(mid: String, name: String, face: String = ""): UpSpaceFragment = UpSpaceFragment().apply {
            arguments = Bundle().apply {
                putString(ARG_MID, mid)
                putString(ARG_NAME, name)
                putString(ARG_FACE, face)
            }
        }
    }
}
