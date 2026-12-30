# Shaping and solving

## Start

Build the grid from [02](02-starting-grid.md), always as the **full** triangle (m = n = N+1). Record:

- the position `t ∈ [0,1]` of each boundary key along its arc, measured by angle;
- the signed curvature of every other arc;
- the tangent direction of each corner arc at its corner;
- every interior key position, as a starting guess.

Positions along the boundary run from AB to AC on A, AB to BC on B, and AC to BC on C.

## Arc families

| Arc | First end | Second end | Position across family τ |
|---|---|---|---|
| Aᵢ, 0<i<N | (i, 0) on B₀ | (i, N−i) on C_N | i/N |
| Bⱼ, 0<j<N | (0, j) on A₀ | (N−j, j) on C_N | j/N |
| Cₖ, 0<k<N | (0, k) on A₀ | (k, 0) on B₀ | (N−k)/N |
| A_N, B_N, C₀ | through corner BC, AC, AB | — | 1 |

Boundary arcs are at τ = 0.

## Spacing targets

For each non-corner boundary key, start at `t` and apply skew `w`, bunching `b` and the key's own offset `δ`, in that order:

$$t_1=\frac{e^{2w}t}{e^{2w}t+1-t},\qquad t_2=\frac{t_1^{q}}{t_1^{q}+(1-t_1)^{q}},\;q=e^{1.2b},\qquad t^*=t_2+\delta$$

Positive `w` moves keys toward `t = 1`. Positive `b` moves them toward both ends. Then force neighbours at least `0.15/N` apart so keys cannot swap order.

## Curvature targets

Curvature is positive when the arc's centre is to the left of the direction from first end to second. With `κ_b` the family's boundary-arc curvature, the **bend** of an arc is `β = 100·κ/κ_b`: 100 matches the boundary arc, 0 is straight, negative bows the other way. The target is

$$\beta^*=\beta_{start}+\Delta_{far}\,\tau+\Delta_{mid}\,4\tau(1-\tau)+\nu$$

`Δ_far` sets the end away from the boundary arc, `Δ_mid` the middle, `ν` one arc alone. It helps to show the designer actual values (`β_start + offset`) while storing offsets.

## Arc equations

For an arc with ends P, Q: M is the midpoint, h half of |PQ|, n̂ the left unit normal of PQ.

$$g(X)=\tfrac{\kappa}{2}\big(|X-M|^2-h^2\big)-\sqrt{1-\kappa^2h^2}\;(X-M)\cdot\hat n$$

This is smooth through `κ = 0`, and near the arc `g` is close to distance in mm. Keep `|κh|` just below 1. The form always means the arc shorter than a half circle.

A corner arc through corner V with tangent d̂ (left normal d̂⊥):

$$g(X)=\tfrac{\kappa}{2}|X-V|^2-(X-V)\cdot\hat d_\perp$$

Its bend affects no key, so it takes its target exactly.

## The solve

Unknowns:

- `σ`: distance of each non-corner boundary key along its arc, `t × arc length` (mm);
- `s = κ·h₀²/2`: the bulge (mm) of each arc joining two boundary keys, `h₀` being its half length in the starting grid;
- `X`: the position of each interior key (mm).

Constraints, for every interior key:

$$g_{A_i}(X_{ij})=g_{B_j}(X_{ij})=g_{C_{i+j}}(X_{ij})=0$$

Among all solutions take the one nearest the targets:

$$\min_v\;\tfrac12\sum_n W_n(v_n-v_n^*)^2\quad\text{subject to}\quad c(v)=0$$

| Unknown | Weight | Target |
|---|---|---|
| σ | 4 | spacing target |
| s | 1 | curvature target |
| X | 0.0001 | starting-grid position |

Iterate from `v = v*`, with `J` the Jacobian of `c` (finite differences are fine):

$$(JW^{-1}J^{T}+\varepsilon I)\,y=c(v)+J(v^*-v),\qquad v_{new}=v^*-W^{-1}J^{T}y$$

- `ε = 1e-9`. Shorten any step that moves an unknown more than 4 mm.
- Stop when max |c| < 1e-9 mm (after at least 6 iterations) or after 30.
- If max |c| is still above 0.001 mm, say the crossings are not all met and do not treat the layout as valid.

Because of these weights, boundary keys hold their places well and curves give way first. Report when an actual bend differs from the requested one by more than a few points.

## Removed keys and trimming

Removed positions **stay in the constraints**, so removing a key never moves the others. With `m` or `n` below `N+1`, keys with `i ≥ m` or `j ≥ n` are dropped.

## Moving and rotating

Apply one rigid motion to the three boundary arc centres and to anything stored in screen coordinates (corner guesses, control points). Spacing and bend are relative, so the whole grid moves unchanged.

## Editing an arc by three points

Show the two corners and the middle of a boundary arc as handles. Fit a circle through the three points after each drag. Reject the change if the three arcs would no longer form a triangle, and reject near-collinear points (radius over 600 mm).

## Checks

- **Unwanted crossings:** intersect every pair of arcs. Count a point only if it is inside the grid outline, more than 0.8 mm from every grid position, and on the drawn part of both arcs.
- **Drawn part:** the span covering the arc's keys plus a short extension, not the full circle.
- **Overlap:** two keys overlap when their centres are closer than D.
- **Screen:** a key is off screen when its circle passes an edge.

## Worked example

Use this to verify an implementation. Screen 70 × 155, N = 3, m = n = 4, D = 8, wA = 1.4918, wC = 1, p = 0.9938, no skew, bunching or offsets.

| Boundary arc | Centre (x, y) | u, v | Radius |
|---|---|---|---|
| A₀ | (65.3, 14.1) | 4.7, 14.1 | 60.8 |
| B₀ | (0.4, 11.8) | 69.6, 11.8 | 39.4 |
| C₃ | (21.0, 73.9) | 49, 73.9 | 45.6 |

Corner guesses: AB (15, 48), AC (66.6, 75), BC (35, 30.5).

Expected: `O = (15.48, 37.02)`, `ρ = −688.88`, and keys `(i, j)`:

| i \ j | 0 | 1 | 2 | 3 |
|---|---|---|---|---|
| 0 | (15.08, 48.37) | (21.69, 56.46) | (40.48, 69.60) | (66.59, 74.89) |
| 1 | (22.27, 44.57) | (37.55, 48.51) | (59.24, 49.06) | |
| 2 | (30.47, 37.25) | (44.83, 35.02) | | |
| 3 | (35.07, 30.52) | | | |

Bends from each boundary arc to the opposite corner arc: A 100, 73, 27, −2; B 100, 143, 130, 105; C 100, 111, 74, 30. The closest keys are 8.14 mm apart.
