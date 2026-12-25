package tv.bbll.revive.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.data.account.AccountManager
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.cast.CastDebugLog
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.cast.CastPlayRequest
import tv.bbll.revive.cast.CastPlaybackState
import tv.bbll.revive.cast.CastPlayerBridge
import tv.bbll.revive.model.user.UserDetailInfoModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.GetBiliTicketWrapper
import tv.bbll.revive.ui.dialog.AccountSwitchDialog
import tv.bbll.revive.ui.dialog.FollowersDialog
import tv.bbll.revive.ui.dialog.UserProfileDialog
import tv.bbll.revive.ui.fragment.CategoryFragment
import tv.bbll.revive.ui.fragment.DynamicFragment
import tv.bbll.revive.ui.fragment.AllSeriesFragment
import tv.bbll.revive.ui.fragment.HomeFragment
import tv.bbll.revive.ui.fragment.LiveFragment
import tv.bbll.revive.ui.fragment.MeFragment
import tv.bbll.revive.ui.fragment.SearchFragment
import tv.bbll.revive.ui.fragment.SettingsFragment
import tv.bbll.revive.ui.fragment.SignInFragment
import tv.bbll.revive.ui.fragment.UpSpaceFragment
import tv.bbll.revive.ui.fragment.VideoDetailFragment
import tv.bbll.revive.ui.fragment.VideoFeedFragment
import tv.bbll.revive.ui.player.VideoPlayerFragment
import tv.bbll.revive.ui.view.TabBarView
import tv.bbll.revive.update.AppUpdater
import tv.bbll.revive.util.PrefUtil
import org.koin.android.ext.android.inject
import java.lang.ref.WeakReference

class MainActivity : AppCompatActivity(), CastPlayerBridge {

    private val networkManager: NetworkManager by inject()
    private val biliExtApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val appPrefs: AppPreferences by inject()
    private val castManager: CastManager by inject()
    private val accountManager by lazy { AccountManager(this) }

    private lateinit var tabBarView: TabBarView
    private lateinit var divideView: View
    private lateinit var mainBackgroundImage: View
    private lateinit var rootLayout: View
    private var lastBackPressMs = 0L
    private var pendingTabAfterLogin: TabBarView.Tab? = null
    private var activeTab: TabBarView.Tab? = null
    private var pendingRestoreAccount: AccountManager.SavedAccount? = null

