# 0006. Layout units are real millimetres

## Context
The layout designer and the swipe tester draw the keyboard so that the layout's reference width (70 mm) fills a chosen "screen width" setting, not the phone's real density, so what they call millimetres is not a physical length. The owner measured the QWERTY keys with a ruler: the layout says 8 mm, the artifact drew about 6 mm, and the first version of the app (sized from the density Android reports) drew about 7 mm. Android's reported density is therefore also wrong on the owner's phone (it reports about 70 mm of screen width; the real width is about 61 mm). The size the owner designed and judged at is the artifact's: 6 mm.

## Decision
- Layout files are in real millimetres.
- The bundled layouts (`QWERTY.json`, `12-key.json`) were scaled by 0.75 about the origin (positions, key diameter, swipe threshold and reference screen size), so QWERTY keys are 6 mm and 12-key keys 7.5 mm. Dart angles do not change.
- The app sizes the keyboard from the screen's real width, `pxPerMm = short side in px / screen width (mm)`. The width defaults to what Android reports, which can be wrong, so the test app offers a calibration: measure the on-screen 30 mm bar with a ruler and enter the length; the width is corrected from that. The settings screen (M2) carries the same calibration.
- Layout y = 0 is the bottom of the keyboard area, so keys keep the height above the bottom edge that the layout gives them.

## Consequences
- Bundled layouts now have a 52.5 x 116.25 mm reference screen.
- `*-arcs.json` design files and the designer artifact are in the old units until the designer's scale is fixed; layouts exported from it before that need the same 0.75 scaling.
- Numbers in the research docs (key diameters 8 and 10 mm, thresholds, flick lengths) are in the old units.
- The overlap check accepts keys that touch or differ by rounding (distance at least 0.97 of the diameter).
- Until a phone is calibrated, keys may be off by the error in Android's reported density.

## Revisit when
The designer is corrected and layouts are re-exported, or a reliable way to read true screen size is found.
