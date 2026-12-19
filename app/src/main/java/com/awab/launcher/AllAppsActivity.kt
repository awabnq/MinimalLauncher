package com.awab.launcher

import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * All apps as two sideways-scrolling rows: "Apps", and "Amazon" for packages starting with
 * com.amazon (minus a few that aren't really Amazon's, like YouTube's Fire TV build).
 * Left/Right moves along a row, Up/Down between rows. Hold OK to pin / unpin.
 */
class AllAppsActivity : SubScreenActivity() {

    /** Packages that start with com.amazon but don't belong in the Amazon row. */
    private val amazonExceptions = setOf("com.amazon.firetv.youtube")

    private lateinit var rowApps: LinearLayout
    private lateinit var rowAmazon: LinearLayout
    private lateinit var amazonHeader: View
    private lateinit var amazonScroll: View
    private var iconPx = 0
    private var shownKey: String? = null
    private val onAppsChanged: () -> Unit = { render() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_all_apps)
        Fonts.apply(findViewById(R.id.all_apps_header))
        Fonts.apply(findViewById(R.id.apps_header))
        Fonts.apply(findViewById(R.id.amazon_header))
        bindWallpaper(findViewById(R.id.all_apps_wallpaper), dim = true)

        rowApps = findViewById(R.id.row_apps)
        rowAmazon = findViewById(R.id.row_amazon)
        amazonHeader = findViewById(R.id.amazon_header)
        amazonScroll = findViewById(R.id.amazon_scroll)
        rowApps.isBaselineAligned = false
        rowAmazon.isBaselineAligned = false
        iconPx = dp(App.GRID_ICON_DP)
        render()
    }

    override fun onStart() {
        super.onStart()
        AppRepo.addListener(onAppsChanged)
    }

    override fun onStop() {
        AppRepo.removeListener(onAppsChanged)
        super.onStop()
    }

    private fun isAmazon(e: AppEntry) = e.pkg.startsWith("com.amazon") && e.pkg !in amazonExceptions

    private fun render() {
        AppRepo.get(this) { apps -> if (!isDestroyed) build(apps) }
    }

    private fun build(apps: List<AppEntry>) {
        val key = apps.joinToString("\n") { it.pkg + "\t" + it.label }
        if (key == shownKey) return
        shownKey = key
        val focusedPkg = currentFocus?.tag as? String

        val general = apps.filterNot { isAmazon(it) }
        val amazon = apps.filter { isAmazon(it) }
        rowApps.removeAllViews()
        general.forEach { rowApps.addView(cell(it)) }
        rowAmazon.removeAllViews()
        amazon.forEach { rowAmazon.addView(cell(it)) }
        val hasAmazon = amazon.isNotEmpty()
        amazonHeader.visibility = if (hasAmazon) View.VISIBLE else View.GONE
        amazonScroll.visibility = if (hasAmazon) View.VISIBLE else View.GONE

        val target = focusedPkg?.let { rowApps.findViewWithTag<View>(it) ?: rowAmazon.findViewWithTag<View>(it) }
            ?: rowApps.getChildAt(0) ?: rowAmazon.getChildAt(0)
        target?.requestFocus()
    }

    private fun labelFor(e: AppEntry) = if (Prefs.isPinned(this, e.pkg)) "★ ${e.label}" else e.label

    private fun cell(e: AppEntry): AppCell = AppCell(this, iconPx).apply {
        tag = e.pkg
        label.text = labelFor(e)
        val cached = Icons.cached(e.pkg, iconPx)
        if (cached != null) {
            icon.setImageBitmap(cached)
        } else {
            Icons.load(this@AllAppsActivity, e.pkg, e.component, iconPx) { bmp ->
                if (bmp != null) icon.setImageBitmap(bmp)
            }
        }
        layoutParams = LinearLayout.LayoutParams(dp(132), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        }
        setOnClickListener { Launch.app(this@AllAppsActivity, e.pkg) }
        setOnLongClickListener {
            val nowPinned = Prefs.toggle(this@AllAppsActivity, e.pkg)
            label.text = labelFor(e) // just this cell; no rebuild, focus stays put
            Toast.makeText(
                this@AllAppsActivity,
                (if (nowPinned) "Pinned " else "Unpinned ") + e.label,
                Toast.LENGTH_SHORT
            ).show()
            true
        }
    }
}

/**
 * One app in the All apps rows. Focus grows it slightly, brightens its name and draws a short bar
 * under it that slides in from the side you arrived from — the horizontal sibling of the home
 * screen's left line. Only view properties (scale, alpha) are animated, so it's GPU-composited.
 */
class AppCell(context: Context, iconPx: Int) : LinearLayout(context) {
    val icon = ImageView(context)
    val label = TextView(context)
    private val bar = View(context)
    private val barWidth = context.dp(28)
    private val interpolator = DecelerateInterpolator(1.6f)

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        isFocusable = true
        isClickable = true
        isLongClickable = true
        setPadding(context.dp(10), context.dp(12), context.dp(10), context.dp(8))

        addView(icon, LayoutParams(iconPx, iconPx))

        label.apply {
            Fonts.apply(this)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER_HORIZONTAL or Gravity.TOP
            minLines = 2 // every cell the same height, so the bars line up
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, context.dp(8), 0, 0)
            alpha = RowView.REST_ALPHA
        }
        addView(label, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        bar.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = context.dpf(1.5f)
        }
        bar.scaleX = 0f
        addView(bar, LayoutParams(barWidth, context.dp(3)).apply {
            topMargin = context.dp(6)
            gravity = Gravity.CENTER_HORIZONTAL
        })
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        val dir = if (direction != 0) direction else FocusDir.last
        // Moving right: the new bar grows from its left edge, the old one shrinks toward its right.
        bar.pivotX = when (dir) {
            View.FOCUS_RIGHT -> if (gainFocus) 0f else barWidth.toFloat()
            View.FOCUS_LEFT -> if (gainFocus) barWidth.toFloat() else 0f
            else -> barWidth / 2f
        }
        val s = if (gainFocus) FOCUS_SCALE else 1f
        animate().scaleX(s).scaleY(s).setDuration(RowView.DURATION).setInterpolator(interpolator).start()
        bar.animate().scaleX(if (gainFocus) 1f else 0f).setDuration(RowView.DURATION).setInterpolator(interpolator).start()
        label.animate().alpha(if (gainFocus) 1f else RowView.REST_ALPHA).setDuration(RowView.DURATION).start()
    }

    companion object {
        private const val FOCUS_SCALE = 1.07f
    }
}
