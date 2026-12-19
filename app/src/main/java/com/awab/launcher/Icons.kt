package com.awab.launcher

import android.content.ComponentCallbacks2
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * App icons, pre-rendered once per size on the background thread.
 *
 * Custom icons: drop a PNG at assets/icons/<package>.png and rebuild; it replaces that app's icon
 * everywhere. Anything without one keeps its normal system icon.
 *
 * Why pre-render: the GPU's bilinear filter only looks at 4 neighbouring pixels, so drawing a
 * 256px PNG into a ~52px slot in one step skips most of the source and leaves jagged, stair-stepped
 * edges. Halving repeatedly (each step a proper 2x2 average) and then doing one small final resize
 * gives clean edges, and the result is a tiny bitmap that's trivial to draw on every frame.
 */
object Icons {
    private val cache = ConcurrentHashMap<String, Bitmap>()

    private fun key(pkg: String, px: Int) = "$pkg@$px"

    // Through the Map interface on purpose: ConcurrentHashMap.keySet()'s Java 8 return type
    // doesn't exist on older Android versions.
    private fun keys(): MutableSet<String> = (cache as MutableMap<String, Bitmap>).keys

    fun cached(pkg: String, px: Int): Bitmap? = cache[key(pkg, px)]

    /** Delivers the icon on the main thread (null if the app is gone). */
    fun load(ctx: Context, pkg: String, component: ComponentName?, px: Int, cb: (Bitmap?) -> Unit) {
        cached(pkg, px)?.let { cb(it); return }
        val app = ctx.applicationContext
        Bg.run {
            val k = key(pkg, px)
            val bmp = cache[k] ?: build(app, pkg, component, px)?.also { cache[k] = it }
            Bg.ui { cb(bmp) }
        }
    }

    /** Forget a package's icons (it was updated or removed). */
    fun forget(pkg: String) {
        val prefix = "$pkg@"
        keys().removeAll { it.startsWith(prefix) }
    }

    /** Free memory when Fire OS asks; the big All-apps icons go first, home-sized ones last. */
    fun trim(level: Int, smallPx: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> cache.clear()
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE ||
                level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ->
                keys().removeAll { (it.substringAfterLast('@').toIntOrNull() ?: 0) > smallPx }
        }
    }

    private fun build(ctx: Context, pkg: String, component: ComponentName?, px: Int): Bitmap? {
        assetIcon(ctx, pkg)?.let { src ->
            val out = hqScale(src, px)
            if (out !== src) src.recycle()
            return out
        }
        val pm = ctx.packageManager
        val drawable = try {
            if (component != null) pm.getActivityIcon(component) else pm.getApplicationIcon(pkg)
        } catch (e: Exception) {
            try { pm.getApplicationIcon(pkg) } catch (e2: Exception) { return null }
        }
        return rasterize(drawable, px)
    }

    // The same app sometimes ships under a different package name on a different TV platform
    // (e.g. YouTube is com.amazon.firetv.youtube on Fire TV but com.google.android.youtube.tv on
    // stock Android TV). Rather than duplicate the icon file, point the new name at the asset
    // that's already there.
    private val ALIASES = mapOf(
        "com.google.android.youtube.tv" to "com.amazon.firetv.youtube",
        "com.apple.atve.androidtv.appletv" to "com.apple.atve.amazon.appletv"
    )

    private fun assetIcon(ctx: Context, pkg: String): Bitmap? = try {
        val name = ALIASES[pkg] ?: pkg
        ctx.assets.open("icons/$name.png").use { BitmapFactory.decodeStream(it) }
    } catch (e: Exception) {
        null
    }

    /** Draws any drawable (adaptive, vector, bitmap) at up to 4x the target, then scales down cleanly. */
    private fun rasterize(d: Drawable, px: Int): Bitmap {
        val iw = d.intrinsicWidth
        val ih = d.intrinsicHeight
        val render = if (iw > px && ih > 0) minOf(iw, px * 4) else px
        val bmp = Bitmap.createBitmap(render, render, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        if (iw > 0 && ih > 0 && iw != ih) {
            // Keep the aspect ratio of non-square icons, centred.
            val s = render.toFloat() / max(iw, ih)
            val w = (iw * s).roundToInt()
            val h = (ih * s).roundToInt()
            d.setBounds((render - w) / 2, (render - h) / 2, (render + w) / 2, (render + h) / 2)
        } else {
            d.setBounds(0, 0, render, render)
        }
        d.draw(canvas)
        if (render == px) return bmp
        val out = hqScale(bmp, px)
        if (out !== bmp) bmp.recycle()
        return out
    }

    /** Fits [src] into a px×px square with high-quality downscaling. May return [src] itself. */
    fun hqScale(src: Bitmap, px: Int): Bitmap {
        val s = px.toFloat() / max(src.width, src.height)
        val tw = max(1, (src.width * s).roundToInt())
        val th = max(1, (src.height * s).roundToInt())
        var b = src
        while (b.width / 2 >= tw && b.height / 2 >= th) {
            val half = Bitmap.createScaledBitmap(b, b.width / 2, b.height / 2, true)
            if (b !== src && half !== b) b.recycle()
            b = half
        }
        if (b.width != tw || b.height != th) {
            val sized = Bitmap.createScaledBitmap(b, tw, th, true)
            if (b !== src && sized !== b) b.recycle()
            b = sized
        }
        if (tw == px && th == px) return b
        val out = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        Canvas(out).drawBitmap(b, (px - tw) / 2f, (px - th) / 2f, Paint(Paint.FILTER_BITMAP_FLAG))
        if (b !== src) b.recycle()
        return out
    }
}
