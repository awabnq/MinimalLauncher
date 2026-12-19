package com.awab.launcher

import android.app.Activity
import android.content.Intent
import android.view.KeyEvent
import android.view.View
import android.widget.ImageView

/** Shared behaviour for every screen: immersive mode, D-pad direction tracking, wallpaper, fades. */
abstract class BaseActivity : Activity() {

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) FocusDir.record(event.keyCode)
        return super.dispatchKeyEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility =
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    /**
     * Once the (opaque) wallpaper is on screen, drop the window's own black background: otherwise
     * every frame fills the whole screen twice, which is pure wasted GPU time.
     */
    protected fun bindWallpaper(view: ImageView, dim: Boolean) {
        Wallpaper.bind(view, dim) {
            if (!isFinishing && !isDestroyed) window.setBackgroundDrawable(null)
        }
    }

    /** Opens one of our own screens with a short cross-fade. */
    protected fun openScreen(intent: Intent) {
        startActivity(intent)
        overridePendingTransition(R.anim.fade_in_fast, R.anim.hold)
    }
}

/** Base for the secondary screens (All apps, Continue watching): they fade out on close. */
abstract class SubScreenActivity : BaseActivity() {
    override fun finish() {
        super.finish()
        overridePendingTransition(0, R.anim.fade_out_fast)
    }
}
