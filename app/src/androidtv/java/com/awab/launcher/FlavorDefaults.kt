package com.awab.launcher

/**
 * Default pinned apps for stock Android TV / Google TV. Same five apps as the Fire TV build, but
 * three of them ship under different package names off Fire OS — verified against the actual
 * Android TV builds on APKMirror/Google Play rather than guessed:
 *   - YouTube:     com.google.android.youtube.tv (Fire TV's build is com.amazon.firetv.youtube)
 *   - Prime Video: com.amazon.avod.thirdpartyclient (the Play Store Android TV build; Fire OS 8
 *                  on this device identifies itself as com.amazon.firebat instead)
 *   - Apple TV:    com.apple.atve.androidtv.appletv (Fire TV's build is …atve.amazon.appletv)
 * Seeded once on first run — only ones actually installed get pinned. Pin/unpin anything else by
 * holding OK on it in All apps.
 */
internal object FlavorDefaults {
    val PINNED = listOf(
        "com.netflix.ninja",                  // Netflix (same package on every TV platform)
        "com.google.android.youtube.tv",      // YouTube (Android TV build)
        "com.stremio.one",                    // Stremio
        "com.amazon.avod.thirdpartyclient",   // Prime Video (Android TV / Google TV build)
        "com.apple.atve.androidtv.appletv"    // Apple TV (Android TV build)
    )
}
