# Data formats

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

## Settings

One JSON file in app-private storage. Unknown fields are ignored; a missing field takes its default. `version` is bumped when meaning changes, and the core migrates older files.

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
