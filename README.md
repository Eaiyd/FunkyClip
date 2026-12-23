# FunkyClip (Step 1)

On-device YouTube clipper built with **Kotlin**, **Jetpack Compose**, and **youtubedl-android (yt-dlp + FFmpeg)**. No server, no paid APIs.

## Current Build Scope: Step 1
- Paste a YouTube link (validates `youtube.com` / `youtu.be` URLs)
- Fetch and show thumbnail, title, channel, duration, and free storage
- Pick **manual start and end times** (`-5s` / `+5s` steppers or tap to type `MM:SS`, 15–90s)
- Download only that section to **Downloads/FunkyClip** with audio via a Foreground Service + Cancel button
- **Play Clip** button to verify video + sound right after download
- **App Settings**: update `yt-dlp`, clean temp files, view/copy error log, view Android version & CPU architecture (ABI)

## How to Build & Download the APK on Your Phone
1. Create a new **Public** repository on GitHub named `FunkyClip`.
2. Upload all files from this folder (including the hidden `.github/workflows/build-apk.yml` file).
3. Open the **Actions** tab on GitHub.
4. Tap **Build FunkyClip APK** → **Run workflow** (or push to `main`).
5. Wait until you see the green checkmark (~4–8 minutes on the first build).
6. Tap the completed workflow run → scroll to **Artifacts** → tap **funkyclip-step1-debug-apk** to download the `.zip`.
7. Extract the `.zip` on your phone (using Files or ZArchiver) and tap the `.apk` file to install it (allow "Install unknown apps" when Android asks).

## Known Upstream Note
`io.github.junkfood02.youtubedl-android:ffmpeg:0.18.1` has an open upstream issue ([#369](https://github.com/yausername/youtubedl-android/issues/369)) where `libc++_shared.so` may be missing inside the FFmpeg AAR on some devices. If you see a `libc++_shared.so` error in FunkyClip's Error Log, copy and share it so we can fix it right away.

## Roadmap (After Step 1 Test)
- Step 2: Most-replayed suggestions & timeline heatmap
- Step 3: Multiple clips (no fixed limit; test 3, 7, 15)
- Step 4: 9:16 centre-crop option, per-clip retry, Share-to-App from YouTube
