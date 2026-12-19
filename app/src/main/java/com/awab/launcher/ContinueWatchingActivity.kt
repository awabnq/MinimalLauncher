package com.awab.launcher

import android.graphics.drawable.BitmapDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The full Watch Next list (the home screen shows the first few). */
class ContinueWatchingActivity : SubScreenActivity() {

    private lateinit var column: LinearLayout
    private var shown: List<WatchItem>? = null
    private var iconPx = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        iconPx = dp(App.CONTINUE_ICON_DP)

        val root = FrameLayout(this)
        val wallpaper = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(wallpaper, FrameLayout.LayoutParams(-1, -1))

        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(56), dp(40), dp(56), dp(40))
        }
        column.addView(TextView(this).apply {
            text = getString(R.string.continue_watching)
            setTextColor(0x99FFFFFF.toInt())
            textSize = 16f
            setPadding(dp(16), 0, 0, dp(12))
            Fonts.apply(this)
        })
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(column)
        }
        root.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        bindWallpaper(wallpaper, dim = true)
    }

    override fun onResume() {
        super.onResume()
        val app = applicationContext
        Bg.run {
            val items = WatchNext.query(app).orEmpty()
            Bg.ui { if (!isDestroyed) show(items) }
        }
    }

    private fun show(items: List<WatchItem>) {
        if (items == shown) return
        shown = items
        val focusedIndex = if (column.hasFocus()) column.indexOfChild(column.focusedChild) else -1
        while (column.childCount > 1) column.removeViewAt(1) // keep the title
        if (items.isEmpty()) {
            column.addView(TextView(this).apply {
                text = "Nothing in progress right now."
                setTextColor(0x99FFFFFF.toInt())
                textSize = 17f
                setPadding(dp(16), dp(8), 0, 0)
                Fonts.apply(this)
            })
            return
        }
        for (item in items) column.addView(row(item))
        val idx = if (focusedIndex >= 1) minOf(focusedIndex, column.childCount - 1) else 1
        column.getChildAt(idx)?.requestFocus()
    }

    private fun row(item: WatchItem) = RowView(this).apply {
        val sb = SpannableStringBuilder(item.title)
        val extra = buildString {
            append(item.subtitle)
            if (item.progress > 0) {
                if (isNotEmpty()) append(" · ")
                append(item.progress).append('%')
            }
        }
        if (extra.isNotEmpty()) {
            sb.append("   ")
            val start = sb.length
            sb.append(extra)
            sb.setSpan(RelativeSizeSpan(0.8f), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(ForegroundColorSpan(0xA6FFFFFF.toInt()), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        text = sb
        setTextSizeSp(18f)
        compoundDrawablePadding = dp(12)
        val row = this
        val cached = Icons.cached(item.pkg, iconPx)
        if (cached != null) {
            setCompoundDrawables(BitmapDrawable(resources, cached).apply { setBounds(0, 0, iconPx, iconPx) }, null, null, null)
        } else {
            Icons.load(this@ContinueWatchingActivity, item.pkg, AppRepo.entry(item.pkg)?.component, iconPx) { bmp ->
                if (bmp != null) {
                    row.setCompoundDrawables(BitmapDrawable(resources, bmp).apply { setBounds(0, 0, iconPx, iconPx) }, null, null, null)
                }
            }
        }
        setOnClickListener { WatchNext.open(this@ContinueWatchingActivity, item) }
    }
}
