# TubeTV Browser for Android TV

A fast, TV-first Android TV browser powered by **Mozilla GeckoView + uBlock Origin**, built for channel-style tube browsing, smooth full-engine video playback (plus optional fullscreen Media3 ExoPlayer with D-pad quality switching), and customizable Fanboy / EasyList / custom filter list adblocking.

## Download APK (Always Up-to-Date)

Pick the APK matching your Android TV device architecture (automatically rebuilt and updated on every push to `main`):

- **64-bit Android TV (NVIDIA Shield, Google TV Streamer, newer 4K TVs):**
  https://github.com/romelamindefault/tube-tv-browser/releases/download/latest/TubeTV-arm64-v8a-latest.apk
- **32-bit Android TV (Chromecast with Google TV, budget TV sticks/boxes):**
  https://github.com/romelamindefault/tube-tv-browser/releases/download/latest/TubeTV-armeabi-v7a-latest.apk
- **All Release Assets & SHA256 Checksums:**
  https://github.com/romelamindefault/tube-tv-browser/releases/tag/latest

## Features

- **Mozilla GeckoView Engine (No System WebView):** Full Gecko media stack with hardware decoding, MSE/HLS/DASH video playback, 4K screen reporting, and automatic popup/popunder blocking.
- **Built-in uBlock Origin + Custom Filter Lists:** Pre-loaded with **uBlock Core**, **EasyList**, **EasyPrivacy**, **Fanboy's Annoyance List**, and **Peter Lowe's**, plus Top Bar → **Settings** (or **AdBlock**) to add any custom filter list URL (Fanboy, OISD, hosts, ABP) or manual rules.
- **Channel Guide Homepage & Quick Zapping:** Open directly to your channel grid to **Watch**, **Add**, **Edit**, **Delete**, or **Import** channels, and zap channels anytime with `CH+` / `CH-`.
- **TV Remote Mouse Cursor by Default:** Classic mouse arrow cursor driven by D-pad with edge scrolling, clickable top-left **Menu** button, and instant return to the Channel Homepage on `Back`.
- **Highest Quality by Default + D-pad Picker:** Optional fullscreen Media3 ExoPlayer forces highest available bitrate/resolution by default with D-pad quality selection.

## Installing on Android TV

```bash
# For 64-bit devices (Shield / Google TV Streamer):
adb install -r TubeTV-arm64-v8a-latest.apk

# For 32-bit devices (Chromecast with Google TV / sticks):
adb install -r TubeTV-armeabi-v7a-latest.apk
```
