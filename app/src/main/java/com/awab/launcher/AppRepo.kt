package com.awab.launcher

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast

data class AppEntry(
    val pkg: String,
    val label: String,
    val component: ComponentName,
    val leanback: Boolean
)

/**
 * The installed-app list, loaded once in the background and kept in memory.
 *
 * The home screen, All apps and the Ambient shortcut all read from this, so the package manager
 * is queried once per change instead of every time a screen opens. It's refreshed when apps are
 * installed, updated or removed (see [App]). All callbacks arrive on the main thread.
 */
object AppRepo {
    @Volatile
    private var apps: List<AppEntry>? = null
    private var byPkg: Map<String, AppEntry> = emptyMap()

    // Main-thread state.
    private var loading = false
    private var generation = 0
    private val pending = ArrayList<(List<AppEntry>) -> Unit>()
    private val listeners = LinkedHashSet<() -> Unit>()
    private var appContext: Context? = null
    private val reload = Runnable { appContext?.let { get(it) { notifyChanged() } } }

    fun cached(): List<AppEntry>? = apps

    fun entry(pkg: String): AppEntry? = byPkg[pkg]

    fun prefetch(ctx: Context) = get(ctx) {}

    /** Delivers the app list on the main thread, loading it in the background if needed. */
    fun get(ctx: Context, cb: (List<AppEntry>) -> Unit) {
        apps?.let { cb(it); return }
        pending.add(cb)
        if (loading) return
        loading = true
        val app = ctx.applicationContext
        appContext = app
        val gen = generation
        Bg.run {
            val result = query(app)
            Bg.ui {
                loading = false
                if (gen != generation) {
                    // Invalidated while loading: throw this result away and load again.
                    val again = ArrayList(pending)
                    pending.clear()
                    again.forEach { get(app, it) }
                    return@ui
                }
                apps = result
                byPkg = result.associateBy { it.pkg }
                val callbacks = ArrayList(pending)
                pending.clear()
                callbacks.forEach { it(result) }
            }
        }
    }

    /** Called when packages change. Debounced, since an update fires removed + added + replaced. */
    fun invalidate(ctx: Context) {
        appContext = ctx.applicationContext
        generation++
        apps = null
        Bg.main.removeCallbacks(reload)
        Bg.main.postDelayed(reload, 400)
    }

    fun addListener(l: () -> Unit) { listeners.add(l) }
    fun removeListener(l: () -> Unit) { listeners.remove(l) }
    private fun notifyChanged() = ArrayList(listeners).forEach { it() }

    fun findByLabel(label: String): AppEntry? =
        apps?.firstOrNull { it.label.equals(label, ignoreCase = true) }

    private fun query(ctx: Context): List<AppEntry> {
        val pm = ctx.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 23) PackageManager.MATCH_ALL else 0
        val found = LinkedHashMap<String, AppEntry>()
        for ((category, leanback) in listOf(
            Intent.CATEGORY_LEANBACK_LAUNCHER to true,
            Intent.CATEGORY_LAUNCHER to false
        )) {
            val matches = try {
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), flags)
            } catch (e: RuntimeException) {
                emptyList()
            }
            for (ri in matches) {
                val ai = ri.activityInfo ?: continue
                val pkg = ai.packageName
                if (pkg == ctx.packageName || found.containsKey(pkg)) continue
                val label = ri.loadLabel(pm)?.toString()?.trim().orEmpty().ifEmpty { pkg }
                found[pkg] = AppEntry(pkg, label, ComponentName(pkg, ai.name), leanback)
            }
        }
        return found.values.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.label })
    }
}

/** Starting apps. */
object Launch {
    fun app(ctx: Context, pkg: String) {
        val entry = AppRepo.entry(pkg)
        val intent = if (entry != null) {
            // Launch the exact component we already resolved: no extra package-manager lookup.
            Intent(Intent.ACTION_MAIN)
                .addCategory(if (entry.leanback) Intent.CATEGORY_LEANBACK_LAUNCHER else Intent.CATEGORY_LAUNCHER)
                .setComponent(entry.component)
        } else {
            ctx.packageManager.getLeanbackLaunchIntentForPackage(pkg)
                ?: ctx.packageManager.getLaunchIntentForPackage(pkg)
        }
        if (intent == null) {
            Toast.makeText(ctx, "Can't open $pkg", Toast.LENGTH_SHORT).show()
            return
        }
        start(ctx, intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED), pkg)
    }

    fun start(ctx: Context, intent: Intent, what: String): Boolean = try {
        ctx.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Can't open $what", Toast.LENGTH_SHORT).show()
        false
    } catch (e: SecurityException) {
        Toast.makeText(ctx, "Can't open $what", Toast.LENGTH_SHORT).show()
        false
    }
}
