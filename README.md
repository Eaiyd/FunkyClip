# FunkyClip v1.0.0

Complete on-device YouTube clipper built with **Kotlin**, **Jetpack Compose (Material 3 Dark-First)**, and **youtubedl-android (`yt-dlp` + FFmpeg)**. Zero servers, zero paid APIs.

## Features (All 5 Screens)
1. **Home**: Paste a link or **Share directly from the YouTube app** (auto-fills & fetches). Shows 16:9 thumbnail, duration badge, title, channel, free storage, and replay data availability pill.
2. **Clip Settings**: Unlimited clip count input (with `3, 5, 7, 15` quick chips), 15–90s slider (with `15s, 30s, 45s, 60s, 90s` chips), side-by-side visual **Original 16:9** vs. **Center-crop 9:16** toggle cards, and inline capacity warnings.
3. **Clip List**: Cyan **Most Replayed** area chart heatmap with Ember clip highlight blocks, `+ Add Clip`, delete, `-5s / +5s` steppers (haptic ticks), tap-to-edit `MM:SS` dialog, and live overlap / bounds validation.
4. **Download Progress**: Sequential foreground-service queue with notification + Cancel button, per-clip progress bars, **Play Clip** button for finished MP4s, individual **Retry Clip**, expandable raw error details, and inline **Update yt-dlp** banner when YouTube blocks a request.
5. **App Settings**: `yt-dlp` version + last updated timestamp + updater, storage & temp file cleanup, scrollable/copyable error log, and Android version + CPU ABI readout.

## Build & Download APK
1. Open the **Actions** tab → **Build FunkyClip APK** → latest green run.
2. Download the **`funkyclip-debug-apk`** artifact `.zip`.
3. Extract it on your phone and tap the `.apk` to install.
