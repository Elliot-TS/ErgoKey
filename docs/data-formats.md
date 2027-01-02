# Data formats

## The four kinds of data

Decision [0009](decisions/0009-geometry-mapping-and-settings-are-separate.md) keeps four things apart: **geometry** (where keys are and where darts point), **mapping** (what keys and darts type), **fit** (scale, turn and shift of one geometry for one hand) and **settings** (app-wide choices). Today's files (version 1) hold geometry and one mapping together; the version 2 package (below) separates them. The app reads both.

## Layout

`thumb-keyboard` version 1, as already defined and exported by the designer. Full description: [research/arc-grid/07-keyboard-json.md](research/arc-grid/07-keyboard-json.md). Bundled examples are in [`layouts/`](../layouts/) (`QWERTY.json`, `12-key.json`); the `*-arcs.json` files are design-tool exports and are **not** read by the keyboard.

Layouts may define extra pages in `layers` (for example the numeric layer in `QWERTY.json`); see the keyboard export doc.

Validation rules applied on import are in the [product spec §6](product-spec.md#6-layouts).

### Limits (untrusted files)

Layout files are untrusted (decision 0007). `Layout::parse` refuses a file that breaks any of these, so the rest of the app can rely on them:

| What | Limit |
|---|---|
| File size | 256 KiB |
| Keys per page / over all pages | 80 / 400 |
| Layers besides base | 8 |
| Darts per key | 8 |
| Characters one key action can enter | 8 |
| A newline or tab | only as the whole text of a key (a plain Enter or Tab) |
| Control characters, escape sequences, invisible or direction-changing characters | never, in key text or names |
| Names (layout, layer, layer action) | 32 visible characters |
| Key position | within 500 mm of the origin |
| Screen width and height | 1 to 1000 mm |
| Key diameter | 2 to 40 mm |
| Swipe threshold | 0 to 40 mm |
| Validation report | stops listing after 100 issues; errors still count |

`Layout::entered_texts()` lists every multi-character text a layout can enter, for the import report.

## Keyboard package (version 2, in the core: `ergokey_core::package`)

One file with one geometry and one or more mappings. Keys carry stable ids; a mapping is a table from key id to its tap and one label per dart (in the geometry's dart order). Each entry may also carry `"hold"`, what a long press on the key does: absent means the default (a space key opens the menu, a backspace key deletes the last word, a shift key switches caps lock, any other key does nothing), `null` means nothing, and a label is what it does instead. A label is text, an accent (`{"accent": "`", "text": "a"}`) or an action: `{"action": NAME}` with `backspace`, `shift`, `left`, `right`, `up`, `down`, `home`, `end`, `pageUp`, `pageDown`, `menu`, `deleteWord`, `selectAll`, `cut`, `copy`, `paste`, `undo`, `redo`, `capsLock`, `nextKeyboard`, `hideKeyboard`, `voiceInput`, or `{"action": "layer", "layer": NAME}`. The text limits apply to hold text like any other. A mapping edit that would leave a layer without a key back to the base keys is refused.

A mapping can be applied to any geometry with the same ids and is refused otherwise.

```json
{
  "format": "thumb-keyboard", "version": 2,
  "id": "qwerty-arc", "name": "QWERTY arcs",
  "geometry": {
    "screen": { "width": 58.1, "height": 128.65 }, "keyDiameter": 6.64, "swipeThreshold": 2.49,
    "pages": { "base": { "keys": [ { "id": "k01", "x": 42.76, "y": 63.74, "darts": [84, 264] } ] } }
  },
  "mappings": {
    "default": "qwerty",
    "items": { "qwerty": { "name": "QWERTY", "pages": { "base": { "k01": { "tap": "o", "darts": ["!", null] } } } } }
  }
}
```

Ids are 1–32 letters, digits, `_`, `-`, `.` and unique in the package; a package has 1–8 mappings and a `base` page; a mapping names only keys and pages that exist and gives at most one label per dart. The core reads either version into the same `Layout` (`Layout::parse` accepts both; a version 2 file uses its default mapping), and the app can already install a version 2 file. A version 1 file converts to this in memory: its keys get ids by position, its labels become the mapping `default`. A mapping travels alone as `thumb-keyboard-mapping` (geometry id, key-id fingerprint, the table). All limits above apply to both parts.

On the phone, a user's own mappings are `thumb-keyboard-mapping` files in private storage (`mappings/<keyboard file>.<1-8>.json`, mapping id `user-N`), next to the keyboard they belong to; the core adds them to the package when it loads (a file for another keyboard is skipped) and re-checks every one with the import limits.

### Editing the shape (decision 0012)

`Package::move_key`, `add_key`, `delete_key`, `set_key_diameter`, `set_swipe_threshold`, `set_darts`, `copy_as` and `rename` change a package's geometry. Each runs the change, writes the package out, reads it back under every limit above, validates it in every mapping (no overlaps, no empty page, a way back to base on every layer) and restores the package unchanged if anything fails. Coordinates and angles are kept to a hundredth of a millimetre and a tenth of a degree.

## Settings

The core defines the settings: names, defaults, allowed ranges and groups. Each shell keeps them in its own native private store (Android: private preferences); the core clamps every value it is given, and anything missing or not valid takes its default. Settings are app-wide, except the **fit** (per keyboard and hand) and the chosen mapping (per keyboard). The JSON below shows the shape for documentation and for a later backup export; it is not a file the app reads today.

```json
{
  "format": "ergokey-settings",
  "version": 1,
  "activeLayout": "preset:qwerty",
  "appearance": "system",
  "hand": "right",
  "swipeTyping": true,
  "sensitivity": 0.5,
  "advanced": { "dartThresholdMm": null, "strokeTimeMs": null, "strokeMinMm": null },
  "dartHints": true,
  "haptics": true,
  "autoSpace": true,
  "autoCapitalize": true,
  "suggestions": true,
  "fit": {
    "right": { "scale": 1.0, "rotationDeg": 0.0, "offsetMm": [0.0, 0.0] },
    "left":  { "scale": 1.0, "rotationDeg": 0.0, "offsetMm": [0.0, 0.0] }
  }
}
```

| Field | Notes |
|---|---|
| `activeLayout` | `preset:<id>` for bundled, `user:<id>` for imported |
| `sensitivity` | 0 (easy) to 1 (strict); `advanced.*` overrides when non-null |
| `fit.*` | the transform of [architecture §4](architecture.md#4-fit-transform), stored per hand; `offsetMm` is in device millimetres relative to the bottom-right (or bottom-left for left hand) corner; rotation is counter-clockwise. The app keeps these as four plain numbers per hand in its private settings (`fit_r_scale`, `fit_r_rot`, `fit_r_ox`, `fit_r_oy`, and `fit_l_…`); anything missing or not finite means no fit, and every fit is brought inside its limits before use |

## Saved layouts

Imported layouts are stored as individual files, `layouts/<id>.json`, plus a small index (`id`, display name, import date, source). The layout JSON is stored unmodified so export gives back the same bytes.

## Recordings (testing)

Format defined in [research/swipe-typing/swipe-typing-testing-and-data.md](research/swipe-typing/swipe-typing-testing-and-data.md#1-recording-real-swipes) (`thumb-keyboard-recordings`). The keyboard never writes these (decision 0008); they are exported from the swipe artifact and kept out of git.
