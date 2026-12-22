package com.xx.blbl.ui

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.xx.blbl.AppState
import com.xx.blbl.R
import com.xx.blbl.model.user.UserInfoModel
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.network.response.GetBiliTicketWrapper
import com.xx.blbl.ui.fragment.HomeFragment
import com.xx.blbl.ui.fragment.SearchFragment
import com.xx.blbl.ui.fragment.SettingsFragment
import com.xx.blbl.ui.fragment.SignInFragment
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
    private var lastBackPressMs = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tabBarView = findViewById(R.id.myTabView)
        divideView = findViewById(R.id.divide)

        tabBarView.updateAvatar(appState.avatar)
        tabBarView.onTabSelected = { tab ->
            when (tab) {
                TabBarView.Tab.SEARCH -> showMainFragment(SearchFragment())
                TabBarView.Tab.HOME -> showMainFragment(HomeFragment())
                TabBarView.Tab.CATEGORY -> showMainFragment(VideoFeedFragment.newInstance(VideoFeedFragment.FeedType.RANKING))
                TabBarView.Tab.DYNAMIC -> showMainFragment(VideoFeedFragment.newInstance(VideoFeedFragment.FeedType.DYNAMIC))
                TabBarView.Tab.LIVE -> showMainFragment(VideoFeedFragment.newInstance(VideoFeedFragment.FeedType.LIVE))
                TabBarView.Tab.ME -> {
                    if (appState.isLogin) {
                        showMainFragment(VideoFeedFragment.newInstance(VideoFeedFragment.FeedType.HISTORY))
                    } else {
                        showMainFragment(SignInFragment())
                    }
                }
                TabBarView.Tab.AVATAR -> showMainFragment(SignInFragment())
                TabBarView.Tab.SETTING -> showMainFragment(SettingsFragment())
            }
        }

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

    fun refreshUserProfile() {
        networkManager.getUserInfo(object : NetResultCallback<BaseResponse<UserInfoModel>> {
            override fun onResponse(response: BaseResponse<UserInfoModel>?) {
                val info = response?.data
                if (info != null && !info.mid.isNullOrEmpty()) {
                    appState.isLogin = true
                    appState.nickname = info.uname.orEmpty()
                    appState.avatar = info.face.orEmpty()
                    appState.userMid = info.mid.toLongOrNull() ?: 0L
                    PrefUtil.putString(this@MainActivity, "nickname", appState.nickname)
                    PrefUtil.putString(this@MainActivity, "avatar", appState.avatar)
                    PrefUtil.putLong(this@MainActivity, "user_mid", appState.userMid)
                }
                tabBarView.updateAvatar(appState.avatar)
            }

            override fun onFailure(th: Throwable?) {
                tabBarView.updateAvatar(appState.avatar)
            }
        })
    }

    private fun showMainFragment(fragment: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.container, fragment)
            .commit()
    }

    fun openSignIn() {
        tabBarView.selectTab(TabBarView.Tab.AVATAR)
        showMainFragment(SignInFragment())
    }

    fun openVideoPlayer(bvid: String, aid: Long = 0L, cid: Long = 0L, title: String = "", upName: String = "") {
        val player = VideoPlayerFragment.forVideo(bvid, aid, cid, title, upName)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
            .commit()
    }

    fun openLivePlayer(roomId: Long, title: String, upName: String = "") {
        val player = VideoPlayerFragment.forLive(roomId, title, upName)
        supportFragmentManager.beginTransaction()
            .add(android.R.id.content, player, TAG_PLAYER)
            .addToBackStack(TAG_PLAYER)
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
    }
}
