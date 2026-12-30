# 0004. v1 imports layouts; no in-app editor

**Status:** Accepted (owner).

## Context
Shape editing needs a port of the arc solver and optimizer; mapping editing is smaller but still substantial. The designer artifact already does both.

## Decision
v1 has no layout editor and no character mapping editor. Layouts are designed in the artifacts and imported as `thumb-keyboard` JSON.

## Consequences
- Import validation is a first-class feature.
- Bundled presets are read-only; users duplicate to rename.
- Editors, when built, reuse the same JSON and renderer.

## Revisit when
v1 is stable and users ask to edit on the phone.
