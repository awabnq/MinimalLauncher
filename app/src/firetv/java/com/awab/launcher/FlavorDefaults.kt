package com.awab.launcher

/**
 * Default pinned apps for the Fire TV build. Seeded once on first run — only ones actually
 * installed get pinned. Pin/unpin anything else by holding OK on it in All apps.
 */
internal object FlavorDefaults {
    val PINNED = listOf(
        "com.netflix.ninja",               // Netflix
        "com.amazon.firetv.youtube",       // YouTube (Fire TV build)
        "com.stremio.one",                 // Stremio
        "com.amazon.firebat",              // Prime Video (Fire OS 8)
        "com.apple.atve.amazon.appletv"    // Apple TV (Fire TV build)
    )
}
