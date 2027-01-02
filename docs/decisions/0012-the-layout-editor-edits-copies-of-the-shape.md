# 0012. The layout editor edits copies of the shape

## Context
Until now keys could not move: the shapes came from the designer (decision 0009 kept geometry apart from mapping, and v1 had no layout editor). The owner wants to change a keyboard's shape on the phone: move keys, add and remove them, change their size and the directions of their darts.

## Decision
- **What the editor changes:** a key's position, adding a key, deleting a key, a page's key diameter and swipe threshold, and a key's dart directions and their count. Pages (layers) are not added or removed in this version, and a key's id never changes.
- **It always works on a copy.** The bundled keyboards are never changed. Editing one makes "a keyboard of my own": a full `thumb-keyboard` version 2 package in private storage, under a new id and name, carrying every mapping the source had (the person's own mappings are folded into it, so the copy is self-contained and is never confused by a mapping file made for the original shape). Editing one's own keyboard saves over it the same way.
- **Free-form, not arc-locked.** Keys move anywhere inside the limits. The designer's arc model (ring centres, spacing) is not edited on the phone in this version; whether to carry it in the file is open (questions for the designer's author are in `docs/questions-for-the-artifact-author.md`).
- **Every edit is checked by the core, not the screen.** After each change the whole package is written out and read back under the import rules (decision 0007: size, key and dart counts, ranges, ids, names) and validated in every mapping: no overlapping keys, no empty page, every layer still has a key back to base. An edit that fails any of this is refused and the package is left exactly as it was. The screen shows the reason and the key stays where it was.
- **Mappings follow the shape.** Deleting a key removes what every mapping gave it. A new key types nothing. Changing a key's number of darts keeps the labels of the darts that remain (by position) and drops the labels of darts cut off the end; the screen says so before it happens. Changing only an angle keeps every label.
- **Undo and redo** on the screen are snapshots of the package text (a few dozen at most), so they cannot disagree with the core.
- **Darts closer than 30 degrees** stay a warning, as on import.
- The editor never reads or records anything a person types; it deals only with shape numbers.

## Consequences
- Decision 0004 (v1 imports layouts; no editor) is superseded for shapes: import stays, and the editor adds a way to make a shape.
- Moving a key to overlap its neighbour is refused rather than allowed and flagged, so a keyboard saved by the editor is always one the import check accepts.
- Because a copy carries its mappings inside, a keyboard of one's own has at most 8 mappings in all, like any package.

## Revisit when
The designer's author says whether the arc parameters should travel in the file, and after real use shows whether free-form moves are enough.
