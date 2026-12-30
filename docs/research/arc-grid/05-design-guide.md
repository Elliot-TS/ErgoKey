# Design guide

## A workflow that works

1. **Pick the grid size.** A full grid has `(N+1)(N+2)/2` positions. Trim with `m` and `n` and remove single keys to reach the count you want.
2. **Set the key diameter.** Around 8 mm suits a 30-odd key layout with letters on their own keys; around 10 mm suits a 12-key dart layout.
3. **Place the boundary arcs** where the thumb comfortably sweeps. Drag their three handles.
4. **Adjust spacing** (skew, bunching, single keys), then **curvature** (middle and far bend).
5. **Remove** the positions you do not need.
6. **Move and rotate** the finished grid into place.
7. **Optimize**, locking any boundary arc you want to keep.
8. **Try it** at real size with a thumb.

## Things to know

- **The arcs need not be concentric or equal in radius.** Forcing either removes freedom you will want.
- **Arc counts need not match between families.** `m` and `n` can differ from `N+1`.
- **Removing a key is free.** It never moves other keys.
- **A crossing of two arcs is not a key.** Keys come only from grid indices. Any other place where arcs cross inside the grid is an unwanted crossing: it does no functional harm but confuses the picture.
- **Curvature is a request.** If a warning says curves differ from what was asked, the crossings forced them. Ease the request or change spacing.
- **Short arcs can look odd.** An arc through only two or three keys may curve much more tightly than its neighbours, because little constrains it.
- **Larger grids are stiffer.** Freedom is `(N−1)(14−N)/2`, so as N approaches 14 there is little room to shape.
- **Left-handed layouts:** mirror x.

## Rebuilding arcs from key positions

If you have only key positions and which keys share an arc:

- With 3 or more keys, fit a circle by least squares. For an exact layout the error is tiny (about 0.001 mm with three-decimal coordinates).
- With 2 keys, positions do not determine the curve. Use the arc data from the layout export instead of guessing.
- With 1 key (corner arcs), likewise.

## Checking a layout

A good layout has: every key on all three arcs, no unwanted crossings, no overlapping keys, small gaps between neighbours, and no key past a screen edge. Dart keys also need their swipe directions well separated (see [08](08-dart-keys.md)).
