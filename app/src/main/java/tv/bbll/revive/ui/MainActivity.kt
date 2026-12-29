package tv.bbll.revive.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.data.account.AccountManager
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.ui.dialog.FollowersDialog
import tv.bbll.revive.ui.dialog.UserProfileDialog
import tv.bbll.revive.ui.fragment.AllSeriesFragment
import tv.bbll.revive.ui.fragment.CategoryFragment
import tv.bbll.revive.ui.fragment.DynamicFragment
import tv.bbll.revive.ui.fragment.HomeFragment
import tv.bbll.revive.ui.fragment.LiveFragment
import tv.bbll.revive.ui.fragment.MeFragment
import tv.bbll.revive.ui.fragment.SearchFragment
import tv.bbll.revive.ui.fragment.SettingsFragment
import tv.bbll.revive.ui.fragment.SignInFragment
import tv.bbll.revive.ui.player.VideoPlayerFragment
import tv.bbll.revive.ui.view.TabBarView
import tv.bbll.revive.update.AppUpdater
import tv.bbll.revive.util.AppLog
import tv.bbll.revive.util.UiDebugTracer
import java.lang.ref.WeakReference

class MainActivity : AppCompatActivity() {

    private val networkManager: NetworkManager by inject()
    private val biliExtApi: BiliExtApi by inject()
    private val appState: AppState by inject()
    private val appPrefs: AppPreferences by inject()
    private val castManager: CastManager by inject()
    private val accountManager: AccountManager by inject()
    private val appUpdater: AppUpdater by inject()

    private lateinit var tabBarView: TabBarView
    private lateinit var divideView: View
    private lateinit var mainBackgroundImage: View
    private lateinit var rootLayout: View
    private lateinit var accountSessionController: MainAccountSessionController
    private lateinit var mainCastBridge: MainCastBridge

    private var lastBackPressMs = 0L
    private var pendingTabAfterLogin: TabBarView.Tab? = null
    private var activeTab: TabBarView.Tab? = null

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

