package com.xx.blbl

import androidx.multidex.MultiDexApplication
import com.xx.blbl.cast.CastManager
import com.xx.blbl.network.NetworkManager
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
