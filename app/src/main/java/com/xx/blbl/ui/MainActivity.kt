package com.xx.blbl.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.xx.blbl.AppState
import com.xx.blbl.R
import com.xx.blbl.model.user.UserDetailInfoModel
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.network.response.GetBiliTicketWrapper
import com.xx.blbl.ui.dialog.UserInfoDialog
import com.xx.blbl.ui.fragment.CategoryFragment
import com.xx.blbl.ui.fragment.DynamicFragment
import com.xx.blbl.ui.fragment.AllSeriesFragment
import com.xx.blbl.ui.fragment.HomeFragment
import com.xx.blbl.ui.fragment.LiveFragment
import com.xx.blbl.ui.fragment.MeFragment
import com.xx.blbl.ui.fragment.SearchFragment
import com.xx.blbl.ui.fragment.SettingsFragment
import com.xx.blbl.ui.fragment.SignInFragment
import com.xx.blbl.ui.fragment.UpSpaceFragment
import com.xx.blbl.ui.fragment.VideoFeedFragment
import com.xx.blbl.ui.player.VideoPlayerFragment
import com.xx.blbl.ui.view.TabBarView
import com.xx.blbl.util.PrefUtil
import org.koin.android.ext.android.inject

class MainActivity : AppCompatActivity() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    private lateinit var tabBarView: TabBarView
    private lateinit var divideView: View
    private lateinit var mainBackgroundImage: View
    private lateinit var rootLayout: View
    private var lastBackPressMs = 0L
    private var pendingTabAfterLogin: TabBarView.Tab? = null
    private var activeTab: TabBarView.Tab? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tabBarView = findViewById(R.id.myTabView)
        divideView = findViewById(R.id.divide)
        mainBackgroundImage = findViewById(R.id.mainBackgroundImage)
        rootLayout = mainBackgroundImage.parent as View
        applyTheme()

        tabBarView.updateAvatar(appState.avatar)
        tabBarView.onTabSelected = { tab -> handleTabSelection(tab) }

        supportFragmentManager.addOnBackStackChangedListener {
            val inPlayer = currentPlayerFragment() != null
            val vis = if (inPlayer) View.GONE else View.VISIBLE
            tabBarView.visibility = vis
            divideView.visibility = vis
        }

        if (savedInstanceState == null) {
            tabBarView.selectTab(TabBarView.Tab.HOME)
            showMainFragment(HomeFragment())
        }

        initSession()
    }

    fun applyTheme() {
        val theme = PrefUtil.getString(this, "appTheme", "粉红")
        if (theme == "黑色") {
            mainBackgroundImage.visibility = View.GONE
            rootLayout.setBackgroundColor(android.graphics.Color.BLACK)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
        } else {
            mainBackgroundImage.visibility = View.VISIBLE
            rootLayout.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        }
    }

    private fun handleTabSelection(tab: TabBarView.Tab) {
        if (tab == activeTab && tab != TabBarView.Tab.AVATAR && tab != TabBarView.Tab.SETTING && tab != TabBarView.Tab.SEARCH) {
            val current = supportFragmentManager.findFragmentById(R.id.container)
            if (current is com.xx.blbl.ui.view.Refreshable) {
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
                } else {
                    pendingTabAfterLogin = TabBarView.Tab.HOME
                    showMainFragment(SignInFragment())
                }
            }
            TabBarView.Tab.SETTING -> showMainFragment(SettingsFragment())
        }
    }

    private fun showUserInfoDialog() {
        UserInfoDialog(
            context = this,
            networkManager = networkManager,
            appState = appState,
            onViewSpace = {
                tabBarView.selectTab(TabBarView.Tab.ME)
                showMainFragment(MeFragment())
            },
            onSignedOut = {
                tabBarView.updateAvatar(null)
                Toast.makeText(this, "已退出登录", Toast.LENGTH_SHORT).show()
                tabBarView.selectTab(TabBarView.Tab.HOME)
                showMainFragment(HomeFragment())
            }
        ).show()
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
        // Close player overlay if currently open
        if (currentPlayerFragment() != null) {
            supportFragmentManager.popBackStack()
        }
        showMainFragment(UpSpaceFragment.newInstance(mid, name, face))
    }

    fun openVideoPlayer(bvid: String, aid: Long = 0L, cid: Long = 0L, title: String = "", upName: String = "", resumeSec: Long = 0L) {
        val player = VideoPlayerFragment.forVideo(bvid, aid, cid, title, upName, resumeSec)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openLivePlayer(roomId: Long, title: String, upName: String = "", upMid: String = "") {
        val player = VideoPlayerFragment.forLive(roomId, title, upName, upMid)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openAllSeries(seasonType: Int) {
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
        private const val TAG_ALL_SERIES = "all_series"
    }
}
