package com.awab.launcher

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build

/**
 * Starts the expensive work the moment the process exists — before the first frame — so the home
 * screen usually finds the wallpaper, font and app list already loaded.
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        Wallpaper.prefetch(this)          // queued first: it's the biggest thing on screen
        Bg.run { Fonts.preload(this) }
        AppRepo.prefetch(this)
        watchPackages()
    }

    private fun watchPackages() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                intent.data?.schemeSpecificPart?.let { Icons.forget(it) }
                AppRepo.invalidate(context)
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            // 4 = Context.RECEIVER_NOT_EXPORTED (Android 13+); system package broadcasts still arrive.
            registerReceiver(receiver, filter, 4)
        } else {
            registerReceiver(receiver, filter)
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Fire OS reclaims the biggest background apps first; shedding the All-apps icons while
        // something else is playing makes it much less likely the launcher gets killed outright.
        Icons.trim(level, dp(HOME_ICON_DP))
    }

    companion object {
        const val HOME_ICON_DP = 26
        const val CONTINUE_ICON_DP = 22
        const val GRID_ICON_DP = 64
    }
}
