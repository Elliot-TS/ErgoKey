# 0006. Layout units are real millimetres

## Context
The layout designer and the swipe tester draw the keyboard so that the layout's reference width (70 mm) fills a chosen "screen width" setting, not the phone's real density, so what they call millimetres is not a physical length. The owner measured the artifact with a ruler: the centres of the top-left and top-right QWERTY keys (q and p) are 53.5 mm apart where the layout file says 64.6 mm, so the artifact drew everything at 0.83 of its stated size (keys just under 7 mm instead of 8 mm). That is the size the owner designed and judged at.

## Decision
- Layout files are in real millimetres.
- The bundled layouts (`QWERTY.json`, `12-key.json`) were scaled by 0.83 about the origin (positions, key diameter, swipe threshold and reference screen size), so QWERTY keys are 6.64 mm and 12-key keys 8.3 mm. Dart angles do not change.
- The app sizes the keyboard from the screen's real width, `pxPerMm = short side in px / screen width (mm)`. The width defaults to what Android reports, which can be wrong, so the test app offers a calibration: measure the on-screen 30 mm bar with a ruler and enter the length; the width is corrected from that. The settings screen (M2) carries the same calibration.
- Layout y = 0 is the bottom of the keyboard area, so keys keep the height above the bottom edge that the layout gives them.

## Consequences
- Bundled layouts now have a 58.1 x 128.65 mm reference screen.
- `*-arcs.json` design files and the designer artifact are in the old units until the designer's scale is fixed; layouts exported from it before that need the same 0.83 scaling.
- Numbers in the research docs (key diameters 8 and 10 mm, thresholds, flick lengths) are in the old units.
- The overlap check accepts keys that touch or differ by rounding (distance at least 0.97 of the diameter).
- Until a phone is calibrated, keys may be off by the error in Android's reported density.

## Revisit when
The designer is corrected and layouts are re-exported, or a reliable way to read true screen size is found.
