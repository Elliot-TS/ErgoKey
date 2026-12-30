# Concepts

## The idea

There are three families of arcs, **A**, **B** and **C**. Every key lies on exactly one arc of each family, at a **triple crossing**. Arcs in a family run roughly side by side but need not share a centre. Together they form a curved triangular grid in which a key has up to six neighbours.

Arcs suit a thumb keyboard because a thumb moves in curves. The arcs can follow natural sweeps, but they do not have to.

Three **boundary arcs**, one per family, enclose the grid. The designer chooses them, then controls two things inside:

- **Spacing:** where the keys fall along each boundary arc.
- **Curvature:** how each family's bend changes from its boundary arc to the opposite corner, including bowing the other way.

Arbitrary arcs do not meet three at a time. So spacing and curvature are treated as **targets**, and a solver finds the nearest arrangement in which every crossing is exact.

## Indexing

`N` is the number of steps along each side, so a full side has `N+1` keys. A key is `(i, j)` with `i, j ≥ 0` and `k = i + j ≤ N`. It lies on arcs Aᵢ, Bⱼ and Cₖ.

Example with `N = 3` (schematic, arcs drawn straight):

```
          (0,3)
        (0,2) (1,2)
     (0,1) (1,1) (2,1)
  (0,0) (1,0) (2,0) (3,0)
```

| Term | Meaning |
|---|---|
| Boundary arcs | A₀, B₀ and C_N |
| Corner keys | Where two boundary arcs meet: AB = (0,0), AC = (0,N), BC = (N,0) |
| Corner arcs | A_N, B_N and C₀, each through only one key |
| m, n | How many A and B arcs are used. Fewer than N+1 trims a corner off |
| Removed key | A grid position deliberately left without a key |
| Bend | An arc's curvature as a percentage of its family's boundary arc |

### Names used in the exported files

Arcs are numbered from 1, starting at the boundary arc:

| Internal | Name |
|---|---|
| Aᵢ | `A{i+1}` |
| Bⱼ | `B{j+1}` |
| Cₖ | `C{N−k+1}` |

So `A1`, `B1` and `C1` are the boundary arcs. For a key named on `Aa`, `Bb`, `Cc`: `i = a−1`, `j = b−1`.

## Coordinates

Millimetres. The origin is the bottom left of a 70 × 155 mm reference screen, x to the right, y up. Everything assumes a right thumb reaching from the bottom right.

Arc centres are often given from the bottom-right corner instead: `u` leftward from the right edge and `v` up from the bottom, so the centre is `(70 − u, v)`.

## Parameters

| Parameter | Numbers | Range | Example |
|---|---|---|---|
| Boundary arcs (`u`, `v`, radius each) | 9 | radius ≥ 15 mm when optimizing | see the worked example |
| Starting-grid constants `wA`, `wC`, `p` | 3 | positive | 1.4918, 1, 0.9938 |
| Grid size `N`, `m`, `n` | 3 integers | N 2–15; m, n 2 to N+1; m+n−2 ≥ N | 3, 4, 4 |
| Spacing: non-corner boundary key positions | 3(N−1) | kept in order | from the starting grid |
| Curvature: bend of each arc joining two boundary keys | 3(N−1) | −300 to 300% | from the starting grid |
| Curvature: bend of each corner arc | 3 | −300 to 300% | from the starting grid |
| Key diameter D | 1 | 3–14 mm | 8 mm |

The optimizer may move boundary arcs further than any slider suggests, and stored offsets are not limited to the displayed range.

## Degrees of freedom

Each interior key imposes one condition: its third arc must pass through the point where the other two cross. With the boundary arcs fixed, a full grid has

```
3(N−1) boundary positions + 3(N−1) bends − (N−1)(N−2)/2 interior keys = (N−1)(14−N)/2
```

free values. For N = 3 that is 11, and the boundary arcs and corner arcs add 12 more. Beyond N = 14 there are more conditions than unknowns, so exact solutions are not expected in general, although numerical trials found them for the inputs tried up to N = 15.

## The pipeline

1. Boundary arcs and three constants give a **starting grid** by formula.
2. Spacing and bend settings turn it into **targets**.
3. A **solve** moves as little as possible from the targets so every crossing is exact.
4. The result is **checked** for unwanted crossings, overlap and screen fit.

An optional **optimizer** repeats this while adjusting the settings.
