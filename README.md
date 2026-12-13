# Fingra

A **lightweight, finger-friendly notebook for math and geometry** on Android.

Fingra is built for people who solve problems by hand on a small or old tablet **without a stylus**:
draw equations and figures with a finger, zoom in for fine writing, and never lose a drawing.

> Status: **0.2.0** (stage 1 + finger-writing comfort).  See the [roadmap](docs/ROADMAP.md).

## Design principles

1. **Lightweight first.** No third-party libraries, no network access, no permissions. The app is a
   single custom canvas view, so it runs well on a 2 GB RAM tablet. Features are added in stages.
2. **Never lose work.** Autosave after every change, crash-safe file writes with a backup copy, and
   the view position is restored on launch. Rotating the screen does not restart the app.
3. **Respect scarce internal memory.** Notes, settings and temporary files are stored on the
   **SD card by default**. Internal memory is used only if you explicitly choose it. If the card
   disappears, Fingra warns you instead of silently switching.
4. **Finger drawing, done properly.** One finger draws, two fingers pan and zoom, palm-sized touches
   are ignored, and the toolbar can sit on either side (default: right, handy for left-handed use).

## Features (stage 1)

- Freehand drawing with adjustable pen width (0.5–20 dp) and five colors
- Zoom in before writing to get thinner lines (pen width is a screen width)
- Infinite canvas: pan and zoom with two fingers, **Fit** button to frame everything
- Stroke eraser, unlimited-feeling undo/redo (last 500 actions), clear page (undoable)
- Optional graph-paper grid
- Autosave + restore of drawing and view position
- SD-card-first storage with clear warnings
- Toolbar that slides away while drawing (tap the edge handle to bring it back), movable to either side
- Finger-writing helpers: line smoothing, optional pen offset above the fingertip, one-tap zoom presets
- English and Turkish UI

## Install on a device

Requires **Android 8.0 (API 26)** or newer.

1. Open the repository's **Actions** tab, pick the latest successful *Build APK* run and download the
   `Fingra-apk` artifact. (Pushing a tag such as `v0.1.0` also publishes the APKs on the
   **Releases** page, which is easier to open on a tablet.)
2. Copy/open `Fingra-release.apk` on the device and allow installation from the source you used.

## Build

CI builds with GitHub Actions (see `.github/workflows/build.yml`) using JDK 17, Gradle 9.6 and the
Android Gradle Plugin 9.5. To build locally, install the Android SDK and run:

```
gradle assembleRelease
```

(or open the folder in a current Android Studio). The project does not ship Gradle wrapper files; run
`gradle wrapper --gradle-version 9.6.0` once if you want them.

## Where are my notes?

With the default settings: `<SD card>/Android/data/io.github.blackeagle1903.fingra/files/`

| Folder / file | Content |
|---|---|
| `notes/default.fingra` | the current note (compact binary) |
| `notes/default.fingra.bak` | the previous version (kept automatically) |
| `config/settings.properties` | settings |
| `cache/` | temporary files (reserved for future features) |

**Important:** Android deletes an app's folder on the SD card when the app is **uninstalled**.
Updating the app (installing a newer APK over the old one) keeps everything. Export to PNG/PDF and
a user-chosen notes folder are planned.

## Signing

`app/fingra-debug.keystore` is a **public, non-secret** key whose only purpose is a stable signature
across CI builds, so a new APK installs over the old one without uninstalling. Do **not** use it for
Google Play. A future Play release should use a separate private key stored in GitHub Secrets.

## Contributing

All code, comments, identifiers and documentation are in **English**. Please read
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) first, and keep the project dependency-free unless a
feature clearly justifies the cost.

## License

[MIT](LICENSE)
