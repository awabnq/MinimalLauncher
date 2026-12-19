package com.awab.launcher

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.tv.TvContract
import android.os.Build
import android.provider.BaseColumns

data class WatchItem(
    val id: Long,
    val pkg: String,
    val title: String,
    val subtitle: String,
    val progress: Int, // 1..99, or -1 when the app didn't report a position
    val intentUri: String?,
    val engagedAt: Long
)

/**
 * Continue Watching from Android TV's own "Watch Next" list (TvContract.WatchNextPrograms) —
 * the same system list Projectivy and Google's launcher read. Apps like Stremio and Nuvio write
 * their in-progress titles there themselves, so no account linking or network is involved.
 *
 * Reading other apps' entries needs the READ_TV_LISTINGS runtime permission. With it, the
 * provider returns every app's searchable Watch Next rows; without it, only this app's own (none).
 * The provider rejects custom selections and sort orders from ordinary apps, so this asks for all
 * rows and filters/sorts them here (the list is small — dozens of rows at most).
 */
object WatchNext {
    const val PERMISSION = "android.permission.READ_TV_LISTINGS"

    fun supported() = Build.VERSION.SDK_INT >= 26

    fun hasPermission(ctx: Context) =
        Build.VERSION.SDK_INT < 23 || ctx.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Background thread only. Null = the list isn't available (no provider or no permission). */
    fun query(ctx: Context): List<WatchItem>? {
        if (!supported()) return null
        val cursor: Cursor = try {
            ctx.contentResolver.query(TvContract.WatchNextPrograms.CONTENT_URI, null, null, null, null)
        } catch (e: SecurityException) {
            null
        } catch (e: RuntimeException) {
            null // provider missing or rejected the query on this firmware
        } ?: return null

        val pm = ctx.packageManager
        val installed = HashMap<String, Boolean>()
        val seen = HashSet<String>()
        val out = ArrayList<WatchItem>()
        cursor.use { c ->
            val iId = c.getColumnIndex(BaseColumns._ID)
            val iPkg = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_PACKAGE_NAME)
            val iTitle = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_TITLE)
            val iEpTitle = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_EPISODE_TITLE)
            val iSeason = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_SEASON_DISPLAY_NUMBER)
            val iEpisode = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_EPISODE_DISPLAY_NUMBER)
            val iIntent = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_INTENT_URI)
            val iPos = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_LAST_PLAYBACK_POSITION_MILLIS)
            val iDur = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_DURATION_MILLIS)
            val iEngaged = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_LAST_ENGAGEMENT_TIME_UTC_MILLIS)
            val iBrowsable = c.getColumnIndex(TvContract.WatchNextPrograms.COLUMN_BROWSABLE)
            if (iPkg < 0 || iTitle < 0) return emptyList()

            while (c.moveToNext()) {
                if (iBrowsable >= 0 && !c.isNull(iBrowsable) && c.getInt(iBrowsable) == 0) continue
                val pkg = c.getString(iPkg) ?: continue
                val title = c.getString(iTitle)?.trim().orEmpty()
                if (title.isEmpty()) continue
                // Skip leftovers from apps that have since been uninstalled.
                val ok = installed.getOrPut(pkg) {
                    try { pm.getApplicationInfo(pkg, 0); true } catch (e: PackageManager.NameNotFoundException) { false }
                }
                if (!ok) continue

                val season = str(c, iSeason)
                val episode = str(c, iEpisode)
                val epTitle = str(c, iEpTitle)
                val subtitle = buildString {
                    if (season != null && episode != null) append("S").append(season).append(" E").append(episode)
                    else if (episode != null) append("E").append(episode)
                    if (epTitle != null && !epTitle.equals(title, ignoreCase = true)) {
                        if (isNotEmpty()) append(" · ")
                        append(epTitle)
                    }
                }
                if (!seen.add("$pkg|$title|$subtitle")) continue

                val pos = long(c, iPos)
                val dur = long(c, iDur)
                val progress = if (pos > 0 && dur > 0) ((pos * 100) / dur).toInt().coerceIn(1, 99) else -1
                out.add(
                    WatchItem(
                        id = if (iId >= 0) c.getLong(iId) else out.size.toLong(),
                        pkg = pkg,
                        title = title,
                        subtitle = subtitle,
                        progress = progress,
                        intentUri = str(c, iIntent),
                        engagedAt = long(c, iEngaged)
                    )
                )
            }
        }
        out.sortByDescending { it.engagedAt }
        return out
    }

    private fun str(c: Cursor, i: Int): String? =
        if (i < 0 || c.isNull(i)) null else c.getString(i)?.trim()?.takeIf { it.isNotEmpty() }

    private fun long(c: Cursor, i: Int): Long =
        if (i < 0 || c.isNull(i)) 0L else try { c.getLong(i) } catch (e: RuntimeException) { 0L }

    /** Opens the title in its app using the deep link the app itself stored; falls back to the app. */
    fun open(ctx: Context, item: WatchItem) {
        val uri = item.intentUri
        if (uri != null) {
            try {
                val intent = Intent.parseUri(uri, Intent.URI_INTENT_SCHEME)
                intent.selector = null
                // Never forward URI permission grants from a stored link.
                intent.flags = intent.flags and (
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or
                        Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
                    ).inv()
                // Keep a bare link (e.g. "stremio://...") inside the app that published it.
                if (intent.component == null && intent.`package` == null) intent.setPackage(item.pkg)
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(intent)
                return
            } catch (e: Exception) {
                // Malformed or stale link: fall through to just opening the app.
            }
        }
        Launch.app(ctx, item.pkg)
    }
}
