package com.awab.launcher

import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.KeyEvent
import android.view.View
import android.view.ViewTreeObserver
import android.view.animation.DecelerateInterpolator
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast

class MainActivity : BaseActivity() {

    private lateinit var scroll: ScrollView
    private lateinit var list: LinearLayout
    private lateinit var continueHeader: TextView
    private lateinit var continueList: LinearLayout
    private lateinit var actions: LinearLayout

    private var homeIconPx = 0
    private var continueIconPx = 0

    // What's on screen right now, so resumes only rebuild when something actually changed
    // (and focus stays where you left it when you come back from an app).
    private var pinnedKey: String? = null
    private var shownWatch: List<WatchItem>? = null
    private var showingPermissionRow = false
    private var firstRender = true
    private var askFromRow = false

    // Reorder mode: the row being moved (null = normal mode).
    private var moving: RowView? = null
    private var swallowUp = false

    private val decelerate = DecelerateInterpolator(1.5f)
    private val onAppsChanged: () -> Unit = { renderPinned() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        scroll = findViewById(R.id.left_scroll)
        list = findViewById(R.id.list)
        continueHeader = findViewById(R.id.continue_header)
        continueList = findViewById(R.id.continue_list)
        actions = findViewById(R.id.actions)
        homeIconPx = dp(App.HOME_ICON_DP)
        continueIconPx = dp(App.CONTINUE_ICON_DP)

        Fonts.apply(findViewById<TextClock>(R.id.clock))
        Fonts.apply(continueHeader)
        bindWallpaper(findViewById(R.id.wallpaper), dim = false)
        buildActions()
        renderPinned()
    }

    override fun onStart() {
        super.onStart()
        AppRepo.addListener(onAppsChanged)
    }

    override fun onStop() {
        AppRepo.removeListener(onAppsChanged)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        renderPinned()     // no-op unless pins or installed apps changed
        refreshContinue()  // cheap local query; progress may have moved while an app was open
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Home pressed while already home: back to the top of the list.
        if (moving != null) stopMoving()
        scroll.smoothScrollTo(0, 0)
        (list.getChildAt(0) ?: actions.getChildAt(1))?.requestFocus()
    }

    // ---------------------------------------------------------------- pinned apps

    private fun renderPinned() {
        if (moving != null) return // never rebuild the list under the user mid-reorder
        val wasCached = AppRepo.cached() != null
        AppRepo.get(this) {
            if (!isDestroyed) buildPinned(fadeIn = !wasCached && firstRender)
        }
    }

    private fun pinnedEntries(): List<AppEntry> = Prefs.pinned(this).mapNotNull { AppRepo.entry(it) }

    private fun keyOf(entries: List<AppEntry>) = entries.joinToString("\n") { it.pkg + "\t" + it.label }

    private fun buildPinned(fadeIn: Boolean) {
        if (moving != null) return
        val entries = pinnedEntries()
        val key = keyOf(entries)
        if (key == pinnedKey) return
        pinnedKey = key

        val focused = currentFocus
        val focusedPkg = if (focused != null && focused.parent === list) focused.tag as? String else null
        val focusedIndex = if (focused != null) list.indexOfChild(focused) else -1

        list.removeAllViews()
        for (e in entries) {
            list.addView(pinnedRow(e), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(2) })
        }

