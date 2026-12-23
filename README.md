# Tirth & Shreya Marriage — Android App

Smooth native Android WebView app wrapping [Tirth & Shreya Marriage](https://tirthshreya.onrender.com/) (Wedding Photo Gallery & Face Finder) plus a dark-glassmorphic APK download landing page for Vercel.

## Features
- **Live Website Sync:** Wraps `https://tirthshreya.onrender.com/` so future web updates reflect automatically in the app.
- **Native Swipeable Fullscreen Viewer:** Tap any photo to open a hardware-accelerated `ViewPager2` viewer with pinch-to-zoom, double-tap zoom, swipe-down dismiss, and 90° rotation.
- **Fast Caching:** In-memory LRU + 150 MB disk cache with EXIF orientation support and background prefetching of adjacent photos.
- **Direct Gallery Save & Share:** Saves full-resolution photos to `Pictures/TirthShreya` and supports native Android sharing.
- **Live Selfie Camera:** Clean runtime `CAMERA` permission handling for face matching.
- **Branded `T&S` Splash & Icon:** Matches the `#0b0d14` dark theme with purple-magenta (`#7c5cff` → `#e65cff`) accents and a Render cold-start wake-up hint.

## Download APK
- **Vercel Download Page:** https://tirth-shreya-app.vercel.app
- **Direct APK in Repo:** `TirthShreyaMarriage.apk` (6.26 MB, Android 7.0+ / API 24–36).

## Project Structure
- `app/` — Android app source code (Kotlin, AGP 9.0, Gradle 9.1, targetSdk 36)
- `web/` — Vercel APK download landing page (`index.html`, `vercel.json`, `TirthShreyaMarriage.apk`)

## Build Locally
```bash
gradle assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`
