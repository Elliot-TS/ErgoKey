# 0010. Nothing above the keyboard; fans instead

## Context
A one-thumb keyboard with real-millimetre keys is already tall (the QWERTY layout is about 100 mm high). The first version put a strip above the keys with suggestion chips and a layout-switch button, which made the keyboard window taller still and covered more of the app behind it.

## Decision
The keyboard window is the keys and a thin margin (1.5 mm), nothing more. Anything that used to live above the keys opens on demand as a **fan**: a partial pie drawn over the keys, on the side away from the thumb's anchor corner (the part of the screen the hand does not cover), turned further if the screen edge is in the way.

- A fan is chosen by direction and lifted off: move toward an item, lift to choose it. Lifting without moving chooses the default (the best word), or nothing for the menu.
- Items sit on one or two arcs. Neighbouring items alternate between two radii so long words do not collide. A second ring opens beyond an item that has children: out and then sideways picks a child, out alone picks the item.
- Sizes are real millimetres, not pixels.

Two fans exist now:

1. **Menu fan (the only fan).** Hold a space key (a key whose tap types one space). After a word swipe it offers that swipe's up to five words, best in the middle, each with its capitalised and upper-case forms as a second ring (word fields only; never in password or no-learning fields), and **Fit** and **Settings**. Switching keyboard is done in the app, so it is not in the menu. The fan always opens straight away from the thumb's corner (bottom right, bottom left when left-handed), like the key arcs; it never turns to fit.

## Ideas, in the order I would build them
- A quick dart on space right after a swipe cycles to the next word with no fan at all (for people who learn the alternatives).
- Hold a letter for its accents; hold shift for case (caps lock, lower); hold backspace for delete word or sentence; hold enter for the field's actions. All reuse the same fan.
- Recent keyboards first, and the last choice under the thumb for a one-motion switch.
- After a user has used a fan many times, skip drawing it when the finger has already moved toward an item (expert flicks), keeping the haptic ticks.
- A tick of haptics as the finger crosses into each wedge (done now), and a different one for the second ring.
- A per-keyboard choice of which key opens the menu, once keyboards carry that in the mapping (decision 0009).

## Consequences
- The keyboard is as short as the layout and the user's fit allow; the window never grows because of suggestions.
- The fan covers keys while it is open. That is acceptable because the finger is busy with it and it closes on lift.
- The geometry is plain code with no Android types (`Fan`, `FanGeometry`), unit tested.
- A user who never holds a space key never sees any of it.

## Revisit when
Testing on phones shows the hold or pause time collides with normal typing, or the fan is hard to read on small phones.

## Look

The fan is drawn as one pie, not loose chips: a centre disc (lifting there chooses the default), a petal (ring sector) from the disc out to each label, the selected petal filled with the theme accent, and the second ring in the same style. The keys behind are dimmed. Labels sit on small plates at the petal ends so they read over any key.

### Look, revised (option E)

Words run along their own spoke, reading outward (turned over on the left so they are never upside down). Segments are ring sectors with a constant-width gap (parallel edges), softly rounded corners and no border; they use the theme's high-contrast bubble colour with the accent for the selection, so they stand out from the keys without an outline. A medium-weight font, with the same padding all round; a long word shrinks to fit. The fan never turns: it faces straight away from the thumb's corner, and if it would leave the view its centre moves inward (selection follows how far the finger moves from where the fan opened, and starts only after 2.5 mm of travel). Prototypes: `docs/design/fan-options/`.

## Revision: no pause trigger

An earlier version also opened the fan when a swipe paused at its end. That was removed: the swipe is typed straight away and the user only learns whether the word is right afterwards, and people often hesitate mid-swipe anyway. Fixing a word is done afterwards, by holding space. Other ways to bring the fan up may be tried after real use. Segment bases are true arcs: corners are rounded by shrinking the shape and stroking it with a round join, not with a corner-rounding path effect (which flattened the short inner arc into a V).
