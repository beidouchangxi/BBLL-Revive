package tv.bbll.revive

import android.app.Application
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.data.account.AccountManager
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.update.AppUpdater
import tv.bbll.revive.util.AppLog
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class AppController : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        val prefs = AppPreferences(this)
        AppLog.applyConfig(prefs.logMinLevel, prefs.logMaxEntries, prefs.logRecordHttp)
        AppLog.init(cacheDir, "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        startKoin {
            androidContext(this@AppController)
            modules(
                module {
                    single { NetworkManager() }
                    single { BiliExtApi(get()) }
                    single { prefs }
                    single { AccountManager(get()) }
                    single { AppUpdater(get<NetworkManager>().httpClient, get()) }
                    single { AppState() }
                    single { CastManager(get(), get()) }
                }
            )
        }
    }

    companion object {
        @JvmStatic
        lateinit var instance: AppController
            private set

        @JvmStatic
        fun getApp(): AppController = instance
    }
}
