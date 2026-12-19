package com.awab.launcher

import android.content.Context
import android.graphics.Typeface
import android.widget.TextView

/**
 * Google Sans Flex (regular weight), OFL-licensed — see assets/fonts/OFL-google-sans-flex.txt.
 * One static weight converted from Fontsource's woff2 to a plain ttf, since Android's Typeface
 * loader doesn't reliably read woff2. Set ENABLED = false to fall back to the system font.
 *
 * The typeface is parsed once, on the background thread at app start, so no screen pays for it.
 */
object Fonts {
    const val ENABLED = true

    @Volatile
    private var cached: Typeface? = null

    fun preload(ctx: Context) {
        if (ENABLED) typeface(ctx)
    }

    private fun typeface(ctx: Context): Typeface {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val tf = try {
                Typeface.createFromAsset(ctx.applicationContext.assets, "fonts/google_sans_flex.ttf")
            } catch (e: RuntimeException) {
                Typeface.DEFAULT // missing/corrupt font file: keep working with the system font
            }
            cached = tf
            return tf
        }
    }

    fun apply(view: TextView) {
        if (!ENABLED) return
        view.typeface = typeface(view.context)
    }
}
