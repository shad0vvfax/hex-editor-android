# Hex Editor for Android

A fast, modern hex editor for Android built with Kotlin and Jetpack Compose.

## Features

- **Open any file** via the Storage Access Framework (also launches when you
  "Open with" from a file manager).
- **Hex + ASCII view** in parallel columns with 16 bytes per row, byte
  offsets, and a highlighted cursor cell.
- **Search**
  - Hex pattern (e.g. `de ad be ef` or `deadbeef`)
  - Text pattern (UTF-8, optional case-insensitive ASCII folding)
  - Forward and backward from cursor
- **Edit bytes** — long-press any byte to overwrite it; same-size edits
  preserve all offsets so search and goto stay consistent.
- **Undo / Redo** of every edit.
- **Go to offset** — hex (`0x1000` or `1000`) or decimal.
- **Data inspector** (space-efficient bottom sheet):
  binary, int/uint 8/16/32/64, float32/float64, ASCII, UTF-8, UTF-16,
  with a one-tap chip to switch endianness.
- **Bookmarks** — add labels at the cursor and jump back.
- **Save / Save as** — write the merged (original + edits) content to the
  original URI or a new file.
- Streaming reads by chunk so very large files load instantly — only the
  visible rows do I/O.
- Material 3 dark/light theme, monospaced UI throughout.

## Build

Requirements: Android Studio (any 2024.x+), or just a JDK 17 + the
Android command-line SDK with build-tools 34.

```
./gradlew assembleDebug
```

The resulting APK is at `app/build/outputs/apk/debug/app-debug.apk`.

Install with `adb install app/build/outputs/apk/debug/app-debug.apk`.

A GitHub Actions workflow builds the debug APK on every push and attaches
it as a build artifact.

## Minimum SDK

- `minSdk` 24 (Android 7.0)
- `targetSdk` / `compileSdk` 34

## Architecture

- `com.hexeditor.data`
  - `HexFile` — random-access view over a SAF URI backed by a
    `FileChannel`. Reads windows of bytes; also writes the merged content
    back when saving.
  - `EditBuffer` — overlay of byte overwrites (same-size edits only) with
    an undo/redo history.
  - `Search` — byte-level pattern matching over the file + edit overlay,
    forward and backward, with optional case-insensitive ASCII folding.
  - `DataInspector` — decode the 8 bytes at the cursor as common
    numeric/text types.
- `com.hexeditor.ui`
  - `HexEditorViewModel` — state container for the open file, cursor,
    endianness, dirty flag, and bookmarks.
  - `HexEditorScreen` — top app bar, search bar, hex grid, bottom sheets
    for the inspector and bookmarks.
  - `components/HexGrid` — lazy-rendered byte rows; each row reads its
    own bytes on composition so scrolling scales to large files.

## Roadmap

Insert/delete byte operations (variable-length edits), per-column hex
keyboard, structure templates, external storage persistence for
bookmarks and recent files.
