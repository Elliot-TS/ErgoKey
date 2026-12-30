# Keyboard export (`thumb-keyboard`, version 1)

A single JSON object listing round keys, where each sits, and what a tap or swipe produces. It carries no arc data.

## Top level

| Field | Type | Meaning |
|---|---|---|
| `format` | string | Always `"thumb-keyboard"` |
| `version` | integer | `1` |
| `name` | string, optional | Layout name |
| `screen` | object | Reference `width` and `height`, mm |
| `keyDiameter` | number | mm, same for every key |
| `swipeThreshold` | number | Finger travel, mm, at which a touch becomes a swipe |
| `keys` | array | Key objects |
| `layers` | object, optional | Extra key pages by name (see [Layers](#layers)) |

## Coordinates

Millimetres, origin bottom left of the reference screen, y up. On another screen size keep each key's offset from the **bottom-right** corner and do not scale. A key may lie partly off screen.

## Keys

| Field | Meaning |
|---|---|
| `x`, `y` | Centre, rounded to 0.01 |
| `tap` | Label for a tap |
| `swipes` | Dart keys only: six `{"angle", "label"}` entries |

`angle` is in degrees, 0 up to 360, counter-clockwise from positive x (0 right, 90 up), rounded to 0.1. The writer lists keys top to bottom, then left to right, but readers should not rely on order.

## Labels

| Value | Effect |
|---|---|
| `null` | Nothing |
| string (`"e"`, `" "`, `"\n"`, `"\t"`) | Insert at the cursor |
| `{"accent": mark, "text": string}` | If the previous character is a letter that combines with the combining `mark` into one character (NFC), replace it. Otherwise insert `text` |
| `{"action": "backspace"}` | Delete the previous character |
| `{"action": "shift"}` | Toggle shift |
| `{"action": "layer", "layer": name}` | Switch to the named layer; `"base"` returns to the top-level `keys` |
| `{"action": name}` | Move the cursor: `left`, `right`, `up`, `down`, `home`, `end`, `pageUp`, `pageDown` |

Shift applies to the next string label: it is uppercased if the result is one character, and shift turns off. Accent and action labels leave shift unchanged. `home` and `end` are line start and end; the app chooses the page size.

## Touch handling

1. The key is the one whose centre is nearest the touch-down point, within `0.575 × keyDiameter`. Otherwise ignore the touch.
2. No `swipes`: the result is `tap`, however far the finger moves.
3. Movement under `swipeThreshold` at release: the result is `tap`.
4. Otherwise: the swipe whose angle is nearest the direction of movement, measured around the circle.

## Layers

`layers` maps a layer name to an object with its own `name` (short label shown to the user), `keyDiameter`, `swipeThreshold` and `keys`, using the same coordinates and key rules as the top level. Only one layer is shown at a time. A layer stays active until a `layer` action switches away; the layer `"base"` is the top-level `keys`. Readers that do not know layers ignore the field and treat the `layer` action as doing nothing, so the format stays version 1.

A key whose tap or swipe is a `layer` action is drawn with a short label: the target layer's `name`, or `abc` for `"base"`.

A layer should contain a key whose label is `{"action":"layer","layer":"base"}`, or the user cannot return.

## Example

```json
{
  "format": "thumb-keyboard",
  "version": 1,
  "screen": { "width": 70, "height": 155 },
  "keyDiameter": 8,
  "swipeThreshold": 3,
  "keys": [
    { "x": 40.48, "y": 69.6, "tap": "q" },
    { "x": 59.24, "y": 49.06, "tap": " ", "swipes": [
      { "angle": 0, "label": { "action": "backspace" } },
      { "angle": 180, "label": { "action": "shift" } },
      { "angle": 312, "label": { "action": "left" } },
      { "angle": 132, "label": { "accent": "\u0301", "text": "´" } },
      { "angle": 271, "label": "e" },
      { "angle": 91, "label": null }
    ] }
  ]
}
```

## Differences from the layout export

| | Layout export | Keyboard export |
|---|---|---|
| Height field | `y_from_bottom` | `y` |
| Angles | −180 to 180, whole degrees | 0 to 360, one decimal |
| Swipe content | `char` (raw code point) | `label` (string, object or null) |
| Actions | control and private-use code points | `{"action": …}` |
| Reloadable into the designer | yes | no |

## Combining marks

| Shown | `accent` |
|---|---|
| ´ | U+0301 |
| ˋ | U+0300 |
| ˆ | U+0302 |
| ˜ | U+0303 |
| ¯ | U+0304 |
| ˘ | U+0306 |
| ¨ | U+0308 |
| ˚ | U+030A |
| ˝ | U+030B |
| ˇ | U+030C |
| ¸ | U+0327 |
| ˛ | U+0328 |
