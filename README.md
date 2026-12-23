# Tirth & Shreya Marriage — Android App

[![Download APK](https://img.shields.io/badge/Download%20APK-v1.2.0%20(6.29%20MB)-7c5cff?style=for-the-badge&logo=android&logoColor=white)](https://tirth-shreya-app.vercel.app/TirthShreyaMarriage.apk)
[![App Download Page](https://img.shields.io/badge/Open%20Download%20Page-Vercel-e65cff?style=for-the-badge)](https://tirth-shreya-app.vercel.app)

Smooth native Android WebView app wrapping [Tirth & Shreya Marriage](https://tirthshreya.onrender.com/) (Wedding Photo Gallery & Face Finder) plus a dark-glassmorphic APK download landing page for Vercel.

## Features (v1.2.0)
- **All 8,558 Photos (Uncropped 2-Column Gallery):** Tap **All 8,558 Photos** to browse every single photo across all 18 folders with `fitCenter` framing (no cropped faces/sides!), auto-infinite scroll, fast `w400` → `w1600` fallback loading, and per-card retry.
- **Working Footer `Save` Button Everywhere:** Every photo card footer (native gallery & web view) and fullscreen viewer saves directly to `Pictures/TirthShreya` with automatic fallback if the server is waking up.
- **Seamless 1 → 8,558 Swipe Viewer:** Native `ViewPager2` fullscreen viewer automatically fetches the next batch (`limit=120`) as you swipe, with pinch-to-zoom, double-tap zoom, swipe-down dismiss, and 90° rotation (great for sideways camera photos).
- **Live Selfie Face Finder & Auto Sync:** Keeps `https://tirthshreya.onrender.com/` live inside the app so all 26,399 indexed faces and future web updates work seamlessly.
- **Fast Caching:** In-memory LRU + 250 MB disk cache + first-page API cache with EXIF orientation support and adjacent-photo prefetching.
- **Direct Gallery Save & Share:** Saves full-resolution photos to `Pictures/TirthShreya` and supports native Android sharing.
- **Branded `T&S` Splash & Icon:** Matches the `#0b0d14` dark theme with purple-magenta (`#7c5cff` → `#e65cff`) accents and a Render cold-start wake-up hint.

## Download APK
- **Vercel Download Page:** https://tirth-shreya-app.vercel.app
- **Direct APK in Repo:** `TirthShreyaMarriage.apk` (6.29 MB, Android 7.0+ / API 24–36).

## Project Structure
- `app/` — Android app source code (Kotlin, AGP 9.0, Gradle 9.1, targetSdk 36)
- `web/` — Vercel APK download landing page (`index.html`, `vercel.json`, `TirthShreyaMarriage.apk`)

## Build Locally
```bash
gradle assembleDebug
```
Output: `app/build/outputs/apk/debug/app-debug.apk`
