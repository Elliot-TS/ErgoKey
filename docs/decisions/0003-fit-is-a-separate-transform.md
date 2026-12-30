# 0003. Fit is a separate transform, decoded in layout frame

**Status:** Proposed.

## Context
Users need scale, position and rotation to suit their thumb. Layout files are in millimetres, anchored bottom-right, and deliberately unscaled. Rotation changes dart angles.

## Decision
Store the layout untouched and keep the fit as `(scale, rotation, offset)` in settings, per hand. Draw and hit-test in device frame. Inverse-transform touches into the layout frame before gesture classification and decoding. The UI pivot (corner or centre) is not stored.

## Consequences
- Layouts stay shareable and reloadable; the decoder never knows about fit.
- Physical-millimetre thresholds must be divided by scale in the layout frame.
- Direction+ constants do not rescale and are not used in v1.

## Revisit when
Scaling visibly harms arc geometry or typing, which would point to re-solving arcs on device.
