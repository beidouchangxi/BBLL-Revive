package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.widget.TextViewCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.adapter.MediaCardItem
import tv.bbll.revive.ui.dialog.profile.ProfileCollectionsTabController
import tv.bbll.revive.ui.dialog.profile.ProfileDynamicsTabController
import tv.bbll.revive.ui.dialog.profile.ProfileFocusCoordinator
import tv.bbll.revive.ui.dialog.profile.ProfileHeaderController
import tv.bbll.revive.ui.dialog.profile.ProfileQuickJumpRail
import tv.bbll.revive.ui.dialog.profile.ProfileVideosTabController
import tv.bbll.revive.ui.dialog.profile.VideoDateFilterDialog
import tv.bbll.revive.ui.view.GridFocusRecyclerView
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.UiDebugTracer
import tv.bbll.revive.util.VideoDateFilter
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Unified TV profile dialog merging the signed-in user card and UP host space card.
 * Coordinates header, tab bar, adaptive window sizing, quick-jump rail, and the three tab controllers:
 * [ProfileVideosTabController], [ProfileDynamicsTabController], and [ProfileCollectionsTabController].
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
    private val currentPubDateSec: Long = 0L,
    private val onSelectVideo: (MediaCardItem) -> Unit,
    private val onOpenFollowing: (() -> Unit)? = null,
    private val onOpenFollowers: (() -> Unit)? = null,
    private val onSwitchAccount: (() -> Unit)? = null,
    private val onSignedOut: (() -> Unit)? = null,
    private val onFollowChanged: ((Boolean) -> Unit)? = null,
    private val defaultToDynamics: Boolean = false
) : Dialog(context) {

    private enum class Tab { VIDEOS, DYNAMICS, COLLECTIONS }
    private enum class SizeMode { COMPACT, MEDIUM, EXPANDED }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var activeTab: Tab = if (defaultToDynamics) Tab.DYNAMICS else Tab.VIDEOS
    private var currentSizeMode: SizeMode? = null

    private lateinit var headerController: ProfileHeaderController
    private lateinit var quickJumpRail: ProfileQuickJumpRail
    private lateinit var focusCoordinator: ProfileFocusCoordinator
    private lateinit var videosTab: ProfileVideosTabController
    private lateinit var dynamicsTab: ProfileDynamicsTabController
    private lateinit var collectionsTab: ProfileCollectionsTabController

    private lateinit var tabVideos: TextView
    private lateinit var tabDynamics: TextView
    private lateinit var tabCollections: TextView
    private lateinit var btnTimeFilter: TextView

    private lateinit var rootPanel: LinearLayout
    private lateinit var contentRow: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var emptyOrErrorTv: TextView

    private val displayName: String
        get() = if (::headerController.isInitialized) headerController.displayName else initialName

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        focusCoordinator = ProfileFocusCoordinator(
            isHostShowing = { isShowing },
            activeRecyclerProvider = { currentActiveRecyclerView() },
            quickJumpRailProvider = { if (::quickJumpRail.isInitialized) quickJumpRail else null },
            onReleaseFocusToTop = { releaseListFocusToTop() },
            onInterceptTopEdgeUp = {
                activeTab == Tab.VIDEOS && ::videosTab.isInitialized && videosTab.handleTopEdgeUp()
            },
            onTriggerLoadMore = { triggerLoadMoreForActiveTab() },
            onTriggerLoadNewer = {
                if (activeTab == Tab.VIDEOS && ::videosTab.isInitialized) {
                    videosTab.maybeLoadNewer()
                }
            },
            onUpdateQuickJumpRail = { updateQuickJumpRail() },
            onUserDpadInteraction = {
                if (activeTab == Tab.VIDEOS && ::videosTab.isInitialized) {
                    videosTab.onUserDpadInteraction()
                }
            }
        )

        headerController = ProfileHeaderController(
            context = context,
            scope = scope,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = targetMid,
            initialName = initialName,
            initialFace = initialFace,
            isSelf = isSelf,
            isHostShowing = { isShowing },
            onDismissDialog = { dismiss() },
            onOpenFollowing = onOpenFollowing,
            onOpenFollowers = onOpenFollowers,
            onSwitchAccount = onSwitchAccount,
            onSignedOut = onSignedOut,
            onFollowChanged = onFollowChanged,
            onSignFocusabilityChanged = { updateHeaderFocusLinks() }
        )

        val root = TvDialogs.createPanel(
            context = context,
            cornerRadiusDp = 16f,
            padHDp = 24f,
            padVDp = 18f
        )
        rootPanel = root

        root.addView(headerController.rootView)
        root.addView(View(context).apply {
            setBackgroundColor(ThemePalette.dividerSubtleColor)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                context.dp(1f).coerceAtLeast(1)
            ).apply {
                topMargin = context.dp(12f)
                bottomMargin = context.dp(10f)
            }
        })

        root.addView(buildTabBar(focusColor, activeColor))
        root.addView(buildContentArea(focusColor, activeColor))
        focusCoordinator.attachGlobalFocusGuard(root)
        UiDebugTracer.attachFocusTracer("ProfileDialog", root)
        AppLog.i("Nav", "openProfileDialog isSelf=$isSelf tab=${activeTab.name}")

        setContentView(root)
        videosTab.recyclerView.visibility = if (activeTab == Tab.VIDEOS) View.VISIBLE else View.GONE
        dynamicsTab.recyclerView.visibility = if (activeTab == Tab.DYNAMICS) View.VISIBLE else View.GONE
        collectionsTab.container.visibility = if (activeTab == Tab.COLLECTIONS) View.VISIBLE else View.GONE
        updateTabStyles(focusColor, activeColor)

        headerController.loadProfileInfo()
        if (activeTab == Tab.DYNAMICS) {
            dynamicsTab.load(append = false)
        } else {
            videosTab.load(append = false)
        }

        if (isSelf) {
            (headerController.btnFollowing ?: tabVideos).requestFocus()
        } else if (activeTab == Tab.DYNAMICS) {
            tabDynamics.requestFocus()
        } else {
            tabVideos.requestFocus()
        }
    }

    override fun onStart() {
        super.onStart()
        updateAdaptiveSize(force = true)
    }

    override fun onStop() {
        scope.cancel()
        super.onStop()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        UiDebugTracer.logKeyEvent("ProfileDialog", event, currentFocus)
        if (::focusCoordinator.isInitialized && focusCoordinator.handleDispatchKeyEvent(event, currentFocus)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && activeTab == Tab.COLLECTIONS && collectionsTab.handleBackKey()) {
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun computeDesiredSizeMode(): SizeMode {
        if (!isSelf) return SizeMode.EXPANDED
        return when (activeTab) {
            Tab.VIDEOS -> when {
                !videosTab.loadedOnce || videosTab.isLoadingOrAutoLocating -> currentSizeMode ?: SizeMode.COMPACT
                videosTab.itemCount == 0 -> SizeMode.COMPACT
                videosTab.itemCount <= 3 -> SizeMode.MEDIUM
                else -> SizeMode.EXPANDED
            }
            Tab.DYNAMICS -> when {
                !dynamicsTab.loadedOnce -> currentSizeMode ?: SizeMode.COMPACT
                dynamicsTab.itemCount == 0 -> SizeMode.COMPACT
                dynamicsTab.itemCount == 1 -> SizeMode.MEDIUM
                else -> SizeMode.EXPANDED
            }
            Tab.COLLECTIONS -> when {
                collectionsTab.isInDetail -> SizeMode.EXPANDED
                !collectionsTab.loadedOnce -> currentSizeMode ?: SizeMode.COMPACT
                collectionsTab.collectionsCount == 0 -> SizeMode.COMPACT
                collectionsTab.collectionsCount <= 2 -> SizeMode.MEDIUM
                else -> SizeMode.EXPANDED
            }
        }
    }

    private fun updateAdaptiveSize(force: Boolean = false) {
        if (!::contentRow.isInitialized || !::rootPanel.isInitialized) return
        updateQuickJumpRail()
        val mode = computeDesiredSizeMode()
        if (!force && mode == currentSizeMode) return
        currentSizeMode = mode

        val dm = context.resources.displayMetrics
        val maxDialogW = (dm.widthPixels * 0.92f).toInt()
        val lp = contentRow.layoutParams as LinearLayout.LayoutParams
        val rootLp = rootPanel.layoutParams
        val (targetW, targetH) = when (mode) {
            SizeMode.COMPACT -> {
                rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                lp.height = context.dp(108f)
                lp.weight = 0f
                val compactW = if (isSelf) {
                    (dm.widthPixels * 0.76f).toInt().coerceAtLeast(context.dp(720f))
                } else {
                    (dm.widthPixels * 0.60f).toInt().coerceAtLeast(context.dp(620f))
                }
                compactW.coerceAtMost(maxDialogW) to ViewGroup.LayoutParams.WRAP_CONTENT
            }
            SizeMode.MEDIUM -> {
                rootLp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                lp.height = context.dp(232f)
                lp.weight = 0f
                (dm.widthPixels * 0.76f).toInt()
                    .coerceAtLeast(context.dp(720f))
                    .coerceAtMost(maxDialogW) to ViewGroup.LayoutParams.WRAP_CONTENT
            }
            SizeMode.EXPANDED -> {
                rootLp.height = ViewGroup.LayoutParams.MATCH_PARENT
                lp.height = 0
                lp.weight = 1f
                (dm.widthPixels * 0.88f).toInt()
                    .coerceAtLeast(context.dp(760f))
                    .coerceAtMost(maxDialogW) to
                    (dm.heightPixels * 0.88f).toInt().coerceAtLeast(context.dp(480f))
            }
        }
        rootPanel.layoutParams = rootLp
        contentRow.layoutParams = lp
        window?.setLayout(targetW, targetH)
    }

    private fun releaseListFocusToTop() {
        val target: View = when (activeTab) {
            Tab.VIDEOS -> tabVideos
            Tab.DYNAMICS -> tabDynamics
            Tab.COLLECTIONS -> if (collectionsTab.isInDetail) collectionsTab.backButton else tabCollections
        }
        target.requestFocus()
    }

    private fun triggerLoadMoreForActiveTab() {
        when (activeTab) {
            Tab.VIDEOS -> videosTab.maybeLoadMore()
            Tab.DYNAMICS -> dynamicsTab.maybeLoadMore()
            Tab.COLLECTIONS -> collectionsTab.maybeLoadMore()
        }
    }

    private fun buildTabBar(focusColor: Int, activeColor: Int): View {
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = context.dp(10f) }
        }

        fun makeTab(label: String, tab: Tab): TextView = TextView(context).apply {
            id = View.generateViewId()
            text = label
            textSize = 15f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            isFocusable = true
            isClickable = true
            setPadding(context.dp(18f), context.dp(7f), context.dp(18f), context.dp(7f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(10f) }
            setOnFocusChangeListener { _, _ -> updateTabStyles(focusColor, activeColor) }
            setOnClickListener { switchTab(tab, focusColor, activeColor) }
        }

        tabVideos = makeTab("投稿", Tab.VIDEOS)
        tabDynamics = makeTab("动态", Tab.DYNAMICS)
        tabCollections = makeTab("合集与系列", Tab.COLLECTIONS)

        btnTimeFilter = TextView(context).apply {
            id = View.generateViewId()
            text = VideoDateFilter.rangeButtonLabel(null, null)
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(context.dp(14f), context.dp(7f), context.dp(12f), context.dp(7f))
            compoundDrawablePadding = context.dp(4f)
            setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_chevron_down_small, 0)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnFocusChangeListener { _, _ -> updateTabStyles(focusColor, activeColor) }
            setOnClickListener {
                VideoDateFilterDialog.show(
                    context = context,
                    timestamps = videosTab.allLoadedVideos.map { it.pubTimestampSec },
                    videosHasMore = videosTab.hasMore,
                    initialStart = videosTab.filterStart,
                    initialEnd = videosTab.filterEnd
                ) { start, end ->
                    videosTab.applyDateRange(start, end)
                }
            }
        }

        val spacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        }

        tabVideos.nextFocusLeftId = tabVideos.id
        tabVideos.nextFocusRightId = tabDynamics.id
        tabDynamics.nextFocusLeftId = tabVideos.id
        tabDynamics.nextFocusRightId = tabCollections.id
        tabCollections.nextFocusLeftId = tabDynamics.id

        btnTimeFilter.nextFocusLeftId = tabCollections.id
        btnTimeFilter.nextFocusRightId = btnTimeFilter.id
        btnTimeFilter.nextFocusUpId = headerController.topFocusTargetId(btnTimeFilter.id)

        row.addView(tabVideos)
        row.addView(tabDynamics)
        row.addView(tabCollections)
        row.addView(spacer)
        row.addView(btnTimeFilter)
        return row
    }

    private fun updateTabStyles(focusColor: Int, activeColor: Int) {
        val radius = context.dpF(14f)
        fun style(tv: TextView, selected: Boolean) {
            val bgColor = when {
                tv.hasFocus() -> focusColor
                selected -> activeColor
                else -> ThemePalette.surfaceButtonMutedColor
            }
            tv.background = ThemePalette.roundedDrawable(bgColor, radius)
            val textColor = if (tv.hasFocus() || selected) Color.WHITE else ThemePalette.textSecondaryColor
            tv.setTextColor(textColor)
            TextViewCompat.setCompoundDrawableTintList(tv, ColorStateList.valueOf(textColor))
        }
        style(tabVideos, activeTab == Tab.VIDEOS)
        style(tabDynamics, activeTab == Tab.DYNAMICS)
        style(tabCollections, activeTab == Tab.COLLECTIONS)
        if (::btnTimeFilter.isInitialized) {
            val showFilter = activeTab == Tab.VIDEOS
            btnTimeFilter.visibility = if (showFilter) View.VISIBLE else View.GONE
            tabCollections.nextFocusRightId = if (showFilter) btnTimeFilter.id else tabCollections.id
            if (showFilter && ::videosTab.isInitialized) {
                btnTimeFilter.text = VideoDateFilter.rangeButtonLabel(videosTab.filterStart, videosTab.filterEnd)
                style(btnTimeFilter, videosTab.filterStart != null || videosTab.filterEnd != null)
            }
            if (::quickJumpRail.isInitialized) {
                val topTarget = if (showFilter) btnTimeFilter.id else headerController.topFocusTargetId(tabCollections.id)
                quickJumpRail.updateTopFocusTarget(topTarget)
            }
        }
        updateHeaderFocusLinks()
    }

    private fun updateHeaderFocusLinks() {
        if (!::headerController.isInitialized || !::tabVideos.isInitialized) return
        val upTarget = if (headerController.isSignFocusable) {
            headerController.signViewId
        } else {
            headerController.topFocusTargetId(tabVideos.id)
        }
        tabVideos.nextFocusUpId = upTarget
        tabDynamics.nextFocusUpId = upTarget
        tabCollections.nextFocusUpId = upTarget
        val activeTabView = when (activeTab) {
            Tab.VIDEOS -> tabVideos
            Tab.DYNAMICS -> tabDynamics
            Tab.COLLECTIONS -> tabCollections
        }
        headerController.setSignNextFocusDownId(activeTabView.id)
    }

    private fun buildContentArea(focusColor: Int, activeColor: Int): View {
        contentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        val area = FrameLayout(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                0,
                LinearLayout.LayoutParams.MATCH_PARENT,
                1f
            )
        }

        val selectVideoAndDismiss: (MediaCardItem) -> Unit = { item ->
            dismiss()
            onSelectVideo(item)
        }

        videosTab = ProfileVideosTabController(
            context = context,
            scope = scope,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            focusCoordinator = focusCoordinator,
            targetMid = targetMid,
            isSelf = isSelf,
            currentBvid = currentBvid,
            currentAid = currentAid,
            currentPubDateSec = currentPubDateSec,
            displayNameProvider = { displayName },
            isHostShowing = { isShowing },
            isTabActive = { activeTab == Tab.VIDEOS },
            onShowLoading = { show -> progressBar.visibility = if (show) View.VISIBLE else View.GONE },
            onHideEmpty = { emptyOrErrorTv.visibility = View.GONE },
            onShowEmpty = { msg -> showEmpty(msg) },
            onUpdateAdaptiveSize = { updateAdaptiveSize() },
            onUpdateTabStyles = { updateTabStyles(focusColor, activeColor) },
            onSelectVideo = selectVideoAndDismiss
        )
        area.addView(videosTab.recyclerView)

        dynamicsTab = ProfileDynamicsTabController(
            context = context,
            scope = scope,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            focusCoordinator = focusCoordinator,
            targetMid = targetMid,
            displayNameProvider = { displayName },
            isHostShowing = { isShowing },
            isTabActive = { activeTab == Tab.DYNAMICS },
            onShowLoading = { show -> progressBar.visibility = if (show) View.VISIBLE else View.GONE },
            onHideEmpty = { emptyOrErrorTv.visibility = View.GONE },
            onShowEmpty = { msg -> showEmpty(msg) },
            onUpdateAdaptiveSize = { updateAdaptiveSize() },
            onSelectVideo = selectVideoAndDismiss
        )
        area.addView(dynamicsTab.recyclerView)

        collectionsTab = ProfileCollectionsTabController(
            context = context,
            scope = scope,
            biliExtApi = biliExtApi,
            focusCoordinator = focusCoordinator,
            targetMid = targetMid,
            displayNameProvider = { displayName },
            isHostShowing = { isShowing },
            isTabActive = { activeTab == Tab.COLLECTIONS },
            onShowLoading = { show -> progressBar.visibility = if (show) View.VISIBLE else View.GONE },
            onHideEmpty = { emptyOrErrorTv.visibility = View.GONE },
            onShowEmpty = { msg -> showEmpty(msg) },
            onUpdateAdaptiveSize = { updateAdaptiveSize() },
            onFallbackFocusTab = { tabCollections.requestFocus() },
            onSelectVideo = selectVideoAndDismiss
        )
        area.addView(collectionsTab.container)

        progressBar = ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(ThemePalette.spinnerTintColor(context))
            layoutParams = FrameLayout.LayoutParams(context.dp(44f), context.dp(44f), Gravity.CENTER)
        }
        area.addView(progressBar)

        emptyOrErrorTv = TextView(context).apply {
            textSize = 15f
            setTextColor(ThemePalette.textEmptyColor)
            gravity = Gravity.CENTER
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }
        area.addView(emptyOrErrorTv)
        contentRow.addView(area)

        quickJumpRail = ProfileQuickJumpRail(
            context = context,
            topUpTargetId = headerController.topFocusTargetId(tabCollections.id),
            onJumpHeader = {
                focusCoordinator.lastFocusedInActiveList = false
                releaseListFocusToTop()
            },
            onJumpTop = {
                if (activeTab == Tab.VIDEOS && videosTab.hasMoreNewer) {
                    videosTab.jumpToLatestPage()
                } else {
                    focusCoordinator.jumpActiveListToEdge(toBottom = false)
                }
            },
            onJumpBottom = { focusCoordinator.jumpActiveListToEdge(toBottom = true) }
        )
        contentRow.addView(quickJumpRail.rootView)
        return contentRow
    }

    private fun updateQuickJumpRail() {
        if (!::quickJumpRail.isInitialized) return
        when (activeTab) {
            Tab.VIDEOS -> quickJumpRail.update(
                currentAdapterPos = focusCoordinator.lastListAdapterPos,
                count = videosTab.itemCount,
                hasMore = videosTab.hasMore,
                baseOffset = videosTab.loadedBaseOffset,
                totalCount = if (videosTab.filterStart == null && videosTab.filterEnd == null) {
                    videosTab.totalVideosCount
                } else {
                    0
                }
            )
            Tab.DYNAMICS -> quickJumpRail.update(
                focusCoordinator.lastListAdapterPos,
                dynamicsTab.itemCount,
                dynamicsTab.hasMore
            )
            Tab.COLLECTIONS -> {
                val (count, hasMore) = collectionsTab.activeItemCountAndHasMore
                quickJumpRail.update(focusCoordinator.lastListAdapterPos, count, hasMore)
            }
        }
    }

    private fun currentActiveRecyclerView(): GridFocusRecyclerView? {
        if (!::videosTab.isInitialized) return null
        return when (activeTab) {
            Tab.VIDEOS -> videosTab.recyclerView
            Tab.DYNAMICS -> dynamicsTab.recyclerView
            Tab.COLLECTIONS -> collectionsTab.activeRecyclerView
        }
    }

    private fun switchTab(tab: Tab, focusColor: Int, activeColor: Int) {
        if (activeTab == tab) return
        activeTab = tab
        focusCoordinator.resetForTabSwitch()
        updateTabStyles(focusColor, activeColor)

        videosTab.recyclerView.visibility = if (tab == Tab.VIDEOS) View.VISIBLE else View.GONE
        dynamicsTab.recyclerView.visibility = if (tab == Tab.DYNAMICS) View.VISIBLE else View.GONE
        collectionsTab.container.visibility = if (tab == Tab.COLLECTIONS) View.VISIBLE else View.GONE
        emptyOrErrorTv.visibility = View.GONE
        progressBar.visibility = View.GONE

        when (tab) {
            Tab.VIDEOS -> videosTab.onTabSelected()
            Tab.DYNAMICS -> dynamicsTab.onTabSelected()
            Tab.COLLECTIONS -> collectionsTab.onTabSelected()
        }
        updateAdaptiveSize()
    }

    private fun showEmpty(msg: String) {
        progressBar.visibility = View.GONE
        emptyOrErrorTv.text = msg
        emptyOrErrorTv.visibility = View.VISIBLE
    }
}
