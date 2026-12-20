# Minimal Launcher (Fire TV / Android TV)

A text-list home screen: wallpaper, clock top-right, pinned apps and Continue watching on the
left, Ambient / All apps / Settings bottom-right. No ads, no recommendations, no network, no
third-party libraries.

## Two flavors: Fire TV and stock Android TV
One codebase, two build flavors — everything (UI, animations, Watch Next, performance work) is
shared. The only difference is which package names get pinned by default, because a few of these
apps ship under different package names on Fire OS vs. stock Android TV / Google TV:

| App | Fire TV build | Android TV build |
|---|---|---|
| YouTube | `com.amazon.firetv.youtube` | `com.google.android.youtube.tv` |
| Prime Video | `com.amazon.firebat` | `com.amazon.avod.thirdpartyclient` |
| Apple TV | `com.apple.atve.amazon.appletv` | `com.apple.atve.androidtv.appletv` |
| Netflix / Stremio | same package on both | same package on both |

(Netflix's and Stremio's package names were verified directly against this stick; the Android TV
ones above are taken from the actual published Android TV builds on APKMirror/Google Play, not
guessed.) The icon assets are unaffected — `Icons.kt` maps the Android TV package name onto the
existing icon file, so there's no duplicate artwork to keep in sync.

Everything else works identically on any Android TV device: the home-screen takeover, Watch Next,
and the `Settings.ACTION_SETTINGS` fallback are all stock Android TV APIs. The `MainSettingsActivity`
component it tries first is Fire-OS-only; on a real Android TV box it just won't resolve and the
code falls straight through to the generic settings intent, which isn't broken there the way it is
on Fire OS.

## Build and install (use the release build)
1. Open this folder in Android Studio and let it sync.
2. **Build Variants** panel (View > Tool Windows > Build Variants): set `app` to **firetvRelease**
   for the Fire TV Stick, or **androidtvRelease** for a stock Android TV / Google TV device.
   Both are signed with your debug key. The `firetv` flavor keeps the original `com.awab.launcher`
   application ID, so it installs straight over what's already on the stick; `androidtv` uses
   `com.awab.launcher.androidtv`, so you can have both installed at once (handy for testing on the
   stick with a second device, or side by side in an emulator).
3. Press Run ▶ with the device connected (`adb connect <device-ip>:5555`), or
   Build > Build APK(s) and `adb install -r app/<flavor>/release/app-<flavor>-release.apk`
   (e.g. `app/firetv/release/app-firetv-release.apk`).
   Use a full Run/install, not "Apply Changes" — asset changes (icons, wallpaper) need a reinstall.
4. Optional, but makes it noticeably snappier from the first launch: compile it ahead of time.
   ```
   adb shell cmd package compile -m speed -f com.awab.launcher          # firetv flavor
   adb shell cmd package compile -m speed -f com.awab.launcher.androidtv  # androidtv flavor
   ```
   Sideloaded apps start out interpreted/JIT-compiled; this compiles everything up front.
   Re-run it after each reinstall.

Command line equivalent: `./gradlew assembleFiretvRelease` or `./gradlew assembleAndroidtvRelease`.

Why release: a debug build is "debuggable", and Android disables most compiler optimisations
for debuggable apps — visible as jank on modest Android TV hardware. The release build is also
shrunk and optimised by R8.

## Use it as your home screen
Map a remote button (or an app like Home on Fire) to open Minimal Launcher; Amazon's home and
Alexa home theater stay untouched.

## Continue watching (Android TV "Watch Next")
Reads the system Watch Next list (`TvContract.WatchNextPrograms`) — the same list Projectivy
and Google's launcher use. Apps such as Stremio and Nuvio publish their in-progress titles there
themselves, so there's nothing to link or configure.

- On first launch the launcher asks for permission to read TV listings. Allow it.
- If you declined, or the dialog never appeared, the home screen shows
  "Allow Continue watching ›" — select it to ask again, or grant it from a computer:
  ```
  adb shell pm grant com.awab.launcher android.permission.READ_TV_LISTINGS
  ```
- Up to 3 titles show on the home screen (newest first); "See all ›" opens the full list.
- Selecting a title opens it using the deep link the app itself stored; if that fails, it just
  opens the app.
- Entries from uninstalled apps are skipped. If an app doesn't show up here, it isn't writing to
  Watch Next — it won't show in Projectivy's row either.

## Settings button
On Fire OS 8 the standard "open settings" intent goes to a compatibility stub
(`CTSDummySettingsHandler`) that opens nothing, which is why the old button did nothing. It now
opens Fire OS's real Settings screen, `com.amazon.tv.launcher/.ui.MainSettingsActivity`, with the
older `SettingsActivity` and the standard intent as fallbacks.
If a home-button redirect app pulls you straight back out of Settings, add Amazon's launcher
settings screen to that app's exceptions.

## Selection and animations
- Home screen: the selection is a thin line to the left of the item ( `| YouTube` ). Moving
  focus shrinks the old line and grows the new one in the direction you moved, while the
  text slides a few dp right and brightens; everything else rests dimmed.
- Reordering (hold OK on a pinned app): the line turns teal and thicker; Up/Down moves the app
  and both rows glide into their new spots; OK or Back drops it.
