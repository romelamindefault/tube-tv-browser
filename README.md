# TubeTV Browser for Android TV

A fast, TV-first Android TV browser powered by **Mozilla GeckoView + uBlock Origin**, built for channel-style tube browsing, highest-quality default playback in our native Media3 ExoPlayer (with D-pad quality switching), and customizable Fanboy / EasyList / custom filter list adblocking.

## Download APK (Single Universal Build — Android 7.0+)

One universal APK supports all Android 7.0+ TVs and streaming boxes (both 32-bit `armeabi-v7a` and 64-bit `arm64-v8a`), automatically rebuilt on every push to `main`:

- **Direct APK Download:** https://github.com/romelamindefault/tube-tv-browser/releases/download/latest/TubeTV-latest.apk
- **Release Page & SHA256 Checksum:** https://github.com/romelamindefault/tube-tv-browser/releases/tag/latest

## Features

- **Mozilla GeckoView Engine (No System WebView):** Full Gecko engine with hardware decoding, MSE/HLS/DASH playback, and automatic popup/popunder blocking.
- **Native Media3 ExoPlayer (Highest Resolution by Default):** Automatically intercepts video streams (`webRequest` + page configs + `play` events) and launches fullscreen Media3 ExoPlayer forcing maximum available resolution/bitrate from the first frame, with D-pad **Quality** switching and a **Fix Colors (Texture)** toggle for Android 7–9 TV GPUs.
- **Built-in uBlock Origin + Custom Filter Lists:** Pre-loaded with **uBlock Core**, **EasyList**, **EasyPrivacy**, **Fanboy's Annoyance List**, and **Peter Lowe's**, plus Top Bar → **Settings** (or **AdBlock**) to add any custom filter list URL (Fanboy, OISD, hosts, ABP) or manual rules.
- **Channel Guide Homepage & Quick Zapping:** Open directly to your channel grid to **Watch**, **Add**, **Edit**, **Delete**, or **Import** channels, and zap channels anytime with `CH+` / `CH-`.
- **TV Remote Mouse Cursor by Default:** Classic mouse arrow cursor driven by D-pad with edge scrolling, clickable top-left **Menu** button, and instant return to the Channel Homepage on `Back`.

## Installing on Android TV

```bash
adb install -r TubeTV-latest.apk
```