        accountSessionController = MainAccountSessionController(
            context = this,
            networkManager = networkManager,
            appState = appState,
            accountManager = accountManager,
            isHostAlive = { !isFinishing && !isDestroyed },
            onAvatarChanged = { avatar -> tabBarView.updateAvatar(avatar) },
            onOpenSignIn = { openSignIn() },
            onAccountSwitched = {
                val targetTab = activeTab ?: TabBarView.Tab.HOME
                tabBarView.selectTab(targetTab)
                handleTabSelection(targetTab)
            },
            onSignedOutComplete = {
                activeTab = TabBarView.Tab.HOME
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment())
            }
        )

        mainCastBridge = MainCastBridge(
            context = this,
            isHostAlive = { !isFinishing && !isDestroyed },
            currentPlayerFragment = { currentPlayerFragment() },
            popPlayerImmediate = { runCatching { supportFragmentManager.popBackStackImmediate() } },
            popPlayer = { runCatching { supportFragmentManager.popBackStack() } },
            postDelayed = { delayMs, block -> window.decorView.postDelayed(block, delayMs) },
            openLivePlayer = { roomId, title -> openLivePlayer(roomId, title) },
            openPgcPlayer = { epId, seasonId, cid, aid, title, resumeSec ->
                openPgcPlayer(
                    epId = epId,
                    seasonId = seasonId,
                    cid = cid,
                    aid = aid,
                    title = title,
                    resumeSec = resumeSec
                )
            },
            openVideoPlayer = { bvid, aid, cid, title, resumeSec ->
                openVideoPlayer(
                    bvid = bvid,
                    aid = aid,
                    cid = cid,
                    title = title,
                    upName = "",
                    resumeSec = resumeSec
                )
            }
        )

        tabBarView.updateAvatar(appState.avatar)
        tabBarView.onTabSelected = { tab -> handleTabSelection(tab) }
        UiDebugTracer.attachFocusTracer("Main", window.decorView)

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
        accountSessionController.initSession()
        castManager.attachBridge(mainCastBridge)
        castManager.startIfEnabled()
        if (savedInstanceState == null && appPrefs.autoCheckUpdate) {
            lifecycleScope.launch {
                kotlinx.coroutines.delay(1500L)
                if (!isFinishing && !isDestroyed) {
                    appUpdater.checkForUpdate(
                        context = this@MainActivity,
                        scope = lifecycleScope,
                        isHostAlive = { !isFinishing && !isDestroyed },
                        silent = true
                    )
                }
            }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBackNavigation()
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::mainCastBridge.isInitialized) {
            castManager.detachBridge(mainCastBridge)
        }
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
        if (tab != TabBarView.Tab.AVATAR && accountSessionController.hasPendingRestoreAccount()) {
            accountSessionController.restorePendingAccount(silent = false)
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
        AppLog.i("Nav", "tab=${tab.name}")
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
                } else if (accountSessionController.hasSavedAccounts()) {
                    accountSessionController.showAccountSwitchDialog()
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
            onOpenFollowing = { openFollowingUpList() },
            onOpenFollowers = { showFollowersDialog() },
            onSwitchAccount = { accountSessionController.showAccountSwitchDialog() },
            onSignedOut = { accountSessionController.handleSignedOut(currentMid) }
        ).show()
    }

    fun showUpProfileDialog(
        mid: Long,
        name: String,
        face: String = "",
        defaultToDynamics: Boolean = false,
        onFollowChanged: ((Boolean) -> Unit)? = null
    ) {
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
            },
            onFollowChanged = onFollowChanged,
            defaultToDynamics = defaultToDynamics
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

    fun onLoginSuccess() {
        accountSessionController.clearPendingRestoreAccount()
        Toast.makeText(this, "登录成功", Toast.LENGTH_SHORT).show()
        accountSessionController.refreshUserProfile {
            val target = pendingTabAfterLogin ?: TabBarView.Tab.HOME
            pendingTabAfterLogin = null
            tabBarView.selectTab(target)
            handleTabSelection(target)
        }
    }

    fun refreshUserProfile(onDone: (() -> Unit)? = null) {
        accountSessionController.refreshUserProfile(onDone)
    }

    private fun showMainFragment(fragment: Fragment) {
        if (isFinishing || isDestroyed) return
        val tx = supportFragmentManager.beginTransaction()
            .setCustomAnimations(android.R.anim.fade_in, android.R.anim.fade_out)
            .replace(R.id.container, fragment)
        if (supportFragmentManager.isStateSaved) {
            tx.commitAllowingStateLoss()
        } else {
            tx.commit()
        }
    }

    fun openUserInfoOrSignIn() {
        if (appState.isLogin) {
            showUserInfoDialog()
        } else if (accountSessionController.hasSavedAccounts()) {
            accountSessionController.showAccountSwitchDialog()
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
        val midLong = mid.toLongOrNull() ?: 0L
        if (midLong <= 0L) return
        val isSelfProfile = appState.isLogin && appState.userMid == midLong
        UserProfileDialog(
            context = this,
            networkManager = networkManager,
            biliExtApi = biliExtApi,
            appState = appState,
            targetMid = midLong,
            initialName = name,
            initialFace = face,
            isSelf = isSelfProfile,
            onSelectVideo = { item ->
                if (item.isLive) {
                    openLivePlayer(item.roomId, item.title, item.upName, item.bvid)
                } else {
                    openVideoPlayer(item.bvid, item.aid, item.cid, item.title, item.upName)
                }
            },
            onOpenFollowing = if (isSelfProfile) {
                { openFollowingUpList() }
            } else null,
            onOpenFollowers = if (isSelfProfile) {
                { showFollowersDialog() }
            } else null,
            onSwitchAccount = if (isSelfProfile) {
                { accountSessionController.showAccountSwitchDialog() }
            } else null,
            onSignedOut = if (isSelfProfile) {
                { accountSessionController.handleSignedOut(midLong) }
            } else null
        ).show()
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
        resumeSec: Long = 0L
    ) {
        saveFocusBeforeOverlay()
        val player = VideoPlayerFragment.forVideo(bvid, aid, cid, title, upName, resumeSec)
        AppLog.i("Nav", "openPlayer mode=VOD")
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openPgcPlayer(epId: Long, seasonId: Long = 0L, cid: Long = 0L, aid: Long = 0L, title: String = "", resumeSec: Long = 0L) {
        saveFocusBeforeOverlay()
        val player = VideoPlayerFragment.forPgc(epId, seasonId, cid, aid, title, resumeSec)
        AppLog.i("Nav", "openPlayer mode=PGC")
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openLivePlayer(roomId: Long, title: String, upName: String = "", upMid: String = "") {
        saveFocusBeforeOverlay()
        val player = VideoPlayerFragment.forLive(roomId, title, upName, upMid)
        AppLog.i("Nav", "openPlayer mode=LIVE")
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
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
        UiDebugTracer.logKeyEvent("Main", event, currentFocus)
        val player = currentPlayerFragment()
        if (player != null && player.handleKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun handleBackNavigation() {
        if (supportFragmentManager.backStackEntryCount > 0) {
            supportFragmentManager.popBackStack()
            return
        }
        val current = supportFragmentManager.findFragmentById(R.id.container)
        if (current is SignInFragment && accountSessionController.restorePendingAccount(silent = false)) {
            val targetTab = activeTab ?: TabBarView.Tab.HOME
            tabBarView.selectTab(targetTab)
            handleTabSelection(targetTab)
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBackPressMs < 2000L) {
            finish()
        } else {
            lastBackPressMs = now
            Toast.makeText(this, "再按一次返回键退出", Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val TAG_PLAYER = "video_player"
        private const val TAG_ALL_SERIES = "all_series"
    }
}
