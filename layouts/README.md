# Layouts

| File | Use |
|---|---|
| `QWERTY.json`, `12-key.json` | Bundled keyboards, read by the app. Real millimetres (see decision 0006). |
| `*-arcs.json` | Designer exports with arc data. Not read by the keyboard; still in the designer's old units. |

Layouts exported from the designer before its scale was corrected are about a third too big. Multiply every `x`, `y`, `keyDiameter`, `swipeThreshold` and `screen` value by 0.75 to convert.
