# Dart keys

A dart key does one thing on a tap and six more on short directional swipes. The six directions run **along the three arcs through that key, both ways**. So they differ from key to key and follow the lines of the grid.

Slots, in order: `tap, A+, A−, B+, B−, C+, C−`.

## Computing the angles

For each family f (A, B, C) at key K = (i, j):

**1. Take the tangent.** With the arc of family f through K written as `a(x²+y²)+bx+cy+d=0`, the normal at K = (x, y) is

```
g = (2a·x + b, 2a·y + c)
t = (−g_y, g_x) / |g|
```

For a circle with centre (cx, cy) this is simply `t ∝ (−(y − cy), x − cx)`. It also works for straight lines (a = 0).

**2. Decide which way is "+".** Build a reference vector along the arc:

| Family | Grid step (Δi, Δj) | "+" points toward | Fallback chord |
|---|---|---|---|
| A | (0, +1) | higher j | AC − AB |
| B | (+1, 0) | higher i | BC − AB |
| C | (+1, −1) | higher i | BC − AC |

- If the key one step ahead exists, `ref = ahead − K`.
- Otherwise, if the key one step behind exists, `ref = K − behind`.
- Otherwise use the fallback chord between corner keys.

A removed key still counts as existing here, because its position is still known.

If `t · ref < 0`, replace `t` with `−t`.

**3. Read the two angles.**

```
angle(+) = atan2(t_y, t_x)
angle(−) = atan2(−t_y, −t_x)      // exactly 180° away
```

Angles are counter-clockwise from "right" with y up. In screen pixels, where y grows downward, negate dy before using `atan2`.

## Example

The comma key of a QWERTY layout:

| Slot | A+ | A− | B+ | B− | C+ | C− |
|---|---|---|---|---|---|---|
| Angle | 36° | −144° | −43° | 137° | −96° | 84° |
| Types | `-` | `?` | `!` | `"` | `.` | `'` |

## Reading a dart

```
on touch down:  key = nearest centre within 0.575 × D     (else ignore)
on release:     v = release − start
                if key has no swipes, or |v| < threshold:  tap
                else: the direction u with the largest u · v
```

- The threshold is 3 mm by default.
- Only the start and end points matter, not the path.
- Show the chosen character in a preview bubble above the key while the finger is down, updating as it moves.

The largest dot product and the nearest angle give the same answer, since all `u` have length 1.

## Keeping darts distinct

The three arcs through a key are not necessarily 60° apart. If two cross at a shallow angle, two pairs of directions sit close together.

- Warn when any two directions are **less than 30° apart**.
- To fix it, change curvature or spacing so the arcs cross more steeply, or leave one of the close slots empty.
- In labels and editors, it is fine to **draw** crowded characters spread to at least 40° apart. Keep the true angles for reading touches. An empty slot (`null`) is still matched: a swipe nearest to it produces nothing rather than passing to a neighbour.

## Choosing what goes where

Rank every position (each tap and each dart direction) from easiest to hardest, then fill them in order of character frequency. Taps are generally easier than darts. Put rarely used or compose characters in the hardest slots, and assign cursor keys by hand.