    private var appliedTheme: String = ""
    private var lastFocusedBeforeOverlay: WeakReference<View>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        appliedTheme = appPrefs.appTheme
        setTheme(
            when (appliedTheme) {
                "黑色" -> R.style.Theme_Blbl_Dark
                "灰色" -> R.style.Theme_Blbl_Gray
                else -> R.style.Theme_Blbl_Pink
            }
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tabBarView = findViewById(R.id.myTabView)
        divideView = findViewById(R.id.divide)
        mainBackgroundImage = findViewById(R.id.mainBackgroundImage)
        rootLayout = mainBackgroundImage.parent as View
        applyTheme()
        applyFullScreenMode()

        tabBarView.updateAvatar(appState.avatar)
        tabBarView.onTabSelected = { tab -> handleTabSelection(tab) }

        supportFragmentManager.addOnBackStackChangedListener {
            val inPlayer = currentPlayerFragment() != null
            rootLayout.visibility = if (inPlayer) View.GONE else View.VISIBLE
            if (!inPlayer && supportFragmentManager.backStackEntryCount == 0) {
                val target = lastFocusedBeforeOverlay?.get()
                lastFocusedBeforeOverlay = null
                if (target != null && target.isAttachedToWindow && target.isFocusable) {
                    rootLayout.post {
                        if (supportFragmentManager.backStackEntryCount == 0 && target.isAttachedToWindow && target.isShown) {
                            target.requestFocus()
                        }
                    }
                }
            }
        }

        if (savedInstanceState == null) {
            openConfiguredStartPage()
        }

        lifecycleScope.launch(Dispatchers.IO) {
            appPrefs.enforceCacheLimit(cacheDir)
        }
        initSession()
        castManager.attachBridge(this)
        castManager.startIfEnabled()
        if (savedInstanceState == null && appPrefs.autoCheckUpdate) {
            lifecycleScope.launch {
                kotlinx.coroutines.delay(1500L)
                if (!isFinishing && !isDestroyed) {
                    AppUpdater(networkManager.httpClient).checkForUpdate(
                        context = this@MainActivity,
                        scope = lifecycleScope,
                        isHostAlive = { !isFinishing && !isDestroyed },
                        silent = true
                    )
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        castManager.detachBridge(this)
        castManager.stop()
    }

    fun applyTheme() {
        val current = appPrefs.appTheme
        if (current != appliedTheme) {
            recreate()
            return
        }
        when (current) {
            "黑色" -> {
                mainBackgroundImage.visibility = View.GONE
                rootLayout.setBackgroundColor(android.graphics.Color.BLACK)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
            }
            "灰色" -> {
                val gray = android.graphics.Color.parseColor(tv.bbll.revive.util.ThemePalette.GRAY_BG_HEX)
                mainBackgroundImage.visibility = View.GONE
                rootLayout.setBackgroundColor(gray)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(gray))
            }
            else -> {
                mainBackgroundImage.visibility = View.VISIBLE
                rootLayout.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            }
        }
    }

    fun applyFullScreenMode() {
        val enabled = appPrefs.fullScreenMode
        WindowCompat.setDecorFitsSystemWindows(window, !enabled)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun openConfiguredStartPage() {
        val hasCachedUser = appState.userMid > 0L
        when (appPrefs.startPage) {
            "热门" -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(1))
            }
            "番剧" -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(2))
            }
            "影视" -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(3))
            }
            "分区" -> {
                activeTab = TabBarView.Tab.CATEGORY
                tabBarView.selectTab(TabBarView.Tab.CATEGORY)
                showMainFragment(CategoryFragment())
            }
            "动态" -> {
                activeTab = TabBarView.Tab.DYNAMIC
                tabBarView.selectTab(TabBarView.Tab.DYNAMIC)
                if (hasCachedUser) {
                    showMainFragment(DynamicFragment())
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.DYNAMIC
                    showMainFragment(SignInFragment())
                }
            }
            "历史" -> {
                activeTab = TabBarView.Tab.ME
                tabBarView.selectTab(TabBarView.Tab.ME)
                if (hasCachedUser) {
                    showMainFragment(MeFragment.newInstance(0))
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.ME
                    showMainFragment(SignInFragment())
                }
            }
            "稍后观看" -> {
                activeTab = TabBarView.Tab.ME
                tabBarView.selectTab(TabBarView.Tab.ME)
                if (hasCachedUser) {
                    showMainFragment(MeFragment.newInstance(4))
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.ME
                    showMainFragment(SignInFragment())
                }
            }
            else -> {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment.newInstance(0))
            }
        }
    }

    private fun handleTabSelection(tab: TabBarView.Tab) {
        if (tab != TabBarView.Tab.AVATAR && pendingRestoreAccount != null) {
            restorePendingAccount(silent = false)
        }
        if (tab == activeTab && tab != TabBarView.Tab.AVATAR && tab != TabBarView.Tab.SETTING && tab != TabBarView.Tab.SEARCH) {
            val current = supportFragmentManager.findFragmentById(R.id.container)
            if (current is tv.bbll.revive.ui.view.Refreshable) {
                current.refreshCurrentPage()
                return
            }
        }
        if (tab != TabBarView.Tab.AVATAR) {
            activeTab = tab
        }
        when (tab) {
            TabBarView.Tab.SEARCH -> showMainFragment(SearchFragment())
            TabBarView.Tab.HOME -> showMainFragment(HomeFragment())
            TabBarView.Tab.CATEGORY -> showMainFragment(CategoryFragment())
            TabBarView.Tab.DYNAMIC -> {
                if (appState.isLogin) {
                    showMainFragment(DynamicFragment())
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.DYNAMIC
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.LIVE -> showMainFragment(LiveFragment())
            TabBarView.Tab.ME -> {
                if (appState.isLogin) {
                    showMainFragment(MeFragment())
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.ME
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.AVATAR -> {
                if (appState.isLogin) {
                    showUserInfoDialog()
                } else if (accountManager.listAccounts().isNotEmpty()) {
                    showAccountSwitchDialog()
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.HOME
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.SETTING -> showMainFragment(SettingsFragment())
        }
    }

    private fun showUserInfoDialog() {
        val currentMid = appState.userMid
        UserProfileDialog(
            context = this,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = currentMid,
            initialName = appState.nickname,
            initialFace = appState.avatar,
            isSelf = true,
            onSelectVideo = { item ->
                openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            },
            onOpenFollowing = {
                openFollowingUpList()
            },
            onOpenFollowers = {
                showFollowersDialog()
            },
            onSwitchAccount = {
                showAccountSwitchDialog()
            },
            onSignedOut = {
                accountManager.removeAccount(currentMid)
                networkManager.clearLocalCookies()
                tabBarView.updateAvatar(null)
                Toast.makeText(this, "已退出登录", Toast.LENGTH_SHORT).show()
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment())
            }
        ).show()
    }

    fun showUpProfileDialog(mid: Long, name: String, face: String = "") {
        if (mid <= 0L) return
        UserProfileDialog(
            context = this,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = mid,
            initialName = name,
            initialFace = face,
            isSelf = false,
            onSelectVideo = { item ->
                openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
            }
        ).show()
    }

    private fun openFollowingUpList() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
        activeTab = TabBarView.Tab.DYNAMIC
        tabBarView.selectTab(TabBarView.Tab.DYNAMIC)
        val current = supportFragmentManager.findFragmentById(R.id.container)
        if (current is DynamicFragment) {
            current.focusFollowingList()
        } else {
            showMainFragment(DynamicFragment.newInstance(focusFollowingList = true))
        }
    }

    private fun showFollowersDialog() {
        if (!appState.isLogin || appState.userMid <= 0L) {
            Toast.makeText(this, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        FollowersDialog(
            context = this,
            biliExtApi = biliExtApi,
            userMid = appState.userMid,
            onSelectFollower = { entry ->
                showUpProfileDialog(entry.mid, entry.uname, entry.face)
            }
        ).show()
    }

    private fun saveCurrentAccountSnapshot() {
        if (!appState.isLogin || appState.userMid <= 0L) return
        val cookies = networkManager.exportCookieSnapshot()
        if (cookies.isEmpty()) return
        accountManager.saveAccount(
            AccountManager.SavedAccount(
                mid = appState.userMid,
                nickname = appState.nickname,
                avatar = appState.avatar,
                level = appState.userLevel,
                vipLabel = appState.userVip,
                cookies = cookies
            )
        )
    }

    private fun showAccountSwitchDialog() {
        saveCurrentAccountSnapshot()
        AccountSwitchDialog(
            context = this,
            accountManager = accountManager,
            currentMid = if (appState.isLogin) appState.userMid else 0L,
            onSwitchAccount = { target ->
                switchToAccount(target)
            },
            onAddAccount = {
                saveCurrentAccountSnapshot()
                pendingRestoreAccount = if (appState.isLogin && appState.userMid > 0L) {
                    accountManager.listAccounts().firstOrNull { it.mid == appState.userMid }
                } else {
                    null
                }
                networkManager.clearLocalCookies()
                appState.clearUser()
                tabBarView.updateAvatar(null)
                openSignIn()
            },
            onRemoveAccount = { target ->
                accountManager.removeAccount(target.mid)
                Toast.makeText(this, "已移除账号 ${target.nickname.ifEmpty { target.mid.toString() }}", Toast.LENGTH_SHORT).show()
            }
        ).show()
    }

    private fun switchToAccount(target: AccountManager.SavedAccount) {
        pendingRestoreAccount = null
        saveCurrentAccountSnapshot()
        applyAccountSnapshot(target)
        Toast.makeText(this, "已切换到 ${target.nickname.ifEmpty { "UID ${target.mid}" }}", Toast.LENGTH_SHORT).show()
        refreshUserProfile {
            val targetTab = activeTab ?: TabBarView.Tab.HOME
            tabBarView.selectTab(targetTab)
            handleTabSelection(targetTab)
        }
    }

    private fun applyAccountSnapshot(target: AccountManager.SavedAccount) {
        networkManager.restoreCookieSnapshot(target.cookies)
        appState.isLogin = true
        appState.userMid = target.mid
        appState.nickname = target.nickname
        appState.avatar = target.avatar
        appState.userLevel = target.level
        appState.userVip = target.vipLabel
        PrefUtil.putLong(this, "user_mid", target.mid)
        PrefUtil.putString(this, "nickname", target.nickname)
        PrefUtil.putString(this, "avatar", target.avatar)
        PrefUtil.putInt(this, "user_level", target.level)
        PrefUtil.putString(this, "user_vip", target.vipLabel)
        tabBarView.updateAvatar(target.avatar)
    }

    private fun restorePendingAccount(silent: Boolean): Boolean {
        val acc = pendingRestoreAccount ?: return false
        pendingRestoreAccount = null
        applyAccountSnapshot(acc)
        if (!silent) {
            Toast.makeText(this, "已恢复账号 ${acc.nickname.ifEmpty { "UID ${acc.mid}" }}", Toast.LENGTH_SHORT).show()
        }
        return true
    }

    private fun initSession() {
        try {
            networkManager.getBiliTicket(object : NetResultCallback<BaseResponse<GetBiliTicketWrapper>> {
                override fun onResponse(response: BaseResponse<GetBiliTicketWrapper>?) {}
                override fun onFailure(th: Throwable?) {}
            })
        } catch (_: Exception) {
        }
        refreshUserProfile()
    }

    fun onLoginSuccess() {
        pendingRestoreAccount = null
        Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show()
        refreshUserProfile {
            val target = pendingTabAfterLogin ?: TabBarView.Tab.HOME
            pendingTabAfterLogin = null
            tabBarView.selectTab(target)
            handleTabSelection(target)
        }
    }

    fun refreshUserProfile(onDone: (() -> Unit)? = null) {
        networkManager.getUserDetailInfo(object : NetResultCallback<BaseResponse<UserDetailInfoModel>> {
            override fun onResponse(response: BaseResponse<UserDetailInfoModel>?) {
                val info = response?.data
                if (info?.wbi_img != null) {
                    networkManager.setWbiInfo(info.wbi_img)
                }
                if (info != null && info.mid > 0L) {
                    appState.isLogin = true
                    appState.userMid = info.mid
                    appState.nickname = info.uname.orEmpty()
                    appState.avatar = info.face.orEmpty()
                    appState.userLevel = info.level_info?.current_level ?: 0
                    appState.coinMoney = info.money
                    appState.isVip = info.vipStatus == 1
                    appState.userVip = info.vip_label?.text.orEmpty()
                        .ifEmpty { if (appState.isVip) "大会员" else "普通会员" }

                    PrefUtil.putLong(this@MainActivity, "user_mid", appState.userMid)
                    PrefUtil.putString(this@MainActivity, "nickname", appState.nickname)
                    PrefUtil.putString(this@MainActivity, "avatar", appState.avatar)
                    PrefUtil.putInt(this@MainActivity, "user_level", appState.userLevel)
                    PrefUtil.putFloat(this@MainActivity, "coinMoney", appState.coinMoney)
                    PrefUtil.putString(this@MainActivity, "user_vip", appState.userVip)
                    saveCurrentAccountSnapshot()
                } else if (response?.code == -101) {
                    appState.clearUser()
                }
                tabBarView.updateAvatar(appState.avatar)
                onDone?.invoke()
            }

            override fun onFailure(th: Throwable?) {
                tabBarView.updateAvatar(appState.avatar)
                onDone?.invoke()
            }
        })
    }

    private fun showMainFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.container, fragment)
            .commit()
    }

    fun openUserInfoOrSignIn() {
        if (appState.isLogin) {
            showUserInfoDialog()
        } else if (accountManager.listAccounts().isNotEmpty()) {
            showAccountSwitchDialog()
        } else {
            openSignIn()
        }
    }

    fun openSignIn() {
        pendingTabAfterLogin = TabBarView.Tab.HOME
        tabBarView.selectTab(TabBarView.Tab.AVATAR)
        showMainFragment(SignInFragment())
    }

    fun openUpSpace(mid: String, name: String, face: String = "") {
        // Close player or detail overlays if currently open
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
        }
        showMainFragment(UpSpaceFragment.newInstance(mid, name, face))
    }

    fun openSearch(query: String) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack(
                null,
                androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE
            )
        }
        activeTab = TabBarView.Tab.SEARCH
        tabBarView.selectTab(TabBarView.Tab.SEARCH)
        showMainFragment(SearchFragment.newInstance(trimmed))
    }

    private fun saveFocusBeforeOverlay() {
        if (supportFragmentManager.backStackEntryCount == 0) {
            val focused = currentFocus
            if (focused != null && focused.isAttachedToWindow) {
                lastFocusedBeforeOverlay = WeakReference(focused)
            }
        }
    }

    fun openVideoPlayer(
        bvid: String,
        aid: Long = 0L,
        cid: Long = 0L,
        title: String = "",
        upName: String = "",
        resumeSec: Long = 0L,
        bypassDetail: Boolean = false
    ) {
        saveFocusBeforeOverlay()
        if (!bypassDetail && appPrefs.showVideoDetail && (bvid.isNotEmpty() || aid > 0L)) {
            openVideoDetail(bvid, aid, cid, title, upName, resumeSec)
            return
        }
        val player = VideoPlayerFragment.forVideo(bvid, aid, cid, title, upName, resumeSec)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openVideoDetail(
        bvid: String,
        aid: Long = 0L,
        cid: Long = 0L,
        title: String = "",
        upName: String = "",
        resumeSec: Long = 0L
    ) {
        saveFocusBeforeOverlay()
        val detail = VideoDetailFragment.newInstance(bvid, aid, cid, title, upName, resumeSec)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, detail, TAG_VIDEO_DETAIL)
            .addToBackStack(TAG_VIDEO_DETAIL)
            .commit()
    }

    fun openPgcPlayer(epId: Long, seasonId: Long = 0L, cid: Long = 0L, aid: Long = 0L, title: String = "", resumeSec: Long = 0L) {
        saveFocusBeforeOverlay()
        val player = VideoPlayerFragment.forPgc(epId, seasonId, cid, aid, title, resumeSec)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openLivePlayer(roomId: Long, title: String, upName: String = "", upMid: String = "") {
        saveFocusBeforeOverlay()
        val player = VideoPlayerFragment.forLive(roomId, title, upName, upMid)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    override fun onCastPlay(request: CastPlayRequest) {
        if (isFinishing || isDestroyed) return
        if (currentPlayerFragment() != null) {
            runCatching { supportFragmentManager.popBackStackImmediate() }
        }
        val label = request.title.ifEmpty {
            when {
                request.roomId > 0L -> "直播间 ${request.roomId}"
                request.epId > 0L -> "番剧 ep${request.epId}"
                request.bvid.isNotEmpty() -> request.bvid
                else -> "av${request.aid}"
            }
        }
        CastDebugLog.log("PLAYER", "启动投屏播放: $label")
        Toast.makeText(this, "收到投屏: $label", Toast.LENGTH_SHORT).show()

        when {
            request.isLive && request.roomId > 0L -> {
                openLivePlayer(request.roomId, request.title)
            }
            request.isPgc && request.epId > 0L -> {
                openPgcPlayer(
                    epId = request.epId,
                    seasonId = request.seasonId,
                    cid = request.cid,
                    aid = request.aid,
                    title = request.title,
                    resumeSec = request.startPosSec
                )
            }
            else -> {
                openVideoPlayer(
                    bvid = request.bvid,
                    aid = request.aid,
                    cid = request.cid,
                    title = request.title,
                    upName = "",
                    resumeSec = request.startPosSec,
                    bypassDetail = true
                )
            }
        }
        request.danmaku?.let { dm ->
            window.decorView.postDelayed({ currentPlayerFragment()?.castSetDanmaku(dm) }, 400L)
        }
    }

    override fun onCastPause() {
        CastDebugLog.log("PLAYER", "投屏指令: 暂停")
        currentPlayerFragment()?.castPause()
    }

    override fun onCastResume() {
        CastDebugLog.log("PLAYER", "投屏指令: 继续播放")
        currentPlayerFragment()?.castResume()
    }

    override fun onCastSeek(positionMs: Long) {
        CastDebugLog.log("PLAYER", "投屏指令: Seek -> ${positionMs}ms")
        currentPlayerFragment()?.castSeekTo(positionMs)
    }

    override fun onCastStop() {
        CastDebugLog.log("PLAYER", "投屏指令: 停止并退出播放器")
        if (currentPlayerFragment() != null && !isFinishing && !isDestroyed) {
            runCatching { supportFragmentManager.popBackStack() }
        }
    }

    override fun onCastSetSpeed(speed: Float) {
        CastDebugLog.log("PLAYER", "投屏指令: 倍速 -> ${speed}x")
        currentPlayerFragment()?.castSetSpeed(speed)
    }

    override fun onCastSetDanmaku(enabled: Boolean) {
        CastDebugLog.log("PLAYER", "投屏指令: 弹幕 -> $enabled")
        currentPlayerFragment()?.castSetDanmaku(enabled)
    }

    override fun onCastSetQuality(qn: Int) {
        CastDebugLog.log("PLAYER", "投屏指令: 清晰度 -> qn=$qn")
        currentPlayerFragment()?.castSetQuality(qn)
    }

    override fun getCastPlaybackState(): CastPlaybackState {
        return currentPlayerFragment()?.getCastPlaybackState() ?: CastPlaybackState()
    }

    fun openAllSeries(seasonType: Int) {
        saveFocusBeforeOverlay()
        val frag = AllSeriesFragment.newInstance(seasonType)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, frag, TAG_ALL_SERIES)
            .addToBackStack(TAG_ALL_SERIES)
            .commit()
    }

    private fun currentPlayerFragment(): VideoPlayerFragment? =
        supportFragmentManager.findFragmentByTag(TAG_PLAYER) as? VideoPlayerFragment

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val player = currentPlayerFragment()
        if (player != null && player.handleKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
            return
        }
        val current = supportFragmentManager.findFragmentById(R.id.container)
        if (current is SignInFragment && restorePendingAccount(silent = false)) {
            val targetTab = activeTab ?: TabBarView.Tab.HOME
            tabBarView.selectTab(targetTab)
            handleTabSelection(targetTab)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
            super.onBackPressed()
        } else {
            lastBackPressMs = now
            Toast.makeText(this, "再按一次返回键退出", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG_PLAYER = "video_player"
        private const val TAG_VIDEO_DETAIL = "video_detail"
        private const val TAG_ALL_SERIES = "all_series"
    }
}
