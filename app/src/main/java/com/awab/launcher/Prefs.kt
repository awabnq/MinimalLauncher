package com.awab.launcher

import android.content.Context
import android.content.SharedPreferences

/**
 * The ordered list of pinned apps, plus a couple of one-time flags.
 * Kept in memory after the first read; all access is from the main thread.
 */
object Prefs {
    private const val FILE = "launcher"
    private const val KEY_PINNED = "pinned"
    private const val KEY_SEEDED = "seeded"
    private const val KEY_ASKED_TV = "asked_tv_listings"

    // Pinned the first time the launcher runs (only those that are installed). Pin/unpin more
    // from All apps by holding OK on an app. The actual package names differ between the firetv
    // and androidtv build flavors — see each flavor's FlavorDefaults.kt.
    private val DEFAULTS = FlavorDefaults.PINNED

    private var pinnedCache: List<String>? = null

    private fun sp(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun pinned(ctx: Context): List<String> {
        pinnedCache?.let { return it }
        val sp = sp(ctx)
        if (!sp.getBoolean(KEY_SEEDED, false)) {
            val pm = ctx.packageManager
            val seeded = DEFAULTS.filter {
                pm.getLeanbackLaunchIntentForPackage(it) != null || pm.getLaunchIntentForPackage(it) != null
            }
            sp.edit().putString(KEY_PINNED, seeded.joinToString("\n")).putBoolean(KEY_SEEDED, true).apply()
        }
        val list = sp.getString(KEY_PINNED, "").orEmpty()
            .split('\n').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        pinnedCache = list
        return list
    }

    fun setPinned(ctx: Context, list: List<String>) {
        val copy = list.distinct()
        pinnedCache = copy
        sp(ctx).edit().putString(KEY_PINNED, copy.joinToString("\n")).apply()
    }

    fun isPinned(ctx: Context, pkg: String) = pinned(ctx).contains(pkg)

    /** Returns true if the app is now pinned, false if it was unpinned. */
    fun toggle(ctx: Context, pkg: String): Boolean {
        val list = pinned(ctx).toMutableList()
        val nowPinned = if (list.remove(pkg)) false else { list.add(pkg); true }
        setPinned(ctx, list)
        return nowPinned
    }

    fun askedTvPermission(ctx: Context) = sp(ctx).getBoolean(KEY_ASKED_TV, false)

    fun setAskedTvPermission(ctx: Context) {
        sp(ctx).edit().putBoolean(KEY_ASKED_TV, true).apply()
    }
}
