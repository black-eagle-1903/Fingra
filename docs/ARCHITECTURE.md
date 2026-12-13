# Architecture

## Goals

- Run smoothly on a 2 GB RAM Android 8 tablet with almost no free internal storage.
- Zero third-party dependencies; only the Android framework and the Kotlin standard library.
- Never lose a drawing.

## Modules

```
io.github.blackeagle1903.fingra
├── MainActivity            wiring: UI, autosave, storage state, dialogs
├── model/
│   ├── Stroke              one freehand stroke (world coordinates, cached smoothed Path)
│   └── Document            strokes + saved view + in-memory undo/redo history
├── storage/
│   ├── StorageManager      decides WHERE files live (SD card by default)
│   ├── NoteStore           crash-safe note file read/write (tmp file + .bak rotation)
│   ├── DocumentCodec       compact binary format, versioned
│   └── Settings            properties file inside the storage root
└── ui/
    ├── DrawingView         infinite canvas, touch handling, rendering
    ├── ToolbarView         vertical tool strip built in code (no XML layouts)
    └── EdgeHandle          small tab at the screen edge while the toolbar is hidden
```

## Key decisions

- **Vector model.** Strokes are point lists, not bitmaps: small files, crisp zoom, and later
  features (selection, shapes, recognition) work on objects.
- **World vs. screen space.** `screen = world * scale + translation`. The pen width is stored in
  world units but chosen in screen pixels, so zooming in yields finer lines.
- **Touch rules.** First finger draws; a second finger within 150 ms turns the gesture into pan/zoom
  and discards the accidental dot; later extra touches (palms) are ignored; palm-sized contacts are
  ignored when the device reports contact size.
- **Toolbar overlay.** With auto-hide on, the toolbar floats over the canvas (the canvas never resizes, so the drawing does not jump). With auto-hide off it is docked beside the canvas.
- **Finger-writing helpers.** Smoothing is a per-event low-pass filter on world coordinates (the last raw point is always appended). The optional pen offset shifts the pen above the fingertip by a fixed number of screen pixels.
- **No silent fallback to internal memory.** See `StorageManager`. All temporary/cache files must go
  through `StorageManager.State.Ready.cacheDir`, never `Context.cacheDir`.
- **Autosave.** Every stroke change schedules a save after 1.2 s; the byte array is produced on the
  UI thread and written on a single IO thread; `onPause`/`onStop` flush synchronously. Pan/zoom is
  saved on pause only (less SD wear). A failed save shows a persistent banner and is retried.
- **File safety.** Write to `.tmp`, fsync, rotate old file to `.bak`, rename `.tmp` into place. Loading
  falls back to `.bak`; unreadable files are kept as `.corrupt-<time>`.
- **Blocked drawing when storage is missing at launch.** Drawing on an empty canvas could later
  overwrite the real note, so input is disabled until storage is ready or the user chooses internal
  memory explicitly.

## File format (version 1, big endian)

```
int   magic 0x464E4752 ("FNGR")
int   version (1)
float viewScale, viewTx, viewTy
int   strokeCount
per stroke: int color, float width, int pointCount, pointCount * (float x, float y)
```

Change the layout only by bumping the version and keeping a reader for older ones.

## Performance guidelines

- No allocations inside `onDraw` (paths are cached per stroke; strokes outside the view are skipped).
- Prefer simple framework classes over libraries. Measure on the Huawei MediaPad T5 (2 GB RAM) class
  of device before adding anything heavy.
- Known stage-1 limits: the whole page is redrawn on every frame (fine for thousands of strokes);
  a spatial index or tile cache can be added if pages grow very large.
