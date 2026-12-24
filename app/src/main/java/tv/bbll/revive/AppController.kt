package tv.bbll.revive

import androidx.multidex.MultiDexApplication
import tv.bbll.revive.cast.CastManager
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetworkManager
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.dsl.module

class AppController : MultiDexApplication() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        startKoin {
            androidContext(this@AppController)
            modules(
                module {
                    single { NetworkManager() }
                    single { BiliExtApi(get()) }
                    single { AppPreferences(get()) }
                    single { AppState() }
                    single { CastManager(get()) }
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
