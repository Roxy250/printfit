# PrintFit (Stage 1)

Offline Android app (API 26+): import images, auto-pack onto pages, export a true-size PDF.

Build: open this folder in Android Studio (Koala+), let it sync (Gradle 8.9), run on a device.
Release APK: Build > Generate Signed Bundle / APK (R8 + resource shrinking are on).
Unit tests (layout + JPEG parser): ./gradlew :app:testDebugUnitTest

Stage 1 = import, paper presets + custom, margins/gap, borderless-safe, grid + tight (shelf) packing,
rotate per image, PDF export (JPEG passthrough, DPI cap, JPEG/lossless re-encode).
Next: crop/flip/resize, brightness/contrast, B&W, deskew, manual drag, poster mode.

Note: written without access to the Android SDK; first sync may need small compile fixes.
