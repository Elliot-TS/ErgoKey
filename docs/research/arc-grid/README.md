# Triple-arc key grids

How to lay out a one-thumb touchscreen keyboard so that every key sits where three circular arcs cross, how to save such a layout, and how to read swipes from it.

## Documents

| File | Contents |
|---|---|
| [01-concepts.md](01-concepts.md) | The idea, terms, coordinates, parameters, degrees of freedom |
| [02-starting-grid.md](02-starting-grid.md) | The closed-form grid that everything starts from |
| [03-shaping-and-solving.md](03-shaping-and-solving.md) | Spacing and curvature targets, the numerical solve, checks, a worked example |
| [04-optimizer.md](04-optimizer.md) | Automatic tight packing |
| [05-design-guide.md](05-design-guide.md) | Practical advice and pitfalls |
| [06-layout-json.md](06-layout-json.md) | The full layout export (design data) |
| [07-keyboard-json.md](07-keyboard-json.md) | The keyboard export (what a typing app needs) |
| [08-dart-keys.md](08-dart-keys.md) | Dart keys and how their angles are calculated |

## Which do I need?

- **Build a layout tool:** 01 to 04, then 06 and 08.
- **Build a keyboard app that reads an exported layout:** 07, plus "Reading a dart" in 08.
- **Design layouts:** 01 and 05.