- All apps: the focused app grows slightly, its name brightens, and a short bar slides in under
  it from the side you came from.
- All apps / Continue watching fade in and out.

## Performance notes (what was done and why)
Target hardware: MediaTek MT8696T (4× Cortex-A55, 2 GHz), PowerVR GE9215 GPU, 2 GB RAM,
Fire OS 8 (Android 11).
- **Nothing slow on the UI thread.** The app list, icons, wallpaper decode, font loading and the
  Watch Next query all run on one background thread; the UI only receives finished results.
- **Work starts before the first frame.** The Application class kicks off wallpaper, font and
  app-list loading as soon as the process starts.
- **App list cached in memory**, refreshed only when apps are installed/updated/removed
  (package broadcasts, debounced). Opening All apps no longer re-queries the package manager.
- **Icons are pre-rendered once per size** with repeated 2× downscaling. This also fixes the
  jagged icons: drawing a 256 px PNG into a ~52 px slot in one bilinear step skips most source
  pixels and leaves stair-stepped edges. All-apps icons are pre-rendered a moment after the
  home screen appears, so that screen opens fully populated.
- **Wallpaper**: resized to exactly 1920×1080, decoded once and shared by all screens as a
  hardware (GPU-only) bitmap — no Java-heap copy, no per-screen re-decode. Larger replacement
  images are subsampled while decoding.
- **Less overdraw**: no container backgrounds; the window's own background is dropped once the
  wallpaper is on screen; the All apps dimming is a colour filter on the wallpaper rather than a
  second full-screen layer.
- **Cheap animations**: only view properties and a single row's onDraw are animated; rows report
  no overlapping rendering, so fading them doesn't need offscreen buffers.
- **No needless rebuilds**: returning from an app doesn't rebuild the home list (and keeps focus
  where you left it) unless pins or installed apps actually changed. Pin/unpin in All apps
  updates just that one label.
- **Memory pressure**: when Fire OS asks (`onTrimMemory`), the large All-apps icons are dropped
  first, which makes it less likely the launcher is killed while you watch something.
- **No network code at all** (the Trakt integration was removed), and no third-party libraries.

## Wallpaper
`app/src/main/assets/wallpaper.jpg` (currently 1920×1080). Replace it and rebuild; ideally
export at 1920×1080. If the file is missing, the gradient in `res/drawable/wallpaper.xml` shows.

## Icons
Drop a PNG named `<package name>.png` into `app/src/main/assets/icons/` and rebuild; it replaces
that app's icon everywhere. Square, transparent background, ~256 px is ideal. Apps without one
keep their normal icon.

If the same app ships under a different package name on another platform (as YouTube and Apple TV
do between Fire TV and Android TV — see the flavor table above), add an entry to `Icons.ALIASES`
instead of a duplicate PNG; it just points the new package name at the existing asset file.

Bundled: Netflix (`com.netflix.ninja`), YouTube (`com.amazon.firetv.youtube`, aliased from
`com.google.android.youtube.tv`), Prime Video (`com.amazon.firebat` for Fire TV,
`com.amazon.avod.thirdpartyclient` for Android TV, plus one older Prime Video package name), Apple
TV (`com.apple.atve.amazon.appletv`, aliased from `com.apple.atve.androidtv.appletv`), Stremio
(`com.stremio.one`), TiviMate (`ar.tvplayer.tv`), Sparkle TV (`se.hedekonsult.sparkle`), Nuvio
(`com.nuvio.tv`).

To find any app's real package name, open it on the stick and run:
```
adb shell dumpsys activity activities | grep mResumedActivity
```

## Font
Google Sans Flex (regular), OFL-licensed — `assets/fonts/OFL-google-sans-flex.txt`.
Set `Fonts.ENABLED = false` in `Fonts.kt` for the system font.

## All apps
Two sideways rows, A–Z: "Apps" and "Amazon" (packages starting with `com.amazon`, except those
listed in `amazonExceptions` in `AllAppsActivity.kt`, e.g. YouTube's Fire TV build).
Hold OK on an app to pin / unpin it (pinned apps show ★).

## Ambient
The Ambient button (or the remote's Menu button on the home screen) opens the installed
"Ambient Experience" app, found by name in the cached app list.

## Customize
- Default pins for a fresh install: `DEFAULTS` in `Prefs.kt`.
- Sizes: home rows 21sp with 26dp icons (`MainActivity.kt`), icon sizes in `App.kt`.
- Accent colour for reorder mode, line width, animation speed: constants in `RowView.kt`.

## License
The source code is released under the [MIT License](LICENSE).

The MIT License does not cover these bundled assets:
- **App icons** in `app/src/main/assets/icons/`: these are the logos of the apps they stand for
  (Netflix, Prime Video, YouTube, Apple TV and others), and they remain the trademarks of their
  owners. They are included only so the launcher shows recognisable icons.
- **Wallpaper** (`app/src/main/assets/wallpaper.jpg`): not covered by this license. Replace it
  with your own if you redistribute the app.
- **Google Sans Flex** font (`app/src/main/assets/fonts/`): licensed under the SIL Open Font
  License, included as `OFL-google-sans-flex.txt`.
