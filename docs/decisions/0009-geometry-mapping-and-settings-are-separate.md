# 0009. Geometry, mapping and settings are separate things

## Context
The `thumb-keyboard` v1 file was shaped by the design artifacts: one JSON holds a layout's shape (key positions, dart angles, sizes) and what every key types, with keys identified only by their position in a list. That is good for a designer and awkward for a keyboard people live with:

- Changing what keys type (QWERTY to Dvorak, a different punctuation set) means copying the whole file, shape included, and the user's fit has to be set up again.
- A mapping cannot be shared, swapped or edited on its own, because nothing names a key.
- The library will hold many bundled presets, imports and the user's own copies. A flat list of whole files does not scale.
- Settings are a mix of app-wide choices and things that only make sense for one shape (the fit).

## Decision
Keep four kinds of data apart, each with its own owner and lifetime.

| Kind | What it is | Lives | Per |
|---|---|---|---|
| **Geometry** | where keys are, key size, where each dart points, dart distance, which pages exist | the keyboard package | keyboard |
| **Mapping** | what each key and dart types or does, page by page | the keyboard package, or its own file | keyboard, many allowed |
| **Fit** | scale, turn and shift of a geometry on this phone for one hand | app settings | geometry and hand |
| **Settings** | theme, hand, haptics, hints, swipe timing, screen width, and the rest | app settings | the whole app |

**Keyboard package (`thumb-keyboard` version 2).** One file, one geometry, one or more mappings:

```json
{
  "format": "thumb-keyboard", "version": 2,
  "id": "qwerty-arc", "name": "QWERTY arcs", "author": "…", "description": "…",
  "geometry": {
    "screen": { "width": 58.1, "height": 128.65 },
    "keyDiameter": 6.64, "swipeThreshold": 2.49,
    "pages": {
      "base":    { "keys": [ { "id": "k01", "x": 42.76, "y": 63.74, "darts": [84, 264] } ] },
      "numeric": { "keys": [ … ] }
    }
  },
  "mappings": {
    "default": "qwerty",
    "items": {
      "qwerty": { "name": "QWERTY", "pages": { "base": { "k01": { "tap": "o", "darts": [ "!", null ] } } } }
    }
  }
}
```

- Every key has a stable `id` (unique within the package). A mapping is a table from key id to its tap and one label per dart, in the geometry's dart order, so a mapping can be applied to any geometry that has those ids.
- A mapping can also travel alone (`thumb-keyboard-mapping`: the geometry `id` it is for, a key-id fingerprint, and the table). Applying it to a package whose ids do not match is refused, not guessed.
- Everything v1 files say is kept: v1 files are read and converted in memory to one geometry plus a mapping called `default`, so every v1 layout (the bundled ones, the designer's exports, earlier imports) keeps working. The core turns either version into the same internal `Layout`, so the gesture classifier and decoder do not change.
- All of decision 0007 applies to both parts: size limits, text limits, no hidden or direction-changing characters, a newline only as a whole output. Mapping files are untrusted and go through the same import report.

**On the phone.** Bundled presets are read-only. Imports and the user's own mappings are separate files in private storage, with a small index (id, name, kind, date), so a package can be exported again byte for byte. The active choice is a pair: (package id, mapping id). Switching mapping keeps the fit, because the fit belongs to the geometry.

**Settings.** The core defines the settings (names, defaults, allowed ranges, groups); each shell stores them in its own native store (Android: private preferences). The core clamps every value it is given. Nothing in settings is typed text. App-wide by default. The only per-keyboard values are the fit (per hand), the chosen mapping, and, later, a per-keyboard override list if a real need appears. A backup export of settings as JSON is possible later because the schema is the core's.

**Library.** The layout picker groups entries as *Presets*, *Mine* (copies and own mappings) and *Imported*, shows a small preview of each shape, and offers select, duplicate, rename, delete and export. Many presets are expected, so the list is searchable and a keyboard shows its mappings as a second step rather than as more rows.

## Consequences
- Mappings can be swapped, duplicated, edited and shared without touching shapes or fits.
- The character mapping editor (M8) edits a mapping only; it never moves keys.
- The core needs a v2 reader and a v1-to-v2 conversion before the library and the editor (roadmap M2-8).
- Until M2-8 lands, the app still reads v1 and stores the fit per layout file name, which is the same as per geometry for v1 files.

## Revisit when
Users want to move keys on the phone (a shape editor), or per-keyboard overrides of other settings turn out to be needed.
