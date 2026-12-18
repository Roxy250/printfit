# PrintFit

Offline Android app (Android 8+): import images, crop / flip / rotate / resize them, auto-pack them onto
pages with little wasted paper, and save a true-size PDF. No account, no internet, no ads.

## Install

1. Open the **Releases** page of this repository and download `PrintFit-vX.Y.Z.apk` from the newest release.
2. On your phone, allow **Install unknown apps** for the browser or file manager you used to open the APK.
3. Tap the APK and install.

Saved PDFs go to `Documents/PrintFit` on your phone.

## Build (Android Studio)

Open this folder in Android Studio (Koala or newer), let Gradle sync (Gradle 8.9), run on a device.
Without signing variables the release build still works; it just is not signed with the release key.
Unit tests (layout + JPEG parser): `gradle :app:testDebugUnitTest`

## Releasing

1. Bump `versionCode` (+1) and `versionName` in `app/build.gradle.kts`.
2. Commit and push.
3. `git tag vX.Y.Z` (same as `versionName`)
4. `git push origin vX.Y.Z`

GitHub Actions builds the signed APK and attaches `PrintFit-vX.Y.Z.apk` to a new release.

The workflow needs your keystore stored as **GitHub Settings > Secrets and variables > Actions** secrets:
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Never commit the keystore (`*.jks`, `*.keystore` are git-ignored) and keep a backup of it: apps signed with a
different key cannot update the installed one.

## Features

- Import JPG / PNG / WebP / scans / phone photos, duplicate-file warning
- Crop (free and aspect-locked), flip, rotate, per-image print size in mm / in
- Paper presets (A3, A4, A5, B4, B5, Letter, Legal, Indian Legal, Foolscap, custom), margins (min 5 mm so printers do not clip), gap
- Tight (shelf) packing or grid, auto-rotate, automatic page orientation, tiny page numbers on the PDF
- True 1:1 PDF; plain JPEGs embedded untouched; optional 150 / 300 / 600 dpi cap

Coming next: brightness / contrast, B&W, scan cleanup / deskew, manual drag, poster mode.