        when {
            focusedPkg != null ->
                (list.findViewWithTag<View>(focusedPkg)
                    ?: list.getChildAt(minOf(focusedIndex, list.childCount - 1))
                    ?: actions.getChildAt(1))?.requestFocus()
            firstRender || currentFocus == null ->
                (list.getChildAt(0) ?: actions.getChildAt(1))?.requestFocus()
        }
        if (fadeIn) {
            list.alpha = 0f
            list.animate().alpha(1f).setDuration(180).withLayer().start()
        }
        if (firstRender) prefetchGridIcons()
        firstRender = false
    }

    /**
     * A moment after the home screen is up, render the All-apps icons in the background so
     * opening All apps is instant instead of filling in icon by icon.
     */
    private fun prefetchGridIcons() {
        val app = applicationContext
        val px = dp(App.GRID_ICON_DP)
        Bg.main.postDelayed({
            AppRepo.cached()?.forEach { e ->
                if (Icons.cached(e.pkg, px) == null) Icons.load(app, e.pkg, e.component, px) {}
            }
        }, 1500)
    }

    private fun pinnedRow(e: AppEntry): RowView = RowView(this).apply {
        text = e.label
        tag = e.pkg
        setTextSizeSp(21f)
        compoundDrawablePadding = dp(12)
        setIcon(this, e.pkg, e.component, homeIconPx)
        setOnClickListener { if (this@MainActivity.moving == null) Launch.app(this@MainActivity, e.pkg) }
        // Hold OK to pick an app up, Up/Down to move it, OK or Back to drop it.
        setOnLongClickListener { startMoving(this); true }
        setOnKeyListener(reorderKeys)
    }

    private val reorderKeys = View.OnKeyListener { v, keyCode, event ->
        if (moving == null || moving !== v) return@OnKeyListener false
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    swallowUp = false
                    shift(v as RowView, if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1)
                }
                true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK -> {
                if (event.action == KeyEvent.ACTION_UP) {
                    // The first OK release is the end of the long-press that started the move.
                    if (swallowUp) swallowUp = false else stopMoving()
                }
                true
            }
            else -> true // Left/Right do nothing while moving
        }
    }

    private fun startMoving(row: RowView) {
        moving?.moving = false
        moving = row
        row.moving = true
        swallowUp = true
        Toast.makeText(this, "Move ${row.text} with Up/Down, press OK to drop", Toast.LENGTH_SHORT).show()
    }

    private fun stopMoving() {
        moving?.moving = false
        moving = null
        swallowUp = false
        renderPinned() // catch up on any app installs/removals that arrived mid-reorder
    }

    /** Swaps [row] with its neighbour, animating both rows into their new places. */
    private fun shift(row: RowView, delta: Int) {
        val i = list.indexOfChild(row)
        val j = i + delta
        if (i < 0 || j < 0 || j >= list.childCount) return
        val other = list.getChildAt(j)
        val rowPkg = row.tag as? String ?: return
        val otherPkg = other.tag as? String ?: return

        // Swap just these two in the saved order, so pins for uninstalled apps keep their places.
        val pinned = Prefs.pinned(this).toMutableList()
        val a = pinned.indexOf(rowPkg)
        val b = pinned.indexOf(otherPkg)
        if (a >= 0 && b >= 0) {
            pinned[a] = otherPkg
            pinned[b] = rowPkg
            Prefs.setPinned(this, pinned)
        }

        // FLIP: remember where both rows are drawn now, move them in the layout, then animate
        // them from the old spot to the new one. The focused row is never detached, so it keeps focus.
        val rowFrom = row.top + row.translationY
        val otherFrom = other.top + other.translationY
        row.animate().cancel()
        other.animate().cancel()
        list.removeViewAt(j)
        list.addView(other, i)
        pinnedKey = keyOf(pinnedEntries())

        val vto = list.viewTreeObserver
        vto.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val obs = list.viewTreeObserver
                if (obs.isAlive) obs.removeOnPreDrawListener(this)
                row.translationY = rowFrom - row.top
                other.translationY = otherFrom - other.top
                row.animate().translationY(0f).setDuration(170).setInterpolator(decelerate).start()
                other.animate().translationY(0f).setDuration(170).setInterpolator(decelerate).start()
                row.requestRectangleOnScreen(Rect(0, 0, row.width, row.height), false)
                return true
            }
        })
    }

    // ---------------------------------------------------------------- continue watching

    private fun refreshContinue() {
        if (!WatchNext.supported()) {
            showContinue(null)
            return
        }
        if (!WatchNext.hasPermission(this)) {
            if (!Prefs.askedTvPermission(this)) {
                Prefs.setAskedTvPermission(this)
                askForTvPermission(fromRow = false)
            } else {
                showPermissionRow()
            }
            return
        }
        val app = applicationContext
        Bg.run {
            val items = WatchNext.query(app)
            Bg.ui { if (!isDestroyed) showContinue(items) }
        }
    }

    private fun askForTvPermission(fromRow: Boolean) {
        if (Build.VERSION.SDK_INT < 23) return
        askFromRow = fromRow
        requestPermissions(arrayOf(WatchNext.PERMISSION), REQ_TV_LISTINGS)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_TV_LISTINGS) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            refreshContinue()
        } else {
            if (askFromRow) {
                Toast.makeText(
                    this,
                    "Not allowed. From a computer: adb shell pm grant $packageName ${WatchNext.PERMISSION}",
                    Toast.LENGTH_LONG
                ).show()
            }
            showPermissionRow()
        }
    }

    private fun showPermissionRow() {
        if (showingPermissionRow) return
        val hadFocus = continueList.hasFocus()
        shownWatch = null
        showingPermissionRow = true
        continueHeader.visibility = View.GONE
        continueList.removeAllViews()
        continueList.addView(RowView(this).apply {
            text = "Allow Continue watching ›"
            setTextSizeSp(16f)
            setOnClickListener { askForTvPermission(fromRow = true) }
        })
        continueList.visibility = View.VISIBLE
        if (hadFocus) continueList.getChildAt(0)?.requestFocus()
    }

    private fun showContinue(items: List<WatchItem>?) {
        if (items.isNullOrEmpty()) {
            if (continueList.hasFocus()) (list.getChildAt(list.childCount - 1) ?: actions.getChildAt(1))?.requestFocus()
            continueHeader.visibility = View.GONE
            continueList.visibility = View.GONE
            continueList.removeAllViews()
            shownWatch = items
            showingPermissionRow = false
            return
        }
        if (items == shownWatch && !showingPermissionRow) return
        shownWatch = items
        showingPermissionRow = false

        val focusedIndex = if (continueList.hasFocus()) continueList.indexOfChild(continueList.focusedChild) else -1
        continueList.removeAllViews()
        for (item in items.take(MAX_ON_HOME)) {
            continueList.addView(watchRow(item))
        }
        if (items.size > MAX_ON_HOME) {
            continueList.addView(RowView(this).apply {
                text = "See all ›"
                setTextSizeSp(16f)
                setOnClickListener { openScreen(Intent(this@MainActivity, ContinueWatchingActivity::class.java)) }
            })
        }
        continueHeader.visibility = View.VISIBLE
        continueList.visibility = View.VISIBLE
        if (focusedIndex >= 0) {
            continueList.getChildAt(minOf(focusedIndex, continueList.childCount - 1))?.requestFocus()
        }
    }

    private fun watchRow(item: WatchItem): RowView = RowView(this).apply {
        text = watchText(item)
        setTextSizeSp(17f)
        maxWidth = dp(620)
        compoundDrawablePadding = dp(10)
        setIcon(this, item.pkg, AppRepo.entry(item.pkg)?.component, continueIconPx)
        setOnClickListener { WatchNext.open(this@MainActivity, item) }
    }

    // ---------------------------------------------------------------- actions

    private fun buildActions() {
        actions.removeAllViews()
        actions.addView(actionRow("Ambient") { openAmbient() })
        actions.addView(actionRow(getString(R.string.all_apps)) {
            openScreen(Intent(this, AllAppsActivity::class.java))
        })
        actions.addView(actionRow("Settings") { openSettings() })
    }

    private fun actionRow(label: String, onClick: () -> Unit) = RowView(this).apply {
        text = label
        setTextSizeSp(16f)
        isLongClickable = false
        setOnClickListener { onClick() }
    }

    // Remote's Menu (three-lines) button opens Ambient from the home screen.
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_MENU && moving == null) {
            openAmbient()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    /** "Ambient Experience" is an ordinary app on Fire TV; found by its label in the cached list. */
    private fun openAmbient() {
        AppRepo.get(this) {
            val entry = AppRepo.findByLabel("Ambient Experience")
            if (entry == null) {
                Toast.makeText(this, "Couldn't find the Ambient Experience app", Toast.LENGTH_SHORT).show()
            } else {
                Launch.app(this, entry.pkg)
            }
        }
    }

    /**
     * On Fire OS 8 the real Settings screen is MainSettingsActivity inside Amazon's launcher.
     * The standard android.settings.SETTINGS intent resolves to CTSDummySettingsHandler there —
     * a compatibility stub that opens nothing — which is why the old button did nothing.
     */
    private fun openSettings() {
        val candidates = listOf(
            Intent().setClassName("com.amazon.tv.launcher", "com.amazon.tv.launcher.ui.MainSettingsActivity"),
            Intent().setClassName("com.amazon.tv.launcher", "com.amazon.tv.launcher.ui.SettingsActivity"),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            val resolved = packageManager.resolveActivity(intent, 0) ?: continue
            if (resolved.activityInfo?.name?.endsWith("CTSDummySettingsHandler") == true) continue
            try {
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (e: RuntimeException) {
                // Not exported / not startable on this firmware: try the next one.
            }
        }
        Toast.makeText(this, "Couldn't open Settings", Toast.LENGTH_SHORT).show()
    }

    // A home screen never "goes back" to anything; Back only cancels a reorder.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (moving != null) stopMoving()
    }

    // ---------------------------------------------------------------- helpers

    private fun setIcon(row: TextView, pkg: String, component: ComponentName?, px: Int) {
        val cached = Icons.cached(pkg, px)
        if (cached != null) {
            row.setCompoundDrawables(iconDrawable(cached, px), null, null, null)
            return
        }
        // Reserve the space first so the text doesn't jump when the icon arrives.
        row.setCompoundDrawables(ColorDrawable(Color.TRANSPARENT).apply { setBounds(0, 0, px, px) }, null, null, null)
        Icons.load(this, pkg, component, px) { bmp ->
            if (bmp != null) row.setCompoundDrawables(iconDrawable(bmp, px), null, null, null)
        }
    }

    private fun iconDrawable(bmp: Bitmap, px: Int): Drawable =
        BitmapDrawable(resources, bmp).apply { setBounds(0, 0, px, px) }

    private fun watchText(item: WatchItem): CharSequence {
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
        return sb
    }

    companion object {
        private const val REQ_TV_LISTINGS = 7
        private const val MAX_ON_HOME = 3
    }
}
