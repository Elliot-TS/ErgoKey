# Optimizer

The optimizer adjusts the designer's settings so keys pack tightly with little overlap. Every trial runs the full solve, so everything it keeps has exact crossings. Removed keys are ignored in all measurements.

## Goals, in order

1. Fewest keys that overlap another key.
2. Least total overlap: sum of `D − distance` over overlapping pairs.
3. Smallest total gap between neighbours.

Grid distance is `h = max(|Δi|, |Δj|, |Δ(i+j)|)`. Keys at distance 1 are linked. If removed keys split the rest into groups, also link the groups by their shortest connections. Total gap is the sum of `max(0, distance − h·D)` over linked pairs.

## What it may change

| Group | Variables | Default limit per run |
|---|---|---|
| Boundary arcs | centre and radius of each unlocked arc | ±8 mm, radius ≥ 15 mm |
| Bends | middle and far offsets, single-arc offsets (not corner arcs) | ±100 points |
| Spacing | skew, bunching, single-key offsets | ±0.5 (skew, bunching); ±0.3/N (keys) |

Each group can be switched off and each boundary arc locked. Skew and bunching stay within −1 to 1. Scale every variable to [0,1] over its allowed range.

## Acceptable layouts

- The solve meets all crossings and every position has a solution.
- Keys pass the screen edges by no more in total than at the start (0.001 mm tolerance).
- No more unwanted crossings than at the start.

A run needs a starting layout whose crossings are all met.

## Method 1: gradient descent (default)

A count changes in whole steps, so descent works on a smooth substitute:

$$f=\mu\sum_{a<b}\max(0,D'-d_{ab})^2+\sum_{links,\,g>0}\big(\sqrt{g^2+0.01}-0.1\big)+[e>0](\mu e^2+e)$$

`d_ab` is the distance between keys, `D' = D + 0.02`, `g = d − h·D'` for a linked pair, `e` the increase in off-screen distance. The overlap weight `μ` starts low, so keys can pass through one another, then grows.

One round is 240 iterations, `q` running 0 to 1:

- `μ = 2 · 1000^min(1, 1.25q)`
- learning rate `0.025 · 0.03^q` (scaled units)

Each iteration:

1. Estimate the gradient by finite differences (step 1e-5, inward from a limit; zero if the solve fails).
2. Take an Adam step (β₁ = 0.8, β₂ = 0.98) and clip to [0,1].
3. If the result has no valid solution, discard it and halve a step multiplier; abandon the round below 0.01. After a good step multiply it by 1.3, up to 1.

The first round starts from the current layout, later rounds from the best so far plus Gaussian noise of 0.03, 0.1 or 0.3 in turn.

## Method 2: trial and error

A (1+1) evolution strategy, which needs no gradient:

- Propose `x + σ·A·z`, with `z` standard normal, clipped to [0,1].
- Accept if the cost `40·(overlapping keys) + 60·overlap + gap` does not rise.
- Adapt the step size `σ` toward an acceptance rate of 2/11, and adapt the matrix `A` after each success so that it learns useful directions.
- Restart from the best layout (sometimes with a small or large shake) when `σ` falls below 2e-4 or nothing has improved for `40n + 600` trials.

## Keeping the best

With either method, compare each candidate with the best using the three goals in order (overlaps within 0.001 mm count as equal), and replace it only if the candidate is also acceptable. The smoothed cost steers the search but never decides what is kept.

## Running it

Default run time is 30 s, with an early stop that keeps the best. Restarts are random, so two runs can differ. Finite differences cost one solve per variable per iteration, so large grids would benefit from analytic derivatives.
