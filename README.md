# Hex Editor for Android

A fast, modern hex editor for Android, built with Kotlin and Jetpack Compose.

## Features

### Viewer

- **Open any file** via the Storage Access Framework (also launches when
  you "Open with" from a file manager). Recent files are remembered on
  the empty-state screen.
- **Hex + ASCII view** in parallel columns with the cursor highlighted
  across both. Bytes-per-row defaults to 8 and can be switched to 4,
  16, or auto-fit in Settings; the font size and ASCII encoding
  (printable, Latin-1, CP437) are configurable too.
- **Back button** closes the open file and returns to the recent-files
  screen; a second back press exits.
- **Material 3 theme** — System / Light / Dark, chosen in Settings.
- **Entropy minimap** painted alongside the scrollbar — cool colours for
  low-entropy stretches, warm for high.
- **Draggable scrollbar** with a thumb that stays grabbable even on
  multi-GB files.

### Search, navigation, selection

- **Find** hex (`de ad be ef` or `deadbeef`) or text (UTF-8, optional
  case-insensitive ASCII folding), forward and backward from the cursor.
- **Replace / Replace all** for hex and text patterns.
- **Go to offset** — hex (`0x1000` or `1000`) or decimal, with a
  one-tap paste hint when the clipboard looks like an offset.
- **Jumps** — start, end, next/previous zero, non-zero, or edit.
- **Selection** — long-press to anchor, tap to extend. The selection
  toolbar offers edit / copy as hex / select all / clear.

### Editing

- **Overwrite** single bytes or the whole selection with a byte, a hex
  sequence, or text. "Fill from clipboard" is one tap.
- **Undo / Redo** of every change, grouped per dialog.
- **Save / Save as** — write the merged (original + edits) content back
  to the original URI or to a new file.
- **Bitwise / byte swap on selection** — XOR / AND / OR / NOT, shift
  left/right, bit reverse, swap pairs of 2 / 4 / 8.
- Same-size edits only for now; insert/delete is on the roadmap.

### Data inspector (pinned pane)

Decodes the current cursor or selection as:

- bit view, int/uint 8/16/32/64, float32, float64
- ASCII, UTF-8, UTF-16
- Unix epoch (s / ms), Windows FILETIME, DOS date/time, Mac epoch
- GUID — both Windows (mixed-endian) and canonical (big-endian)

One-tap chip to switch endianness.

### Structure templates

Auto-detects and parses the open file into a tree of named fields in
the Structure pane. Taps on a field jump to its bytes. Built-ins:

PNG · JPEG · GIF · BMP · ELF · PE · Java class · Mach-O · DEX · ZIP ·
MP4 · RIFF (WAV/AVI) · GZIP · TAR · PDF · SQLite · TTF/OTF · MBR / GPT

Custom templates live in `.hxt` files you can import through
**Templates… → Import template**. They support a small line-based DSL
with sequential fields, nested groups, `loop` / `while` / `if` /
`break`, absolute and relative seeks, hex display types, and named
value references — enough to describe chunked containers and variant
headers. See [docs/templates.md](docs/templates.md) for the full
reference.

### Analysis

- **Hashes** of selection or file — CRC32, MD5, SHA-1, SHA-256.
- **Byte histogram** of selection or file, with Log-scale and
  Ignore-0x00 toggles for NUL-heavy binaries.
- **Full-screen side-by-side diff** against another file — read-only,
  with differing bytes tinted red (A) and green (B), next/previous
  change navigation, and its own sliding chunk cache so fling is as
  fast as the normal view.

### Other

- **Bookmarks** — per-URI, labelled, persisted across sessions.
- **Share** the selection or the whole file via a FileProvider-backed
  `ACTION_SEND` intent.
- Streaming reads by chunk (512 KB window) so very large files load
  instantly; only visible rows do I/O.

## Build

Requirements: Android Studio (any 2024.x+), or just JDK 17 and the
Android command-line SDK with build-tools 34.

```
./gradlew assembleDebug
```

The resulting APK is at `app/build/outputs/apk/debug/app-debug.apk`.
Install with:

```
adb install app/build/outputs/apk/debug/app-debug.apk
```

A GitHub Actions workflow builds the debug APK on every push and
attaches it as a build artifact.

## Minimum SDK

- `minSdk` 24 (Android 7.0)
- `targetSdk` / `compileSdk` 34

## Architecture

- `com.hexeditor.data`
  - `HexFile` — random-access view over a SAF URI backed by a
    `FileChannel`. Reads windows of bytes; also writes the merged
    content back when saving.
  - `EditBuffer` — overlay of byte overwrites (same-size edits only)
    with a grouped undo/redo history.
  - `ChunkCache` — a 512 KB sliding window of file-plus-edits that
    rows read synchronously; a second instance backs the B file in
    diff mode.
  - `Search` — byte-level pattern matching over the file + edit
    overlay, with hex / text / case-folded modes and a replace-all.
  - `DataInspector` — numeric, text, date and GUID decoders for the
    bytes under the cursor or selection.
  - `Template` / `FileTemplate` — interface for binary format
    parsers; `Templates.detect` auto-detects on open. Each built-in
    format has its own `*Template.kt`.
  - `UserTemplates` — loader and interpreter for user `.hxt` files;
    produces `FileTemplate` instances that plug into the same pipeline.
  - `FileDiff`, `Hashes`, `BitOps`, `Overview`, `BookmarksStore`,
    `UserPrefs`, `ByteCharMap` — the smaller supporting pieces.
- `com.hexeditor.ui`
  - `HexEditorViewModel` — single source of truth for the open file,
    cursor, selection, edits, template, preferences, recent files,
    bookmarks, and diff mode.
  - `HexEditorScreen` — top app bar, search bar, hex grid, pinned
    inspector pane, structure pane, selection toolbar, menu, dialogs.
  - `DiffScreen` — read-only full-screen diff view used while
    `diffMode` is active.
  - `components/HexGrid` — lazy-rendered byte rows; each row reads
    from a `ChunkCache.Snapshot` synchronously, uses one pointer-input
    per strip for cheap tap dispatch, and relies on the real
    `TextLayoutResult` for per-glyph hit-testing.
  - `components/*` — dialogs, sheets, inspector, structure pane.

## Roadmap

- Insert / delete byte operations (variable-length edits via a
  segmented virtual buffer).
- Per-column hex keyboard.
- Richer template DSL (string comparison, arithmetic, bit-field reads).
