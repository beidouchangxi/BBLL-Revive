package com.xx.blbl

import com.xx.blbl.util.DiskCache
import com.xx.blbl.util.PrefUtil
import java.io.File

/**
 * Global application state and cached user profile/preferences (restored from p020c5.d).
 */
class AppState {
    @JvmField var isLogin: Boolean = false
    @JvmField var isVip: Boolean = false
    @JvmField var avatar: String = ""
    @JvmField var nickname: String = ""
    @JvmField var userMid: Long = 0L
    @JvmField var userLevel: Int = 0
    @JvmField var userVip: String = ""
    @JvmField var coinMoney: Float = 0.0f
    @JvmField var defaultFavoriteId: Long = 0L
    @JvmField var screenWidth: Int = 1920
    @JvmField var screenHeight: Int = 1080
    @JvmField var continuationPlayType: Int = 0
    @JvmField val diskCache: DiskCache
    @JvmField var imageQualityLevel: Int = 1
    @JvmField var showVideoDetail: Boolean = false
    @JvmField var simpleKeyPress: Boolean = false

    init {
        val app = AppController.instance
        diskCache = DiskCache.get(File(app.cacheDir, "BBLLCache"))
        avatar = PrefUtil.getString(app, "avatar")
        nickname = PrefUtil.getString(app, "nickname")
        userMid = PrefUtil.getLong(app, "user_mid", 0L)
        userLevel = PrefUtil.getInt(app, "user_level", 0)
        userVip = PrefUtil.getString(app, "user_vip")
        coinMoney = PrefUtil.getFloat(app, "coinMoney", 0.0f)
        defaultFavoriteId = PrefUtil.getLong(app, "defaultFavoriteId", 0L)
        continuationPlayType = PrefUtil.getInt(app, "continuationPlayType", 0)
        imageQualityLevel = PrefUtil.getInt(app, "imageQualityLevel", 1)
        showVideoDetail = PrefUtil.getBoolean(app, "showVideoDetail", false)
        simpleKeyPress = PrefUtil.getBoolean(app, "simpleKeyPress", false)
    }

    fun clearUser() {
        avatar = ""
        nickname = ""
        userMid = 0L
        userLevel = 0
        userVip = ""
        coinMoney = 0.0f
        isLogin = false
        isVip = false
        val app = AppController.instance
        PrefUtil.putString(app, "avatar", "")
        PrefUtil.putString(app, "nickname", "")
        PrefUtil.putLong(app, "user_mid", 0L)
        PrefUtil.putInt(app, "user_level", 0)
        PrefUtil.putString(app, "user_vip", "")
        PrefUtil.putFloat(app, "coinMoney", 0.0f)
    }
}
