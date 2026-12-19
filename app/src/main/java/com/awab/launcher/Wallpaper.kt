package com.awab.launcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PorterDuff
import android.os.Build
import android.widget.ImageView

/**
 * The wallpaper (assets/wallpaper.jpg), decoded once in the background and shared by every screen.
 *
 * - Decoded at most at screen size (a bigger photo is subsampled while decoding, so even a 24MP
 *   image can't blow the memory budget).
 * - On Android 8+ (Fire OS 8 is Android 11) it's a HARDWARE bitmap: it lives only in GPU memory,
 *   is uploaded once, and costs nothing on the Java heap.
 * - The dimmed look on All apps / Continue watching is a colour filter on the same bitmap, not an
 *   extra full-screen layer, so there's no added overdraw.
 */
object Wallpaper {
    private const val ASSET = "wallpaper.jpg"
    private val DIM = Color.argb(0x99, 0, 0, 0)

    @Volatile
    private var bitmap: Bitmap? = null
    private var missing = false
    private var loading = false
    private val waiters = ArrayList<(Bitmap?) -> Unit>()

    fun prefetch(ctx: Context) = get(ctx) {}

    private fun get(ctx: Context, cb: (Bitmap?) -> Unit) {
        bitmap?.let { cb(it); return }
        if (missing) { cb(null); return }
        waiters.add(cb)
        if (loading) return
        loading = true
        val app = ctx.applicationContext
        val screenW = app.resources.displayMetrics.widthPixels
        val screenH = app.resources.displayMetrics.heightPixels
        Bg.run {
            val b = decode(app, maxOf(screenW, screenH), minOf(screenW, screenH))
            Bg.ui {
                bitmap = b
                missing = b == null
                loading = false
                val w = ArrayList(waiters)
                waiters.clear()
                w.forEach { it(b) }
            }
        }
    }

    private fun decode(ctx: Context, reqW: Int, reqH: Int): Bitmap? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.assets.open(ASSET).use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        if (reqW > 0 && reqH > 0) {
            while (bounds.outWidth / (sample * 2) >= reqW && bounds.outHeight / (sample * 2) >= reqH) sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            if (Build.VERSION.SDK_INT >= 26) inPreferredConfig = Bitmap.Config.HARDWARE
        }
        ctx.assets.open(ASSET).use { BitmapFactory.decodeStream(it, null, opts) }
    } catch (e: Exception) {
        null // no assets/wallpaper.jpg: the gradient in res/drawable/wallpaper.xml is used instead
    } catch (e: OutOfMemoryError) {
        null
    }

    /**
     * Shows the wallpaper in [view], fading it in if it isn't decoded yet.
     * [onShown] runs once it's fully opaque, which is when the window background can be dropped.
     */
    fun bind(view: ImageView, dim: Boolean, onShown: () -> Unit) {
        if (dim) view.setColorFilter(DIM, PorterDuff.Mode.SRC_ATOP) else view.clearColorFilter()
        val ready = bitmap
        if (ready != null) {
            view.setImageBitmap(ready)
            onShown()
            return
        }
        view.alpha = 0f
        get(view.context) { b ->
            if (b != null) view.setImageBitmap(b) else view.setImageResource(R.drawable.wallpaper)
            view.animate().alpha(1f).setDuration(220).withEndAction(onShown).start()
        }
    }
}
