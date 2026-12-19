package com.awab.launcher

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import java.util.concurrent.Executors

/**
 * One shared background thread plus the main-thread handler.
 *
 * A single worker keeps things simple and predictable on a 4-core Cortex-A55: disk, binder and
 * bitmap work never touches the UI thread, and jobs run in the order they were queued (wallpaper
 * first, then the app list, then icons) without any locking between them.
 */
object Bg {
    private const val TAG = "Launcher"

    val main = Handler(Looper.getMainLooper())

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "launcher-bg").apply { isDaemon = true }
    }

    fun run(task: () -> Unit) {
        worker.execute {
            try {
                task()
            } catch (t: Throwable) {
                // A failed icon or query must never take the home screen down with it.
                Log.w(TAG, "Background task failed", t)
            }
        }
    }

    fun ui(task: () -> Unit) {
        if (Looper.myLooper() === Looper.getMainLooper()) task() else main.post(task)
    }
}

/** Remembers which way the D-pad last moved, so focus animations can flow in that direction. */
object FocusDir {
    @JvmStatic
    var last: Int = View.FOCUS_DOWN
        private set

    fun record(keyCode: Int) {
        last = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
            KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT
            else -> return
        }
    }
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()
fun Context.dpf(v: Float): Float = v * resources.displayMetrics.density
