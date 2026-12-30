# The starting grid

If all arcs cross one common circle at right angles, finding triple crossings becomes a problem about straight lines, which has a formula.

## Arcs as vectors

Write every arc (circle or line) as

$$a(x^2+y^2)+bx+cy+d=0$$

`a = 0` is a straight line, so lines need no special case.

## The reference circle

Three circles with non-collinear centres have one radical centre `O`, the point with the same power `ρ` to all three:

$$\rho=|C_e-O|^2-r_e^2\qquad e\in\{A,B,C\}$$

where `C_e`, `r_e` are the centre and radius of boundary arc `e`. The circle about `O` with radius² = `ρ` crosses all three at right angles. `ρ` may be negative, so never take its square root.

With coordinates measured from `O`, every circle at right angles to the reference circle has `d = aρ`, so it is described by three numbers `q = (b, c, a)`.

Lift a point to a 3-vector and "lies on the arc" becomes linear:

$$\chi(P)=(x,\;y,\;x^2+y^2+\rho),\qquad P\text{ on arc }q\iff q\cdot\chi(P)=0$$

Three arcs share a point exactly when `det(q1, q2, q3) = 0`. For numerical conditioning, divide lengths by about the screen size (40 mm works).

## Triangle coordinates

Let `L` be the 3×3 matrix whose rows are the boundary arcs, `L_e = (−2(C_e − O), 1)`. Choose each row's sign so it is positive at the centroid of the three corner keys. Define

$$\lambda(P)=L\,\chi(P)$$

In these coordinates every arc is a **straight line** in the projective plane, and the boundary arcs are `λ_A = 0`, `λ_B = 0`, `λ_C = 0`. Finding circles that meet in threes is now finding lines that meet in threes.

## The formula

With `[n] = (pⁿ − 1)/(p − 1)`, and `[n] = n` when `p = 1`:

$$\lambda(i,j)=\Big(w_A\,p^{\,j}\,[i],\;\;[j],\;\;w_C\,([N]-[i+j])\Big)$$

Keys with the same `i`, the same `j` or the same `i+j` are collinear, so all three families are exact for any positive `wA`, `wC`, `p`. These constants control where keys fall along the sides. `p = 1` is the even case.

The line through an arc is the cross product of the `λ` vectors of two of its keys, and `q = Lᵀl`. A corner arc has only one key; take it as the line through that key that continues its family's pattern.

## Back to the screen

Solve `L u = λ(i, j)` for `u`. The lifted point is `χ(P) = t·u`, which gives a quadratic:

$$t^2(u_1^2+u_2^2)-t\,u_3+\rho=0,\qquad (x,y)=O+t\,(u_1,u_2)$$

The two positive roots mirror each other in the reference circle; take the one nearer the triangle. No real root means the key does not exist for these inputs.

## Choosing corners

Two boundary circles usually cross twice. Keep a rough guess for each corner (AB, AC, BC) and take the crossing nearest the guess. After each successful update, store the corners as the new guesses, so the grid follows its arcs continuously.

## Why this is not enough

The formula is exact but only reaches arcs at right angles to the reference circle, which limits how curvature can vary across a family. The next document removes that limit.

## Optional: warp

A second construction replaces the three lines-in-threes with a general cubic curve pattern that has three extra terms. It is controlled by a `warp` triple that is normally `[0, 0, 0]`. Most tools can leave it out.
