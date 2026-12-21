<div align="center">

# 🖨️ PrintFit

**Fit more images on fewer pages. Print at true size.**

![Android 8+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Offline](https://img.shields.io/badge/works-offline-black)
![No ads](https://img.shields.io/badge/no-ads-black)
![No tracking](https://img.shields.io/badge/no-tracking-black)

</div>

A small, fast Android app for students and anyone who prints a lot of photos, scans and ID copies.
Import images, tweak them, let PrintFit pack them onto pages with almost no wasted paper, and save a print-ready PDF
that prints exactly as previewed.

No account. No internet. No ads. Nothing leaves your phone.

---

## What it does

- **Import** JPG, PNG, WebP, scans and phone photos, from the picker or straight from the Share menu of any app
- **Duplicate warning** if you add the same file twice
- **Edit each image**: crop (free or locked aspect), rotate, flip, set its own print size in mm or inches
- **Auto-pack** onto pages: tight packing or an even grid, with auto-rotate and optional reorder to save paper
- **Print-shop mode**: *Fixed size* gives every photo an exact size (passport 35×45, 2×2 in, stamp, ID card, 9×13, 10×15, 13×18 or your own) and fills the page, with optional **corner cut marks**
- **Copies per image**, with a one-tap **Fill a page**
- **Templates**: save paper, mode, size, margin and gap under a name and reuse them
- **Direct print** through Android's print dialog
- **Paper sizes**: A3, A4, A5, B4, B5, Letter, Legal, Indian Legal, Foolscap, or your own size
- **True 1:1 PDF**: plain JPEGs are embedded untouched (no quality loss), with an optional 150 / 300 / 600 dpi cap
- **Remembers your settings** between launches, and **file names** follow a template you set
- **Live info line** under the preview: page, image count, % of paper filled, PDF size and paper
- **Save and share** in one tap, files go to `Documents/PrintFit`

## Install

1. Open **Releases** on this repository and download `PrintFit-vX.Y.Z.apk` from the newest release.
2. Allow **Install unknown apps** for the browser or file manager you used.
3. Tap the APK and install.

## How to use

1. **Add images** on the Images tab (or share them to PrintFit from your gallery).
2. **Tap an image** to crop, rotate, flip or give it a specific size.
3. **Layout tab**: choose Tight pack, Grid or Fixed size, Portrait or Landscape, then set size, margin and gap with the − / + buttons.
   Hold a button to repeat faster and faster.
4. **Save tab**: save the PDF, or save and share it directly.

## Version history

| Version | What changed |
|---|---|
| **0.3.0** | Print-shop release. Fixed size mode with passport / 2×2 in / stamp / ID card / 10×15 presets and custom sizes. Corner cut marks. Copies per image and Fill a page. Saved templates. Direct print. Filename template. Settings are remembered. Press and hold a thumbnail, then drag to reorder. |
| 0.2.6 | Hold-to-repeat − / + buttons with a step size you choose (1, 2 or 5 mm) in Settings. Paper size moved into Settings. One-line info under the preview now includes PDF size, paper and app version. Refreshed README. |
| 0.2.5 | Margin can't go below 5 mm (printers can't print closer to the edge). Larger edit canvas with a safe inset so gesture navigation doesn't trigger Back. Portrait and Landscape in one toggle, Tight pack and Grid in one toggle. Removed the redundant "Borderless-safe". |
| 0.2.4 | Restored the full-width preview with the tabs right below it. Portrait is the default, with a popup suggesting landscape when it needs fewer pages. |
| 0.2.3 | Reset moved next to the aspect chips in the editor. PDF size estimate shown next to "% filled". |
| 0.2.2 | Bigger crop handles. Layout, margin and gap moved into tabs. Rare options (resolution, quality, rotation) moved into Settings. Page numbers moved to the page edge and made tiny. |
| 0.2.1 | First signed release through GitHub Actions. |
| 0.2.0 | Crop, flip, per-image size. Saves into `Documents/PrintFit` with a Save and share option. Signed release setup. |
| 0.1.x | First version: import, paper presets, auto-pack, true-size PDF export, duplicate-image warning. |

## Tips

- **Keep the margin at 5 mm or more.** Most printers cannot print closer to the edge and would clip the image.
- In the print dialog choose **Actual size / 100%**, never "Fit to page", or the size will change.
- A size shown with **≈** is an estimate (the image gets re-encoded). Without it, the size is exact.
- **Fixed size** crops each photo around its centre. Crop an image first if you want to choose which part is kept.
- Corner marks need a gap of at least 3 mm, so PrintFit raises the gap when you turn them on.
- Tight pack reorders images to save paper. Turn that off in Settings if you want to keep your own order.
- Plain, untouched JPEGs give the smallest PDF and the best quality.

## Coming next

- **v0.4.0, image tools**: free-angle rotation, perspective fix, brightness and contrast, black and white, scan cleanup and deskew, manual drag.

## For developers

**Stack:** Kotlin, Jetpack Compose, own minimal PDF writer. Min Android 8 (API 26), package `app.printfit`.

**Build:** open the folder in Android Studio and let Gradle sync (Gradle 8.9). Without signing variables the release
build still works, it is just unsigned. Unit tests: `gradle :app:testDebugUnitTest`

**Release:**

1. Raise `versionCode` by 1 and set `versionName` in `app/build.gradle.kts`.
2. Commit and push.
3. `git tag vX.Y.Z` (same as `versionName`)
4. `git push origin vX.Y.Z`

GitHub Actions builds the signed APK and attaches `PrintFit-vX.Y.Z.apk` to a new release.

The workflow needs these repository secrets (**Settings > Secrets and variables > Actions**):
`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
Never commit the keystore (`*.jks` and `*.keystore` are git-ignored) and keep a backup: an app signed with a
different key cannot update the installed one.
