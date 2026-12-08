# TubeTV Browser for Android TV

A fast, TV-first Android TV browser built for channel-style tube browsing, highest-quality default video playback with remote D-pad quality selection, and multi-layer site & video adblocking.

## Download APK (Always Up-to-Date)

Download the latest release APK directly from GitHub Releases (automatically rebuilt and updated on every push to `main`):

- **Direct APK Download:** https://github.com/romelamindefault/tube-tv-browser/releases/download/latest/TubeTV-latest.apk
- **Release Page & Checksum:** https://github.com/romelamindefault/tube-tv-browser/releases/tag/latest

## Features

- **Channel-Style Browsing:** Numbered TV channel rail (`01`, `02`, ...) with `CH+` / `CH-` wrap-around zapping, on-screen channel banner, custom channel editor, and bulk `Name | URL` import.
- **Highest Quality by Default + D-pad Picker:** Automatically detects `.m3u8` (HLS), `.mpd` (DASH), and `.mp4` streams and launches fullscreen Media3 ExoPlayer at the maximum available resolution/bitrate. Press `DPAD_CENTER` -> **Quality** to switch resolutions manually with your remote.
- **Fast Site & Video AdBlocker:** Lock-free request filtering with EasyList/ABP/Hosts syntax support, popunder suppression (`window.open` + `onCreateWindow`), cosmetic CSS hiding, and synthetic empty VAST responses for pre-roll video ad tags so players don't hang. Add custom filter list URLs or manual rules anytime.
- **TV Remote Controls:** Smooth accelerated D-pad Virtual Cursor with edge auto-scrolling, top-edge focus handoff to the Top Bar, Focus Mode toggle, and optional auto-clear browsing data on exit.

## Installing on Android TV

### Option 1: Sideload via ADB
```bash
adb install -r TubeTV-latest.apk
```

### Option 2: Direct on Android TV
1. Open the **Downloader** app (or any TV browser) on your Android TV.
2. Enter: `https://github.com/romelamindefault/tube-tv-browser/releases/download/latest/TubeTV-latest.apk`
3. Install the downloaded APK. Because all automated builds share the same persistent release signing key and increment `versionCode`, future updates install cleanly right over the previous version.
