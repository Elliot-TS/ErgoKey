# 0010. Nothing above the keyboard; a fan instead

## Context
A one-thumb keyboard with real-millimetre keys is already tall (the QWERTY layout is about 100 mm high). The first version put a strip above the keys with suggestion chips and a layout-switch button, which made the keyboard window taller still and covered more of the app behind it.

## Decision
The keyboard window is the keys and a thin margin (1.5 mm), nothing more. Anything that used to live above the keys opens on demand as a **fan**: a partial pie drawn over the keys, always straight away from the thumb's anchor corner (bottom right, bottom left when left-handed), like the key arcs. It never turns and is always centred where the thumb pressed; whatever falls outside the keyboard window is simply not drawn.

- A fan is chosen by direction and lifted off: move toward an item, lift to choose it. Lifting without moving (under 2.5 mm) chooses nothing.
- Items are segments of one ring around a hub. A second ring opens beyond an item that has children: out and then sideways picks a child, out alone picks the item. Sizes are real millimetres.
- Words run along their own spoke, reading outward (turned over on the left so they are never upside down); a long word shrinks to fit.

**One fan exists: the menu fan.** Hold a space key (a key whose tap types one space; adjustable hold time). After a word swipe it offers that swipe's up to four words, best in the middle, each with its capitalised and upper-case forms as a second ring (word fields only; never in password or no-learning fields), and **Fit** and **Settings**. Switching keyboard is done in the app, not here.

The swipe itself is typed at once. There is no pause trigger: the user only learns afterwards whether the word was right, and people often hesitate mid-swipe anyway. Other ways to bring the fan up may be tried after real use.

## Look
Ring segments with a constant-width gap (parallel edges, not equal angles), softly rounded corners and no border. The inner and outer edges are true arcs: corners are rounded by shrinking the shape and stroking it with a round join, not with a corner-rounding path effect (which flattened the short inner arc into a V). Dark themes use a calm raised grey with light text (a white segment would glare in low light); light themes use near-white segments over a darker backdrop with a soft shadow; the selection is the accent. A medium-weight font with equal padding. Prototypes of other looks: `docs/design/fan-options/`.

## Ideas, in the order I would build them
- A quick dart on space right after a swipe cycles to the next word with no fan at all.
- Hold a letter for its accents; hold shift for case; hold backspace for delete word or sentence; hold enter for the field's actions. All reuse the same fan.
- After a user has used the fan many times, skip drawing it when the finger has already moved toward an item (expert flicks), keeping the haptic ticks.
- A per-keyboard choice of which key opens the menu, once keyboards carry that in the mapping (decision 0009).

## Consequences
- The keyboard is as short as the layout and the user's fit allow; the window never grows because of suggestions.
- The fan covers keys while it is open. That is acceptable because the finger is busy with it and it closes on lift.
- The geometry is plain code with no Android types (`Fan`, `FanGeometry`), unit tested.
- A user who never holds a space key never sees any of it.

## Revisit when
Testing on phones shows the hold time collides with normal typing, or the fan is hard to read on small phones.
