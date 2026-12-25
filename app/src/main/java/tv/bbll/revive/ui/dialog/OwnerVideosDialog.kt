package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.Window
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.user.CheckRelationModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseBaseResponse
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.UserDynamicResponse
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

class OwnerVideosDialog(
    context: Context,
    private val networkManager: NetworkManager,
    private val appState: AppState,
    private val upMid: String,
    private val upName: String,
    private val upFace: String,
    private val currentBvid: String,
    private val currentAid: Long,
    private val onSelectVideo: (MediaCardItem) -> Unit
) : Dialog(context) {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isFollowing = false
    private var page = 1
    private var hasMore = true
    private var loading = false
    private var didAutoLocate = false

    private lateinit var adapter: VideoGridAdapter
    private lateinit var recyclerView: RecyclerView
    private lateinit var progressBar: ProgressBar
    private lateinit var nameView: AppCompatTextView
    private lateinit var avatarView: AppCompatImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.dialog_owner_detail)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        avatarView = findViewById(R.id.image_avatar)
        nameView = findViewById(R.id.text_name)
        val buttonFollow = findViewById<View>(R.id.button_follow)
        val iconFollow = findViewById<AppCompatImageView>(R.id.icon_follow)
        val textFollow = findViewById<AppCompatTextView>(R.id.text_follow)
        recyclerView = findViewById(R.id.recyclerView)
        progressBar = findViewById(R.id.progressBar)

        nameView.text = formatHeaderTitle()

        if (upFace.isNotEmpty()) {
            loadAvatar(upFace)
        } else {
            avatarView.setImageResource(R.mipmap.default_avatar)
        }

        fun updateFollowUi() {
            textFollow.text = if (isFollowing) "已关注" else "关注"
            iconFollow.visibility = if (isFollowing) View.GONE else View.VISIBLE
        }

        if (appState.isLogin && upMid.isNotEmpty()) {
            networkManager.checkUserRelation(upMid, object : NetResultCallback<BaseResponse<CheckRelationModel>> {
                override fun onResponse(response: BaseResponse<CheckRelationModel>?) {
                    val attr = response?.data?.attribute ?: 0
                    isFollowing = (attr == 2 || attr == 6)
                    if (isShowing) updateFollowUi()
                }

                override fun onFailure(th: Throwable?) {}
            })
        }

        buttonFollow.setOnClickListener {
            if (!appState.isLogin) {
                Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val act = if (isFollowing) 2 else 1
            networkManager.userRelationModify(upMid, act, object : NetResultCallback<BaseBaseResponse> {
                override fun onResponse(response: BaseBaseResponse?) {
                    if (response?.code == 0) {
                        isFollowing = (act == 1)
                        updateFollowUi()
                        Toast.makeText(context, if (isFollowing) "已关注" else "已取消关注", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, response?.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    Toast.makeText(context, "操作失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        val grid = GridLayoutManager(context, 3)
        recyclerView.layoutManager = grid
        adapter = VideoGridAdapter { item ->
            dismiss()
            onSelectVideo(item)
        }
        recyclerView.adapter = adapter

        recyclerView.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                if (dy > 0 && !loading && hasMore) {
                    val last = grid.findLastVisibleItemPosition()
                    if (last >= adapter.itemCount - 6) {
                        page++
                        loadVideos(append = true)
                    }
                }
            }
        })

        fetchFollowerStats()
        loadVideos(append = false)
    }

    private fun formatHeaderTitle(followerCount: Long? = null): String {
        val parts = mutableListOf(upName.ifEmpty { "UP主" })
        if (upMid.isNotEmpty()) {
            parts.add("UID $upMid")
        }
        if (followerCount != null && followerCount >= 0L) {
            parts.add("${VideoGridAdapter.formatCount(followerCount)}粉丝")
        }
        return parts.joinToString("   ·   ")
    }

    private fun loadAvatar(rawUrl: String) {
        val norm = when {
            rawUrl.startsWith("//") -> "https:$rawUrl"
            rawUrl.startsWith("http://") -> rawUrl.replaceFirst("http://", "https://")
            else -> rawUrl
        }
        Glide.with(context)
            .load(norm)
            .apply(RequestOptions.circleCropTransform())
            .placeholder(R.mipmap.default_avatar)
            .error(R.mipmap.default_avatar)
            .into(avatarView)
    }

    private fun fetchFollowerStats() {
        if (upMid.isEmpty()) return
        Thread {
            try {
                val url = if (upFace.isEmpty()) {
                    "https://api.bilibili.com/x/web-interface/card?mid=$upMid"
                } else {
                    "https://api.bilibili.com/x/relation/stat?vmid=$upMid"
                }
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 4000
                    readTimeout = 4000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", networkManager.currentUA)
                    setRequestProperty("Referer", "https://www.bilibili.com")
                }
                val body = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                conn.disconnect()
                val data = JSONObject(body).optJSONObject("data")
                val card = data?.optJSONObject("card")
                val followers = if (card != null) {
                    data.optLong("follower", card.optLong("fans", -1L))
                } else {
                    data?.optLong("follower", -1L) ?: -1L
                }
                val fetchedFace = card?.optString("face").orEmpty()
                mainHandler.post {
                    if (!isShowing) return@post
                    if (followers >= 0L) {
                        nameView.text = formatHeaderTitle(followers)
                    }
                    if (upFace.isEmpty() && fetchedFace.isNotEmpty()) {
                        loadAvatar(fetchedFace)
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun loadVideos(append: Boolean) {
        if (upMid.isEmpty()) return
        loading = true
        if (!append) progressBar.visibility = View.VISIBLE
        networkManager.getUserDynamic(upMid, page, 20, object : NetResultCallback<BaseResponse<UserDynamicResponse>> {
            override fun onResponse(response: BaseResponse<UserDynamicResponse>?) {
                loading = false
                if (!isShowing) return
                progressBar.visibility = View.GONE
                val data = response?.data ?: return
                hasMore = data.has_more
                val cards = data.archives.orEmpty().map { v ->
                    MediaCardMapper.fromVideo(v, fallbackUpName = upName)
                }
                adapter.submitList(cards, append)
                if (!append && !didAutoLocate && cards.isNotEmpty()) {
                    didAutoLocate = true
                    val targetIdx = cards.indexOfFirst {
                        (currentBvid.isNotEmpty() && it.bvid == currentBvid) ||
                            (currentAid > 0L && it.aid == currentAid)
                    }.coerceAtLeast(0)
                    recyclerView.scrollToPosition(targetIdx)
                    recyclerView.post {
                        recyclerView.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                            ?: recyclerView.getChildAt(0)?.requestFocus()
                    }
                }
            }

            override fun onFailure(th: Throwable?) {
                loading = false
                if (isShowing) {
                    progressBar.visibility = View.GONE
                    Toast.makeText(context, "加载 UP 主视频失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            }
        })
    }
}
