# 0004. v1 imports layouts; no in-app editor

## Context
Shape editing needs a port of the arc solver and optimizer; mapping editing is smaller but still substantial. The designer artifact already does both.

## Decision
v1 has no layout (shape) editor. Shapes are designed in the artifacts and imported as `thumb-keyboard` JSON. A character mapping editor, which changes only what keys type, is planned before the tutorial (roadmap M8, decision 0009).

## Consequences
- Import validation is a first-class feature.
- Bundled presets are read-only; users duplicate to rename.
- The mapping editor reuses the same package format and renderer; a shape editor, if ever built, does too.

## Revisit when
v1 is stable and users ask to edit on the phone.
