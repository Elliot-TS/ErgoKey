# Layout export (design data)

The complete layout: the settings that generate it, plus the resulting arcs and keys. Use it to back up, reload or analyse a design. A typing app should use [07](07-keyboard-json.md) instead.

## Top level

| Field | Type | Meaning |
|---|---|---|
| `units` | string | `"mm"` |
| `screen` | [width, height] | `[70, 155]` |
| `settings` | object | Everything needed to rebuild the layout |
| `arcs` | array | Every arc, computed |
| `keys` | array | Every kept key, computed |

Only `settings` is read when the file is loaded back. `arcs` and `keys` are results, so editing them has no effect.

## arcs

```json
{ "name": "A1", "corner": "br", "u": 4.7, "v": 14.1, "radius": 60.8 }
{ "name": "B4", "corner": "br", "straight": true }
```

The centre is `u` mm left of the right edge and `v` mm above the bottom: `(70 − u, v)`. A straight line, or a radius over 100 m, is written as `straight: true` with no geometry. Names are explained in [01](01-concepts.md). Values are rounded to 0.001.

## keys

| Field | Meaning |
|---|---|
| `x` | mm from the left edge |
| `y_from_bottom` | mm up from the bottom edge |
| `arcs` | its three arc names, in A, B, C order |
| `tap` | character; absent on an unlabelled single key |
| `swipes` | dart keys only: six entries |

Each swipe is `{ "arc": "A5", "angle_deg": 36, "char": "-" }`, listed as A+, A−, B+, B−, C+, C−. `angle_deg` is a whole number from −180 to 180, counter-clockwise from the positive x direction. `char` may be `""`.

## settings

| Field | Type | Meaning |
|---|---|---|
| `mode` | string | `"flex"` for layouts made as described here |
| `N`, `m`, `n` | integer | Grid size and arc counts |
| `key` | number | Key diameter, mm |
| `arcs` | 3 × `{u, v, r}` | Boundary arcs A₀, B₀, C_N |
| `guess` | 3 × [x, y] | Corner positions AB, AC, BC, used to choose between two crossings |
| `wA`, `wC`, `p` | number | Starting-grid constants |
| `warp` | [n, n, n] | Normally zeros |
| `flex.skew`, `flex.bunch` | 3 numbers | Spacing, per boundary arc (A, B, C) |
| `flex.slide` | `{"e:t": number}` | Offset of boundary key `t` on arc `e` (0, 1, 2), in fractions of the arc |
| `flex.far`, `flex.mid` | 3 numbers | Bend offsets per family, percentage points |
| `flex.nudge` | `{"f:id": number}` | Bend offset of one arc; `f` family, `id` = i, j or k |
| `pts` | 3 × (three [x,y] or null) | Editing handles on the boundary arcs |
| `turn` | number | Accumulated rotation in degrees, for the slider readout |
| `off` | ["i,j"] | Removed positions |
| `labels` | `{"i,j": {multi, c}}` | Key characters |
| `ease` | ["i,j:slot"] | Positions ranked easiest first |
| `freq` | string | Custom character order for auto-assignment |
| `name` | string | Layout name |

`off`, `labels`, `ease`, `freq`, `name` and `turn` may be absent.

**Labels:** `multi` is true for a dart key. `c` always has seven entries: `[tap, A+, A−, B+, B−, C+, C−]`. A slot's number in `ease` is its index in `c`. A single-character key uses only `c[0]`.

## Special characters

In this file (both in `labels` and in `keys`), keys that do not type a visible character are stored as single code points:

| Meaning | Stored as |
|---|---|
| Space | `" "` |
| Backspace | `"\b"` |
| Enter | `"\n"` |
| Tab | `"\t"` |
| Shift | `"\u000f"` |
| Left, Right, Up, Down, Home, End, Page Up, Page Down | `"\uE000"` to `"\uE007"`, in that order |
| Accent marks | the spacing form: `´ ¨ ˋ ˆ ˜ ¸ ˚ ˇ ¯ ˘ ˛ ˝` |

## Abridged example

```json
{
  "units": "mm",
  "screen": [70, 155],
  "settings": {
    "mode": "flex", "N": 3, "m": 4, "n": 4, "key": 8,
    "wA": 1.4918, "wC": 1, "p": 0.9938, "warp": [0, 0, 0],
    "arcs": [ {"u": 4.7, "v": 14.1, "r": 60.8},
              {"u": 69.6, "v": 11.8, "r": 39.4},
              {"u": 49, "v": 73.9, "r": 45.6} ],
    "guess": [[15.08, 48.37], [66.59, 74.89], [35.07, 30.52]],
    "flex": { "skew": [0,0,0], "bunch": [0,0,0], "slide": {},
              "far": [0,0,0], "mid": [0,0,0], "nudge": {} },
    "labels": { "0,0": { "multi": false, "c": ["q","","","","","",""] } }
  },
  "arcs": [ { "name": "A1", "corner": "br", "u": 4.7, "v": 14.1, "radius": 60.8 } ],
  "keys": [ { "x": 15.08, "y_from_bottom": 48.37, "arcs": ["A1","B1","C4"], "tap": "q" } ]
}
```
