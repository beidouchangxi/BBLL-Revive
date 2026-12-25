package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.user.CheckRelationModel
import tv.bbll.revive.model.user.SignOutModel
import tv.bbll.revive.model.user.UserStatModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseBaseResponse
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.UserDynamicResponse
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.adapter.MediaCardMapper
import tv.bbll.revive.ui.adapter.VideoGridAdapter
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette

/**
 * Unified TV profile dialog merging the signed-in user card and UP host space card.
 * Defaults to the 投稿 (Videos) tab, and also provides 动态 (Dynamics) and 合集与系列 (Collections & Series).
 */
class UserProfileDialog(
    context: Context,
    private val networkManager: NetworkManager,
    private val biliExtApi: BiliExtApi,
    private val appState: AppState,
    private val targetMid: Long,
    private val initialName: String = "",
    private val initialFace: String = "",
    private val isSelf: Boolean = false,
    private val currentBvid: String = "",
    private val currentAid: Long = 0L,
    private val onSelectVideo: (MediaCardItem) -> Unit,
    private val onOpenFollowing: (() -> Unit)? = null,
    private val onOpenFollowers: (() -> Unit)? = null,
    private val onSwitchAccount: (() -> Unit)? = null,
    private val onSignedOut: (() -> Unit)? = null
) : Dialog(context) {

    private enum class Tab { VIDEOS, DYNAMICS, COLLECTIONS }
    private enum class SizeMode { COMPACT, MEDIUM, EXPANDED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeTab: Tab = Tab.VIDEOS
    private var currentSizeMode: SizeMode? = null
    private var lastDpadKeyCode: Int = 0
    private var lastDpadTimeMs: Long = 0L
    private var lastListAdapterPos: Int = 0
    private var displayName: String = initialName
    private var displayFace: String = initialFace
    private var isFollowing = false

    // Videos tab state
    private var videosPage = 1
    private var videosHasMore = true
    private var videosLoading = false
    private var videosLoadedOnce = false
    private var didAutoLocateVideo = false

    // Dynamics tab state
    private var dynamicsOffset = ""
    private var dynamicsHasMore = true
    private var dynamicsLoading = false
    private var dynamicsLoadedOnce = false

    // Collections tab state
    private var collectionsPage = 1
    private var collectionsHasMore = true
    private var collectionsLoading = false
    private var collectionsLoadedOnce = false
    private var activeCollection: BiliExtApi.CollectionEntry? = null
    private var colVideosPage = 1
    private var colVideosHasMore = true
    private var colVideosLoading = false

    // Views
    private lateinit var avatarView: ImageView
    private lateinit var nameView: TextView
    private lateinit var levelBadgeView: TextView
    private lateinit var vipBadgeView: TextView
    private lateinit var uidView: TextView
    private lateinit var subMetaView: TextView
    private lateinit var signView: TextView
    private var btnFollowing: TextView? = null
    private var btnFollowers: TextView? = null
    private var textDynamicStat: TextView? = null
    private var btnFollowToggle: TextView? = null

    private lateinit var tabVideos: TextView
    private lateinit var tabDynamics: TextView
    private lateinit var tabCollections: TextView

    private lateinit var contentArea: FrameLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var emptyOrErrorTv: TextView
    private lateinit var videosRecycler: RecyclerView
    private lateinit var dynamicsRecycler: RecyclerView
    private lateinit var collectionsContainer: LinearLayout
    private lateinit var collectionBackRow: LinearLayout
    private lateinit var collectionBackBtn: TextView
    private lateinit var collectionDetailTitle: TextView
    private lateinit var collectionsRecycler: RecyclerView
    private lateinit var collectionVideosRecycler: RecyclerView

    private lateinit var videosAdapter: VideoGridAdapter
    private lateinit var dynamicsAdapter: DynamicAdapter
    private lateinit var collectionsAdapter: CollectionAdapter
    private lateinit var collectionVideosAdapter: VideoGridAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val dp = context.resources.displayMetrics.density
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        val root = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 16f,
            padHDp = 24f,
            padVDp = 18f
        )

        root.addView(buildHeader(dp, focusColor, activeColor))

        root.addView(View(context).apply {
            setBackgroundColor(Color.parseColor("#22FFFFFF"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (1f * dp).toInt().coerceAtLeast(1)
            ).apply {
                topMargin = (12f * dp).toInt()
                bottomMargin = (10f * dp).toInt()
            }
        })

        root.addView(buildTabBar(dp, focusColor, activeColor))
        root.addView(buildContentArea(dp, focusColor, activeColor))

        root.viewTreeObserver.addOnGlobalFocusChangeListener { oldFocus, newFocus ->
            if (!isShowing) return@addOnGlobalFocusChangeListener
            val rv = currentActiveRecyclerView() ?: return@addOnGlobalFocusChangeListener
            if (oldFocus != null && isViewDescendant(rv, oldFocus)) {
                rv.findContainingViewHolder(oldFocus)?.bindingAdapterPosition
                    ?.takeIf { it != RecyclerView.NO_POSITION }
                    ?.let { lastListAdapterPos = it }
                val escapedOutside = newFocus == null || !isViewDescendant(rv, newFocus)
                val recentNonUp = lastDpadKeyCode != KeyEvent.KEYCODE_DPAD_UP &&
                    (System.currentTimeMillis() - lastDpadTimeMs) < 600L
                if (escapedOutside && recentNonUp) {
                    rv.post {
                        if (!isShowing) return@post
                        val cur = currentFocus
                        if (cur != null && isViewDescendant(rv, cur)) return@post
                        val target = rv.findViewHolderForAdapterPosition(lastListAdapterPos)?.itemView
                            ?: rv.getChildAt((rv.childCount - 1).coerceAtLeast(0))
                        target?.requestFocus()
                    }
                }
            }
        }

        setContentView(root)
        updateTabStyles(dp, focusColor, activeColor)

        // Load profile metadata + default 投稿 videos
        loadProfileHeaderInfo()
        loadVideos(append = false)

        if (isSelf) {
            (btnFollowing ?: tabVideos).requestFocus()
        } else {
            tabVideos.requestFocus()
        }
    }

    override fun onStart() {
        super.onStart()
        updateAdaptiveSize(force = true)
    }

    private fun computeDesiredSizeMode(): SizeMode {
        return when (activeTab) {
            Tab.VIDEOS -> when {
                !videosLoadedOnce -> if (isSelf) SizeMode.COMPACT else SizeMode.EXPANDED
                videosAdapter.itemCount == 0 -> SizeMode.COMPACT
                videosAdapter.itemCount <= 3 -> SizeMode.MEDIUM
                else -> SizeMode.EXPANDED
            }
            Tab.DYNAMICS -> when {
                !dynamicsLoadedOnce -> currentSizeMode ?: SizeMode.COMPACT
                dynamicsAdapter.itemCount == 0 -> SizeMode.COMPACT
                dynamicsAdapter.itemCount == 1 -> SizeMode.MEDIUM
                else -> SizeMode.EXPANDED
            }
            Tab.COLLECTIONS -> when {
                activeCollection != null -> SizeMode.EXPANDED
                !collectionsLoadedOnce -> currentSizeMode ?: SizeMode.COMPACT
                collectionsAdapter.itemCount == 0 -> SizeMode.COMPACT
                collectionsAdapter.itemCount <= 2 -> SizeMode.MEDIUM
                else -> SizeMode.EXPANDED
            }
        }
    }

    private fun updateAdaptiveSize(force: Boolean = false) {
        if (!::contentArea.isInitialized) return
        val mode = computeDesiredSizeMode()
        if (!force && mode == currentSizeMode) return
        currentSizeMode = mode

        val dm = context.resources.displayMetrics
        val dp = dm.density
        val lp = contentArea.layoutParams as LinearLayout.LayoutParams
        val (targetW, targetH) = when (mode) {
            SizeMode.COMPACT -> {
                lp.height = (108f * dp).toInt()
                lp.weight = 0f
                (dm.widthPixels * 0.60f).toInt().coerceAtLeast((540f * dp).toInt()) to ViewGroup.LayoutParams.WRAP_CONTENT
            }
            SizeMode.MEDIUM -> {
                lp.height = (232f * dp).toInt()
                lp.weight = 0f
                (dm.widthPixels * 0.76f).toInt().coerceAtLeast((660f * dp).toInt()) to ViewGroup.LayoutParams.WRAP_CONTENT
            }
            SizeMode.EXPANDED -> {
                lp.height = 0
                lp.weight = 1f
                (dm.widthPixels * 0.88f).toInt().coerceAtLeast((760f * dp).toInt()) to
                    (dm.heightPixels * 0.88f).toInt().coerceAtLeast((480f * dp).toInt())
            }
        }
        contentArea.layoutParams = lp
        window?.setLayout(targetW, targetH)
    }

    override fun onStop() {
        scope.cancel()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    lastDpadKeyCode = event.keyCode
                    lastDpadTimeMs = System.currentTimeMillis()
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && activeTab == Tab.COLLECTIONS && activeCollection != null) {
            exitCollectionDetail()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun buildHeader(dp: Float, focusColor: Int, activeColor: Int): View {
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val avatarSz = (60f * dp).toInt()
        avatarView = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSz, avatarSz).apply {
                marginEnd = (16f * dp).toInt()
            }
        }
        loadAvatar(displayFace)
        header.addView(avatarView)

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val nameRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nameView = TextView(context).apply {
            text = displayName.ifEmpty { if (isSelf) appState.nickname.ifEmpty { "用户" } else "UP主" }
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        levelBadgeView = TextView(context).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CCFB7299"))
                cornerRadius = 4f * dp
            }
            setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (8f * dp).toInt() }
            visibility = View.GONE
        }
        vipBadgeView = TextView(context).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(activeColor)
                cornerRadius = 4f * dp
            }
            setPadding((7f * dp).toInt(), (2f * dp).toInt(), (7f * dp).toInt(), (2f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (6f * dp).toInt() }
            visibility = View.GONE
        }
        uidView = TextView(context).apply {
            text = if (targetMid > 0L) "UID $targetMid" else ""
            textSize = 13f
            setTextColor(Color.parseColor("#AABBCC"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = (10f * dp).toInt() }
        }
        if (isSelf) {
            if (appState.userLevel >= 0) {
                levelBadgeView.text = "LV${appState.userLevel}"
                levelBadgeView.visibility = View.VISIBLE
            }
            val vipText = appState.userVip.ifEmpty { if (appState.isVip) "大会员" else "普通会员" }
            vipBadgeView.text = vipText
            vipBadgeView.visibility = View.VISIBLE
        }
        nameRow.addView(nameView)
        nameRow.addView(levelBadgeView)
        nameRow.addView(vipBadgeView)
        nameRow.addView(uidView)
        infoCol.addView(nameRow)

        val statsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (6f * dp).toInt() }
        }
        if (isSelf) {
            val followingBtn = makeHeaderChip("关注 --", dp, focusColor) {
                dismiss()
                onOpenFollowing?.invoke()
            }
            val followersBtn = makeHeaderChip("粉丝 --", dp, focusColor) {
                dismiss()
                onOpenFollowers?.invoke()
            }
            btnFollowing = followingBtn
            btnFollowers = followersBtn
            textDynamicStat = TextView(context).apply {
                text = "动态 --   ·   硬币 ${appState.coinMoney}"
                textSize = 13f
                setTextColor(Color.parseColor("#CCFFFFFF"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginStart = (10f * dp).toInt() }
            }
            subMetaView = textDynamicStat!!
            statsRow.addView(followingBtn)
            statsRow.addView(followersBtn)
            statsRow.addView(textDynamicStat)
        } else {
            subMetaView = TextView(context).apply {
                text = "加载 UP 主信息中..."
                textSize = 13f
                setTextColor(Color.parseColor("#CCFFFFFF"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            statsRow.addView(subMetaView)
        }
        infoCol.addView(statsRow)

        val signNormalBg = ColorDrawable(Color.TRANSPARENT)
        val signFocusBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 6f * dp
        }
        signView = TextView(context).apply {
            textSize = 13f
            setTextColor(Color.parseColor("#B8FFFFFF"))
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            background = signNormalBg
            setPadding((6f * dp).toInt(), (3f * dp).toInt(), (6f * dp).toInt(), (3f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (4f * dp).toInt() }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) signFocusBg else signNormalBg
            }
        }
        infoCol.addView(signView)
        header.addView(infoCol)

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (isSelf) {
            val switchBtn = TvDialogs.makeActionButton(
                context = context,
                label = "切换账号",
                normalColor = Color.parseColor("#33FFFFFF"),
                focusColor = focusColor,
                padHDp = 16f,
                padVDp = 8f,
                textSp = 14f
            ) {
                dismiss()
                onSwitchAccount?.invoke()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = (10f * dp).toInt() }
            }
            val signOutBtn = TvDialogs.makeActionButton(
                context = context,
                label = "退出登录",
                normalColor = Color.parseColor("#44E53935"),
                focusColor = Color.parseColor("#FFE53935"),
                padHDp = 16f,
                padVDp = 8f,
                textSp = 14f
            ) {
                networkManager.signOut(object : NetResultCallback<BaseResponse<SignOutModel>> {
                    override fun onResponse(response: BaseResponse<SignOutModel>?) {
                        appState.clearUser()
                        dismiss()
                        onSignedOut?.invoke()
                    }

                    override fun onFailure(th: Throwable?) {
                        appState.clearUser()
                        dismiss()
                        onSignedOut?.invoke()
                    }
                })
            }
            actionsRow.addView(switchBtn)
            actionsRow.addView(signOutBtn)
        } else {
            val followBtn = TvDialogs.makeActionButton(
                context = context,
                label = "+ 关注",
                normalColor = activeColor,
                focusColor = focusColor,
                padHDp = 18f,
                padVDp = 8f,
                textSp = 14f
            ) {
                toggleFollowUp()
            }.apply {
                setTypeface(null, Typeface.BOLD)
            }
            btnFollowToggle = followBtn
            actionsRow.addView(followBtn)
        }
        header.addView(actionsRow)
        return header
    }

    private fun makeHeaderChip(label: String, dp: Float, focusColor: Int, onClick: () -> Unit): TextView {
        val normalBg = GradientDrawable().apply {
            setColor(Color.parseColor("#2AFFFFFF"))
            cornerRadius = 10f * dp
        }
        val focusBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 10f * dp
        }
        return TextView(context).apply {
            text = label
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isFocusable = true
            isClickable = true
            background = normalBg
            setPadding((12f * dp).toInt(), (4f * dp).toInt(), (12f * dp).toInt(), (4f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (8f * dp).toInt() }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
            }
            setOnClickListener { onClick() }
        }
    }

    private fun buildTabBar(dp: Float, focusColor: Int, activeColor: Int): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10f * dp).toInt() }
        }

        fun makeTab(label: String, tab: Tab): TextView = TextView(context).apply {
            id = View.generateViewId()
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            isFocusable = true
            isClickable = true
            setPadding((18f * dp).toInt(), (7f * dp).toInt(), (18f * dp).toInt(), (7f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = (10f * dp).toInt() }
            setOnFocusChangeListener { _, _ -> updateTabStyles(dp, focusColor, activeColor) }
            setOnClickListener { switchTab(tab, dp, focusColor, activeColor) }
        }

        tabVideos = makeTab("投稿", Tab.VIDEOS)
        tabDynamics = makeTab("动态", Tab.DYNAMICS)
        tabCollections = makeTab("合集与系列", Tab.COLLECTIONS)

        tabVideos.nextFocusLeftId = tabVideos.id
        tabVideos.nextFocusRightId = tabDynamics.id
        tabDynamics.nextFocusLeftId = tabVideos.id
        tabDynamics.nextFocusRightId = tabCollections.id
        tabCollections.nextFocusLeftId = tabDynamics.id
        tabCollections.nextFocusRightId = tabCollections.id

        row.addView(tabVideos)
        row.addView(tabDynamics)
        row.addView(tabCollections)
        return row
    }

    private fun updateTabStyles(dp: Float, focusColor: Int, activeColor: Int) {
        fun style(tv: TextView, selected: Boolean) {
            val bgColor = when {
                tv.hasFocus() -> focusColor
                selected -> activeColor
                else -> Color.parseColor("#22FFFFFF")
            }
            tv.background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = 14f * dp
            }
            tv.setTextColor(if (tv.hasFocus() || selected) Color.WHITE else Color.parseColor("#CCFFFFFF"))
        }
        style(tabVideos, activeTab == Tab.VIDEOS)
        style(tabDynamics, activeTab == Tab.DYNAMICS)
        style(tabCollections, activeTab == Tab.COLLECTIONS)
    }

    private fun buildContentArea(dp: Float, focusColor: Int, activeColor: Int): View {
        contentArea = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val area = contentArea

        // 1. Videos (投稿)
        videosRecycler = createFocusTrappedRecyclerView().apply {
            val grid = GridLayoutManager(context, 3)
            layoutManager = grid
            clipToPadding = false
            setPadding(0, 0, 0, (16f * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0 && !videosLoading && videosHasMore) {
                        val last = grid.findLastVisibleItemPosition()
                        if (last >= videosAdapter.itemCount - 9) {
                            videosPage++
                            loadVideos(append = true)
                        }
                    }
                }
            })
        }
        videosAdapter = VideoGridAdapter { item ->
            dismiss()
            onSelectVideo(item)
        }
        videosRecycler.adapter = videosAdapter
        area.addView(videosRecycler)

        // 2. Dynamics (动态)
        dynamicsRecycler = createFocusTrappedRecyclerView().apply {
            val lm = LinearLayoutManager(context)
            layoutManager = lm
            visibility = View.GONE
            clipToPadding = false
            setPadding(0, 0, 0, (16f * dp).toInt())
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0 && !dynamicsLoading && dynamicsHasMore) {
                        val last = lm.findLastVisibleItemPosition()
                        if (last >= dynamicsAdapter.itemCount - 5) {
                            loadDynamics(append = true)
                        }
                    }
                }
            })
        }
        dynamicsAdapter = DynamicAdapter(
            dp = dp,
            focusColor = focusColor,
            activeColor = activeColor,
            accentColor = ThemePalette.accentTextColor(context),
            onOpenComments = { entry -> openDynamicComments(entry) },
            onPlayVideo = { entry, video -> playDynamicVideo(entry, video) },
            onViewImages = { images, startIdx ->
                TvImageViewer.show(
                    context = context,
                    scope = scope,
                    pictures = images,
                    startIndex = startIdx,
                    userAgent = networkManager.currentUA
                )
            },
            onLongClickDynamic = { entry, pos -> toggleDynamicLike(entry, pos) }
        )
        dynamicsRecycler.adapter = dynamicsAdapter
        area.addView(dynamicsRecycler)

        // 3. Collections & Series (合集与系列)
        collectionsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        collectionBackRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (10f * dp).toInt() }
        }
        collectionBackBtn = TvDialogs.makeActionButton(
            context = context,
            label = "← 返回合集与系列",
            normalColor = Color.parseColor("#33FFFFFF"),
            focusColor = focusColor,
            padHDp = 14f,
            padVDp = 6f,
            textSp = 13f
        ) {
            exitCollectionDetail()
        }
        collectionDetailTitle = TextView(context).apply {
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (12f * dp).toInt()
            }
        }
        collectionBackRow.addView(collectionBackBtn)
        collectionBackRow.addView(collectionDetailTitle)
        collectionsContainer.addView(collectionBackRow)

        collectionsRecycler = createFocusTrappedRecyclerView().apply {
            val grid = GridLayoutManager(context, 2)
            layoutManager = grid
            clipToPadding = false
            setPadding(0, 0, 0, (16f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    if (dy > 0 && !collectionsLoading && collectionsHasMore) {
                        val last = grid.findLastVisibleItemPosition()
                        if (last >= collectionsAdapter.itemCount - 4) {
                            collectionsPage++
                            loadCollections(append = true)
                        }
                    }
                }
            })
        }
        collectionsAdapter = CollectionAdapter(dp, focusColor, activeColor) { entry ->
            openCollectionDetail(entry)
        }
        collectionsRecycler.adapter = collectionsAdapter
        collectionsContainer.addView(collectionsRecycler)

        collectionVideosRecycler = createFocusTrappedRecyclerView().apply {
            val grid = GridLayoutManager(context, 3)
            layoutManager = grid
            visibility = View.GONE
            clipToPadding = false
            setPadding(0, 0, 0, (16f * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                    val col = activeCollection ?: return
                    if (dy > 0 && !colVideosLoading && colVideosHasMore) {
                        val last = grid.findLastVisibleItemPosition()
                        if (last >= collectionVideosAdapter.itemCount - 6) {
                            colVideosPage++
                            loadCollectionVideos(col, append = true)
                        }
                    }
                }
            })
        }
        collectionVideosAdapter = VideoGridAdapter { item ->
            dismiss()
            onSelectVideo(item)
        }
        collectionVideosRecycler.adapter = collectionVideosAdapter
        collectionsContainer.addView(collectionVideosRecycler)
        area.addView(collectionsContainer)

        progressBar = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(ThemePalette.spinnerTintColor(context))
            layoutParams = FrameLayout.LayoutParams(
                (44f * dp).toInt(),
                (44f * dp).toInt(),
                Gravity.CENTER
            )
        }
        area.addView(progressBar)

        emptyOrErrorTv = TextView(context).apply {
            textSize = 15f
            setTextColor(Color.parseColor("#AAB2C0"))
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        area.addView(emptyOrErrorTv)
        return area
    }

    private fun currentActiveRecyclerView(): RecyclerView? {
        if (!::videosRecycler.isInitialized) return null
        return when (activeTab) {
            Tab.VIDEOS -> videosRecycler
            Tab.DYNAMICS -> dynamicsRecycler
            Tab.COLLECTIONS -> if (activeCollection != null) collectionVideosRecycler else collectionsRecycler
        }
    }

    private fun isViewDescendant(parent: ViewGroup, child: View): Boolean {
        var cur = child.parent
        while (cur != null) {
            if (cur === parent) return true
            cur = cur.parent
        }
        return false
    }

    /**
     * Prevents rapid long-press DPAD_DOWN/LEFT/RIGHT inside a scrollable RecyclerView from
     * escaping out of the list back up to the dialog header buttons while new rows/pages are binding.
     */
    private fun createFocusTrappedRecyclerView(): RecyclerView = object : RecyclerView(context) {
        init {
            itemAnimator = null
            descendantFocusability = ViewGroup.FOCUS_AFTER_DESCENDANTS
        }

        override fun focusSearch(focused: View?, direction: Int): View? {
            val next = super.focusSearch(focused, direction)
            if (focused != null && (direction == View.FOCUS_DOWN || direction == View.FOCUS_LEFT || direction == View.FOCUS_RIGHT)) {
                if (next == null || !isViewDescendant(this, next)) {
                    return focused
                }
            }
            return next
        }
    }

    private fun switchTab(tab: Tab, dp: Float, focusColor: Int, activeColor: Int) {
        if (activeTab == tab) return
        activeTab = tab
        updateTabStyles(dp, focusColor, activeColor)

        videosRecycler.visibility = if (tab == Tab.VIDEOS) View.VISIBLE else View.GONE
        dynamicsRecycler.visibility = if (tab == Tab.DYNAMICS) View.VISIBLE else View.GONE
        collectionsContainer.visibility = if (tab == Tab.COLLECTIONS) View.VISIBLE else View.GONE
        emptyOrErrorTv.visibility = View.GONE
        progressBar.visibility = View.GONE

        when (tab) {
            Tab.VIDEOS -> {
                if (!videosLoadedOnce) loadVideos(append = false)
                else if (videosAdapter.itemCount == 0) showEmpty("暂无投稿视频")
            }
            Tab.DYNAMICS -> {
                if (!dynamicsLoadedOnce) loadDynamics(append = false)
                else if (dynamicsAdapter.itemCount == 0) showEmpty("暂无动态")
            }
            Tab.COLLECTIONS -> {
                if (!collectionsLoadedOnce) loadCollections(append = false)
                else if (activeCollection == null && collectionsAdapter.itemCount == 0) showEmpty("暂无合集与系列")
            }
        }
        updateAdaptiveSize()
    }

    private fun showEmpty(msg: String) {
        progressBar.visibility = View.GONE
        emptyOrErrorTv.text = msg
        emptyOrErrorTv.visibility = View.VISIBLE
    }

    private fun loadAvatar(rawUrl: String) {
        val norm = ImageUrlUtils.normalizeHttps(rawUrl)
        if (norm.isNotEmpty()) {
            Glide.with(context)
                .load(norm)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(avatarView)
        } else {
            avatarView.setImageResource(R.mipmap.default_avatar)
        }
    }

    private fun bindUserSign(rawSign: String) {
        val clean = rawSign.replace("\r", "").trim()
        if (clean.isEmpty()) {
            signView.visibility = View.GONE
            signView.isFocusable = false
            signView.isClickable = false
            signView.setOnClickListener(null)
            return
        }
        val compact = clean.replace(Regex("\\s*\n+\\s*"), "  ")
        val isLong = clean.length > 48 || clean.contains('\n')
        signView.text = if (isLong) "$compact  (点击查看完整)" else compact
        signView.visibility = View.VISIBLE
        signView.isFocusable = isLong
        signView.isClickable = isLong
        if (isLong) {
            signView.setOnClickListener {
                TvDialogs.showScrollableText(
                    context = context,
                    title = "${displayName.ifEmpty { "用户" }} 的个人介绍",
                    body = clean
                )
            }
        } else {
            signView.setOnClickListener(null)
        }
    }

    private fun loadProfileHeaderInfo() {
        if (isSelf) {
            networkManager.getUserStat(object : NetResultCallback<BaseResponse<UserStatModel>> {
                override fun onResponse(response: BaseResponse<UserStatModel>?) {
                    val stat = response?.data ?: return
                    if (!isShowing) return
                    btnFollowing?.text = "关注 ${stat.following}"
                    btnFollowers?.text = "粉丝 ${stat.follower}"
                    textDynamicStat?.text = "动态 ${stat.dynamic_count}   ·   硬币 ${appState.coinMoney}"
                }

                override fun onFailure(th: Throwable?) {}
            })
            scope.launch {
                val card = biliExtApi.fetchUserCard(targetMid) ?: return@launch
                if (!isShowing) return@launch
                bindUserSign(card.sign)
            }
        } else {
            if (appState.isLogin && targetMid > 0L) {
                networkManager.checkUserRelation(
                    targetMid.toString(),
                    object : NetResultCallback<BaseResponse<CheckRelationModel>> {
                        override fun onResponse(response: BaseResponse<CheckRelationModel>?) {
                            val attr = response?.data?.attribute ?: 0
                            isFollowing = (attr == 2 || attr == 6)
                            if (isShowing) updateFollowButtonUi()
                        }

                        override fun onFailure(th: Throwable?) {}
                    }
                )
            }
            scope.launch {
                val card = biliExtApi.fetchUserCard(targetMid) ?: return@launch
                if (!isShowing) return@launch
                if (card.name.isNotEmpty()) {
                    displayName = card.name
                    nameView.text = card.name
                }
                if (card.face.isNotEmpty() && displayFace.isEmpty()) {
                    displayFace = card.face
                    loadAvatar(card.face)
                }
                if (card.level >= 0) {
                    levelBadgeView.text = "LV${card.level}"
                    levelBadgeView.visibility = View.VISIBLE
                }
                if (card.vipLabel.isNotEmpty()) {
                    vipBadgeView.text = card.vipLabel
                    vipBadgeView.visibility = View.VISIBLE
                }
                val parts = mutableListOf<String>()
                if (card.following >= 0L) parts.add("关注 ${VideoGridAdapter.formatCount(card.following)}")
                if (card.follower >= 0L) parts.add("粉丝 ${VideoGridAdapter.formatCount(card.follower)}")
                subMetaView.text = parts.joinToString("  ·  ").ifEmpty { "UID $targetMid" }
                bindUserSign(card.sign)
            }
        }
    }

    private fun updateFollowButtonUi() {
        btnFollowToggle?.text = if (isFollowing) "已关注" else "+ 关注"
    }

    private fun toggleFollowUp() {
        if (!appState.isLogin) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        val act = if (isFollowing) 2 else 1
        networkManager.userRelationModify(
            targetMid.toString(),
            act,
            object : NetResultCallback<BaseBaseResponse> {
                override fun onResponse(response: BaseBaseResponse?) {
                    if (!isShowing) return
                    if (response?.code == 0) {
                        isFollowing = (act == 1)
                        updateFollowButtonUi()
                        Toast.makeText(context, if (isFollowing) "已关注" else "已取消关注", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, response?.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isShowing) Toast.makeText(context, "操作失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }

    private fun loadVideos(append: Boolean) {
        if (targetMid <= 0L || videosLoading) return
        videosLoading = true
        if (!append && activeTab == Tab.VIDEOS) {
            progressBar.visibility = View.VISIBLE
            emptyOrErrorTv.visibility = View.GONE
        }
        scope.launch {
            val res = biliExtApi.fetchUserVideos(targetMid, videosPage, 30)
            if (!isShowing) {
                videosLoading = false
                return@launch
            }
            if (res.ok) {
                videosLoading = false
                videosLoadedOnce = true
                if (activeTab == Tab.VIDEOS) progressBar.visibility = View.GONE
                videosHasMore = res.hasMore
                val cards = res.entries.map { v ->
                    MediaCardItem(
                        title = v.title,
                        coverUrl = v.cover,
                        upName = v.author.ifEmpty { displayName },
                        pubTimeText = tv.bbll.revive.util.FormatUtils.formatRelativeTime(v.createdSec),
                        playCountText = VideoGridAdapter.formatCount(v.playCount),
                        danmakuText = VideoGridAdapter.formatCount(v.danmakuCount),
                        durationText = v.durationText,
                        bvid = v.bvid,
                        aid = v.aid,
                        cid = 0L
                    )
                }
                videosAdapter.submitList(cards, append)
                updateAdaptiveSize()
                if (!append && videosAdapter.itemCount == 0 && activeTab == Tab.VIDEOS) {
                    showEmpty("暂无投稿视频")
                } else if (!append && !isSelf && !didAutoLocateVideo && cards.isNotEmpty() && activeTab == Tab.VIDEOS) {
                    didAutoLocateVideo = true
                    val targetIdx = cards.indexOfFirst {
                        (currentBvid.isNotEmpty() && it.bvid == currentBvid) ||
                            (currentAid > 0L && it.aid == currentAid)
                    }.coerceAtLeast(0)
                    videosRecycler.scrollToPosition(targetIdx)
                    videosRecycler.post {
                        videosRecycler.findViewHolderForAdapterPosition(targetIdx)?.itemView?.requestFocus()
                            ?: videosRecycler.getChildAt(0)?.requestFocus()
                    }
                }
                return@launch
            }

            // Fallback to legacy x/space/arc/list if WBI search is temporarily unavailable
            networkManager.getUserDynamic(
                targetMid.toString(),
                videosPage,
                20,
                object : NetResultCallback<BaseResponse<UserDynamicResponse>> {
                    override fun onResponse(response: BaseResponse<UserDynamicResponse>?) {
                        videosLoading = false
                        videosLoadedOnce = true
                        if (!isShowing) return
                        if (activeTab == Tab.VIDEOS) progressBar.visibility = View.GONE
                        val data = response?.data
                        if (data == null) {
                            updateAdaptiveSize()
                            if (!append && videosAdapter.itemCount == 0 && activeTab == Tab.VIDEOS) {
                                showEmpty(res.errorMessage.ifEmpty { "暂无投稿视频" })
                            }
                            return
                        }
                        videosHasMore = data.has_more
                        val cards = data.archives.orEmpty().map { v ->
                            MediaCardMapper.fromVideo(v, fallbackUpName = displayName)
                        }
                        videosAdapter.submitList(cards, append)
                        updateAdaptiveSize()
                        if (!append && videosAdapter.itemCount == 0 && activeTab == Tab.VIDEOS) {
                            showEmpty("暂无投稿视频")
                        }
                    }

                    override fun onFailure(th: Throwable?) {
                        videosLoading = false
                        videosLoadedOnce = true
                        if (isShowing && activeTab == Tab.VIDEOS) {
                            progressBar.visibility = View.GONE
                            updateAdaptiveSize()
                            if (!append && videosAdapter.itemCount == 0) {
                                showEmpty("加载投稿视频失败: ${th?.message ?: "网络异常"}")
                            }
                        }
                    }
                }
            )
        }
    }

    private fun loadDynamics(append: Boolean) {
        if (targetMid <= 0L || dynamicsLoading) return
        dynamicsLoading = true
        if (!append && activeTab == Tab.DYNAMICS) {
            progressBar.visibility = View.VISIBLE
            emptyOrErrorTv.visibility = View.GONE
        }
        scope.launch {
            val res = biliExtApi.fetchUserSpaceDynamics(targetMid, if (append) dynamicsOffset else "")
            dynamicsLoading = false
            dynamicsLoadedOnce = true
            if (!isShowing) return@launch
            if (activeTab == Tab.DYNAMICS) progressBar.visibility = View.GONE
            if (!res.ok) {
                if (!append && dynamicsAdapter.itemCount == 0 && activeTab == Tab.DYNAMICS) {
                    showEmpty(res.errorMessage.ifEmpty { "加载动态失败" })
                }
                return@launch
            }
            dynamicsHasMore = res.hasMore
            dynamicsOffset = res.nextOffset
            dynamicsAdapter.submit(res.entries, append)
            updateAdaptiveSize()
            if (!append && dynamicsAdapter.itemCount == 0 && activeTab == Tab.DYNAMICS) {
                showEmpty("暂无动态")
            }
        }
    }

    private fun loadCollections(append: Boolean) {
        if (targetMid <= 0L || collectionsLoading) return
        collectionsLoading = true
        if (!append && activeTab == Tab.COLLECTIONS && activeCollection == null) {
            progressBar.visibility = View.VISIBLE
            emptyOrErrorTv.visibility = View.GONE
        }
        scope.launch {
            val res = biliExtApi.fetchUserSeasonsAndSeries(targetMid, collectionsPage, 20)
            collectionsLoading = false
            collectionsLoadedOnce = true
            if (!isShowing) return@launch
            if (activeTab == Tab.COLLECTIONS && activeCollection == null) progressBar.visibility = View.GONE
            if (!res.ok) {
                if (!append && collectionsAdapter.itemCount == 0 && activeTab == Tab.COLLECTIONS) {
                    showEmpty(res.errorMessage.ifEmpty { "加载合集与系列失败" })
                }
                return@launch
            }
            collectionsHasMore = res.hasMore
            collectionsAdapter.submit(res.entries, append)
            updateAdaptiveSize()
            if (!append && collectionsAdapter.itemCount == 0 && activeTab == Tab.COLLECTIONS) {
                showEmpty("暂无合集与系列")
            }
        }
    }

    private fun openCollectionDetail(col: BiliExtApi.CollectionEntry) {
        activeCollection = col
        colVideosPage = 1
        colVideosHasMore = true
        collectionDetailTitle.text = "${if (col.isSeason) "合集" else "系列"} · ${col.title} (${col.total})"
        collectionBackRow.visibility = View.VISIBLE
        collectionsRecycler.visibility = View.GONE
        collectionVideosRecycler.visibility = View.VISIBLE
        collectionVideosAdapter.submitList(emptyList(), false)
        updateAdaptiveSize()
        loadCollectionVideos(col, append = false)
    }

    private fun exitCollectionDetail() {
        activeCollection = null
        collectionBackRow.visibility = View.GONE
        collectionVideosRecycler.visibility = View.GONE
        collectionsRecycler.visibility = View.VISIBLE
        emptyOrErrorTv.visibility = View.GONE
        progressBar.visibility = View.GONE
        updateAdaptiveSize()
        collectionsRecycler.post {
            collectionsRecycler.getChildAt(0)?.requestFocus() ?: tabCollections.requestFocus()
        }
    }

    private fun loadCollectionVideos(col: BiliExtApi.CollectionEntry, append: Boolean) {
        if (colVideosLoading) return
        colVideosLoading = true
        if (!append) {
            progressBar.visibility = View.VISIBLE
            emptyOrErrorTv.visibility = View.GONE
        }
        scope.launch {
            val res = biliExtApi.fetchCollectionVideos(targetMid, col.id, col.isSeason, colVideosPage, 20)
            colVideosLoading = false
            if (!isShowing || activeCollection?.id != col.id) return@launch
            progressBar.visibility = View.GONE
            if (!res.ok) {
                if (!append && collectionVideosAdapter.itemCount == 0) {
                    showEmpty(res.errorMessage.ifEmpty { "加载合集视频失败" })
                }
                return@launch
            }
            colVideosHasMore = res.hasMore
            val cards = res.entries.map { v ->
                MediaCardItem(
                    title = v.title,
                    coverUrl = v.cover,
                    upName = displayName,
                    playCountText = VideoGridAdapter.formatCount(v.viewCount),
                    durationText = VideoGridAdapter.formatDuration(v.durationSec),
                    bvid = v.bvid,
                    aid = v.aid,
                    cid = 0L
                )
            }
            collectionVideosAdapter.submitList(cards, append)
            if (!append && collectionVideosAdapter.itemCount == 0) {
                showEmpty("该合集暂无视频")
            } else if (!append) {
                collectionVideosRecycler.post {
                    collectionVideosRecycler.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus()
                        ?: collectionBackBtn.requestFocus()
                }
            }
        }
    }

    private fun openDynamicComments(entry: BiliExtApi.SpaceDynamicEntry) {
        if (entry.commentId > 0L) {
            DynamicCommentsDialog(context, biliExtApi, entry.commentId, entry.commentType).show()
            return
        }
        val dynVideo = entry.video ?: entry.origVideo
        val allImages = (entry.images + entry.origImages).distinct()
        when {
            dynVideo != null -> playDynamicVideo(entry, dynVideo)
            allImages.isNotEmpty() -> TvImageViewer.show(
                context = context,
                scope = scope,
                pictures = allImages,
                startIndex = 0,
                userAgent = networkManager.currentUA
            )
            else -> Toast.makeText(context, "该动态暂不支持查看评论", Toast.LENGTH_SHORT).show()
        }
    }

    private fun playDynamicVideo(entry: BiliExtApi.SpaceDynamicEntry, v: BiliExtApi.SpaceDynamicVideo) {
        val isForwardedVideo = (entry.video == null && entry.origVideo != null)
        val videoAuthor = if (isForwardedVideo) entry.origAuthorName.ifEmpty { displayName } else displayName
        dismiss()
        onSelectVideo(
            MediaCardItem(
                title = v.title,
                coverUrl = v.cover,
                upName = videoAuthor,
                playCountText = v.playText,
                danmakuText = v.danmakuText,
                durationText = v.durationText,
                bvid = v.bvid,
                aid = v.aid,
                cid = 0L
            )
        )
    }

    private fun toggleDynamicLike(entry: BiliExtApi.SpaceDynamicEntry, pos: Int) {
        if (!appState.isLogin || appState.userMid <= 0L) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        if (entry.id.isEmpty()) return
        val targetLike = !entry.isLiked
        scope.launch {
            val res = biliExtApi.toggleDynamicLike(entry.id, appState.userMid, targetLike)
            if (!isShowing) return@launch
            if (res.ok) {
                entry.isLiked = targetLike
                entry.likeCount = (entry.likeCount + if (targetLike) 1 else -1).coerceAtLeast(0)
                dynamicsAdapter.notifyItemChanged(pos)
                Toast.makeText(context, if (targetLike) "已点赞" else "已取消点赞", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private class DynamicAdapter(
        private val dp: Float,
        private val focusColor: Int,
        private val activeColor: Int,
        private val accentColor: Int,
        private val onOpenComments: (BiliExtApi.SpaceDynamicEntry) -> Unit,
        private val onPlayVideo: (BiliExtApi.SpaceDynamicEntry, BiliExtApi.SpaceDynamicVideo) -> Unit,
        private val onViewImages: (List<String>, Int) -> Unit,
        private val onLongClickDynamic: (BiliExtApi.SpaceDynamicEntry, Int) -> Unit
    ) : RecyclerView.Adapter<DynamicAdapter.VH>() {

        private val items = mutableListOf<BiliExtApi.SpaceDynamicEntry>()

        fun submit(newItems: List<BiliExtApi.SpaceDynamicEntry>, append: Boolean) {
            if (!append) {
                items.clear()
                items.addAll(newItems)
                notifyDataSetChanged()
            } else if (newItems.isNotEmpty()) {
                val start = items.size
                items.addAll(newItems)
                notifyItemRangeInserted(start, newItems.size)
            }
        }

        class VH(
            val card: LinearLayout,
            val metaTv: TextView,
            val bodyTv: TextView,
            val origTv: TextView,
            val videoBox: LinearLayout,
            val videoCover: ImageView,
            val videoTitle: TextView,
            val videoMeta: TextView,
            val imagesRow: LinearLayout,
            val statTv: TextView,
            val normalBg: GradientDrawable,
            val focusedBg: GradientDrawable
        ) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#1FFFFFFF"))
                cornerRadius = 10f * dp
            }
            val focusedBg = GradientDrawable().apply {
                setColor(Color.parseColor("#33FFFFFF"))
                cornerRadius = 10f * dp
                setStroke((2f * dp).toInt(), focusColor)
            }
            val card = LinearLayout(ctx).apply {
                id = View.generateViewId()
                orientation = LinearLayout.VERTICAL
                clipChildren = false
                clipToPadding = false
                isFocusable = true
                isClickable = true
                isLongClickable = true
                background = normalBg
                setPadding((14f * dp).toInt(), (12f * dp).toInt(), (14f * dp).toInt(), (12f * dp).toInt())
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (10f * dp).toInt() }
            }
            val metaTv = TextView(ctx).apply {
                textSize = 12f
                setTextColor(Color.parseColor("#99FFFFFF"))
            }
            val bodyTv = TextView(ctx).apply {
                textSize = 15f
                setTextColor(Color.WHITE)
                maxLines = 4
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, (4f * dp).toInt(), 0, (4f * dp).toInt())
            }
            val origTv = TextView(ctx).apply {
                textSize = 13f
                setTextColor(Color.parseColor("#CCFFFFFF"))
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#44000000"))
                    cornerRadius = 6f * dp
                }
                setPadding((10f * dp).toInt(), (6f * dp).toInt(), (10f * dp).toInt(), (6f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4f * dp).toInt(); bottomMargin = (4f * dp).toInt() }
                visibility = View.GONE
            }

            val videoNormalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#44000000"))
                cornerRadius = 8f * dp
            }
            val videoFocusBg = GradientDrawable().apply {
                setColor(Color.parseColor("#66000000"))
                cornerRadius = 8f * dp
                setStroke((2.5f * dp).toInt(), focusColor)
            }
            val videoBox = LinearLayout(ctx).apply {
                id = View.generateViewId()
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                background = videoNormalBg
                setPadding((8f * dp).toInt(), (8f * dp).toInt(), (12f * dp).toInt(), (8f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (6f * dp).toInt(); bottomMargin = (6f * dp).toInt() }
                visibility = View.GONE
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = if (hasFocus) videoFocusBg else videoNormalBg
                }
            }
            val coverW = (144f * dp).toInt()
            val coverH = (81f * dp).toInt()
            val videoCover = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) {
                        o.setRoundRect(0, 0, v.width, v.height, 6f * dp)
                    }
                }
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(coverW, coverH).apply {
                    marginEnd = (12f * dp).toInt()
                }
            }
            val videoCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val videoTitle = TextView(ctx).apply {
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
            }
            val videoMeta = TextView(ctx).apply {
                textSize = 12f
                setTextColor(activeColor)
                setPadding(0, (4f * dp).toInt(), 0, 0)
            }
            videoCol.addView(videoTitle)
            videoCol.addView(videoMeta)
            videoBox.addView(videoCover)
            videoBox.addView(videoCol)

            val imagesRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                clipChildren = false
                clipToPadding = false
                visibility = View.GONE
                val pad = (4f * dp).toInt()
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = (4f * dp).toInt(); bottomMargin = (4f * dp).toInt() }
            }

            val statTv = TextView(ctx).apply {
                textSize = 12f
                setTextColor(Color.parseColor("#88AABBCC"))
                setPadding(0, (4f * dp).toInt(), 0, 0)
            }

            card.addView(metaTv)
            card.addView(bodyTv)
            card.addView(origTv)
            card.addView(videoBox)
            card.addView(imagesRow)
            card.addView(statTv)

            return VH(card, metaTv, bodyTv, origTv, videoBox, videoCover, videoTitle, videoMeta, imagesRow, statTv, normalBg, focusedBg)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.metaTv.text = listOf(item.pubTime, item.pubAction).filter { it.isNotEmpty() }.joinToString(" · ")
            if (item.text.isNotEmpty()) {
                holder.bodyTv.text = item.text
                holder.bodyTv.visibility = View.VISIBLE
            } else {
                holder.bodyTv.visibility = View.GONE
            }
            if (item.origSummary.isNotEmpty()) {
                holder.origTv.text = item.origSummary
                holder.origTv.visibility = View.VISIBLE
            } else {
                holder.origTv.visibility = View.GONE
            }

            val mediaFocusables = mutableListOf<View>()
            val v = item.video ?: item.origVideo
            val isForwardedVid = (item.video == null && item.origVideo != null)
            if (v != null) {
                holder.videoBox.visibility = View.VISIBLE
                holder.videoTitle.text = if (isForwardedVid && item.origAuthorName.isNotEmpty()) {
                    "[转发 · @${item.origAuthorName}] ${v.title}"
                } else {
                    v.title
                }
                val parts = mutableListOf<String>()
                if (v.playText.isNotEmpty()) parts.add("播放 ${v.playText}")
                if (v.danmakuText.isNotEmpty()) parts.add("弹幕 ${v.danmakuText}")
                if (v.durationText.isNotEmpty()) parts.add(v.durationText)
                parts.add("点击播放 ›")
                holder.videoMeta.text = parts.joinToString(" · ")
                Glide.with(holder.videoCover.context)
                    .load(ImageUrlUtils.normalizeHttps(v.cover))
                    .placeholder(R.drawable.video_placeholder_bg)
                    .centerCrop()
                    .into(holder.videoCover)
                holder.videoBox.setOnClickListener {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        val cur = items[pos]
                        (cur.video ?: cur.origVideo)?.let { vid -> onPlayVideo(cur, vid) }
                    }
                }
                mediaFocusables.add(holder.videoBox)
            } else {
                holder.videoBox.visibility = View.GONE
                holder.videoBox.setOnClickListener(null)
            }

            val allImages = (item.images + item.origImages).distinct()
            holder.imagesRow.removeAllViews()
            if (allImages.isNotEmpty()) {
                holder.imagesRow.visibility = View.VISIBLE
                val thumbW = (130f * dp).toInt()
                val thumbH = (84f * dp).toInt()
                val borderPad = (3f * dp).toInt()
                val innerCorner = 6f * dp
                allImages.take(4).forEachIndexed { picIdx, url ->
                    val imgNormalBg = GradientDrawable().apply {
                        setColor(Color.TRANSPARENT)
                        cornerRadius = 9f * dp
                        setStroke((1f * dp).toInt(), Color.parseColor("#33FFFFFF"))
                    }
                    val imgFocusBg = GradientDrawable().apply {
                        setColor(focusColor)
                        cornerRadius = 9f * dp
                        setStroke((2f * dp).toInt(), focusColor)
                    }
                    val frame = FrameLayout(holder.imagesRow.context).apply {
                        id = View.generateViewId()
                        isFocusable = true
                        isClickable = true
                        setPadding(borderPad, borderPad, borderPad, borderPad)
                        background = imgNormalBg
                        layoutParams = LinearLayout.LayoutParams(thumbW + borderPad * 2, thumbH + borderPad * 2).apply {
                            marginEnd = (8f * dp).toInt()
                        }
                        setOnFocusChangeListener { view, hasFocus ->
                            view.background = if (hasFocus) imgFocusBg else imgNormalBg
                            val s = if (hasFocus) 1.05f else 1.0f
                            view.animate().scaleX(s).scaleY(s).setDuration(100L).start()
                        }
                        setOnClickListener { onViewImages(allImages, picIdx) }
                    }
                    val iv = ImageView(holder.imagesRow.context).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        outlineProvider = object : ViewOutlineProvider() {
                            override fun getOutline(view: View, o: Outline) {
                                o.setRoundRect(0, 0, view.width, view.height, innerCorner)
                            }
                        }
                        clipToOutline = true
                        layoutParams = FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT
                        )
                    }
                    Glide.with(iv.context)
                        .load(ImageUrlUtils.normalizeHttps(url))
                        .placeholder(R.drawable.video_placeholder_bg)
                        .override(thumbW, thumbH)
                        .centerCrop()
                        .into(iv)
                    frame.addView(iv)
                    holder.imagesRow.addView(frame)
                    mediaFocusables.add(frame)
                }
                if (allImages.size > 4) {
                    holder.imagesRow.addView(TextView(holder.imagesRow.context).apply {
                        text = "+${allImages.size - 4}张"
                        textSize = 13f
                        setTypeface(null, Typeface.BOLD)
                        setTextColor(Color.parseColor("#CCFFFFFF"))
                        gravity = Gravity.CENTER
                        setPadding((8f * dp).toInt(), 0, (4f * dp).toInt(), 0)
                    })
                }
            } else {
                holder.imagesRow.visibility = View.GONE
            }

            if (mediaFocusables.isNotEmpty()) {
                holder.card.nextFocusRightId = mediaFocusables.first().id
                holder.card.nextFocusLeftId = mediaFocusables.last().id
                mediaFocusables.forEachIndexed { idx, mView ->
                    mView.nextFocusLeftId = if (idx == 0) holder.card.id else mediaFocusables[idx - 1].id
                    mView.nextFocusRightId = if (idx < mediaFocusables.lastIndex) mediaFocusables[idx + 1].id else holder.card.id
                }
            } else {
                holder.card.nextFocusRightId = holder.card.id
                holder.card.nextFocusLeftId = holder.card.id
            }

            val likeLabel = if (item.isLiked) "👍 ${item.likeCount} (已赞)" else "👍 ${item.likeCount}"
            val mediaHint = when {
                v != null && allImages.isNotEmpty() -> "左右键: 选视频/图"
                v != null -> "左右键: 选视频"
                allImages.isNotEmpty() -> "左右键: 选图"
                else -> ""
            }
            val clickHint = if (item.commentId > 0L) "确定: 评论" else ""
            val longHint = if (item.isLiked) "长按取消赞" else "长按点赞"
            holder.statTv.text = listOf(
                likeLabel,
                "💬 ${item.commentCount}",
                "↗ ${item.forwardCount}",
                clickHint,
                mediaHint,
                longHint
            ).filter { it.isNotEmpty() }.joinToString("   ·   ")
            holder.statTv.setTextColor(if (item.isLiked) accentColor else Color.parseColor("#88AABBCC"))
            holder.card.background = if (holder.card.hasFocus()) holder.focusedBg else holder.normalBg
            holder.card.setOnFocusChangeListener { view, hasFocus ->
                view.background = if (hasFocus) holder.focusedBg else holder.normalBg
            }
            holder.card.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onOpenComments(items[pos])
                }
            }
            holder.card.setOnLongClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) {
                    onLongClickDynamic(items[pos], pos)
                }
                true
            }
        }

        override fun getItemCount(): Int = items.size
    }

    private class CollectionAdapter(
        private val dp: Float,
        private val focusColor: Int,
        private val activeColor: Int,
        private val onClick: (BiliExtApi.CollectionEntry) -> Unit
    ) : RecyclerView.Adapter<CollectionAdapter.VH>() {

        private val items = mutableListOf<BiliExtApi.CollectionEntry>()

        fun submit(newItems: List<BiliExtApi.CollectionEntry>, append: Boolean) {
            if (!append) {
                items.clear()
                items.addAll(newItems)
                notifyDataSetChanged()
            } else if (newItems.isNotEmpty()) {
                val start = items.size
                items.addAll(newItems)
                notifyItemRangeInserted(start, newItems.size)
            }
        }

        class VH(
            val card: LinearLayout,
            val cover: ImageView,
            val badge: TextView,
            val title: TextView,
            val meta: TextView,
            val normalBg: GradientDrawable,
            val focusedBg: GradientDrawable
        ) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = parent.context
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#1FFFFFFF"))
                cornerRadius = 10f * dp
            }
            val focusedBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 10f * dp
            }
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                isFocusable = true
                isClickable = true
                background = normalBg
                setPadding((10f * dp).toInt(), (10f * dp).toInt(), (12f * dp).toInt(), (10f * dp).toInt())
                layoutParams = RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    RecyclerView.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (10f * dp).toInt()
                    bottomMargin = (10f * dp).toInt()
                }
            }
            val coverW = (136f * dp).toInt()
            val coverH = (78f * dp).toInt()
            val coverIv = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(v: View, o: Outline) {
                        o.setRoundRect(0, 0, v.width, v.height, 6f * dp)
                    }
                }
                clipToOutline = true
                layoutParams = LinearLayout.LayoutParams(coverW, coverH).apply {
                    marginEnd = (12f * dp).toInt()
                }
            }
            val col = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val badgeTv = TextView(ctx).apply {
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                background = GradientDrawable().apply {
                    setColor(activeColor)
                    cornerRadius = 4f * dp
                }
                setPadding((6f * dp).toInt(), (2f * dp).toInt(), (6f * dp).toInt(), (2f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val titleTv = TextView(ctx).apply {
                textSize = 15f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, (4f * dp).toInt(), 0, (2f * dp).toInt())
            }
            val metaTv = TextView(ctx).apply {
                textSize = 12f
                setTextColor(Color.parseColor("#CCFFFFFF"))
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            col.addView(badgeTv)
            col.addView(titleTv)
            col.addView(metaTv)
            card.addView(coverIv)
            card.addView(col)
            return VH(card, coverIv, badgeTv, titleTv, metaTv, normalBg, focusedBg)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.badge.text = if (item.isSeason) "合集" else "系列"
            holder.title.text = item.title
            holder.meta.text = if (item.description.isNotEmpty()) {
                "共 ${item.total} 个视频 · ${item.description}"
            } else {
                "共 ${item.total} 个视频"
            }
            val url = ImageUrlUtils.normalizeHttps(item.cover)
            if (url.isNotEmpty()) {
                Glide.with(holder.cover.context)
                    .load(url)
                    .placeholder(R.drawable.video_placeholder_bg)
                    .centerCrop()
                    .into(holder.cover)
            } else {
                holder.cover.setImageResource(R.drawable.video_placeholder_bg)
            }
            holder.card.background = if (holder.card.hasFocus()) holder.focusedBg else holder.normalBg
            holder.card.setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) holder.focusedBg else holder.normalBg
            }
            holder.card.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
