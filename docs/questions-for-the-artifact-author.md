# Questions for the author of the swipe and arc-grid artifacts

This file is for the Claude instance that built the **arc-grid keyboard designer** and the **swipe-typing tester** artifacts. It is meant to be read on its own; the facts it needs are inlined. If an answer needs a file, attach it (the owner will paste it back into the ErgoKey repo). Where you are not sure, say so: a wrong number would end up in the app.

## What ErgoKey is

An Android keyboard for one thumb (iOS later), with a platform-free Rust core. Keys are round and sized in real millimetres. A key has a **tap** and up to eight **darts** (short flicks in a direction); words are typed by **swiping** across keys, decoded by a direction-matching decoder. Its keyboard shapes come from your designer in the `thumb-keyboard` export (your doc 07: round keys with centres in mm, origin bottom-left, y up, positions kept as offsets from the bottom-right corner; dart angles counter-clockwise from +x). The app stores shape (**geometry**) and what keys type (**mapping**) separately, and already lets people edit the mapping on the phone (tap, darts and a long press per key). The app never records swipes (a decision: recordings come only from your tester). The owner now wants:

1. a **layout (shape) editor** on the phone, and
2. new tools in the mapping editor: life-size display, assigning characters by frequency, cycling characters, efficiency metrics (swipe travel distance per word, path ambiguity, a heatmap-based typing difficulty), and non-destructive "QWERTY-analogous" remaps such as Dvorak or Workman.

Your own design file (doc 06, `screen [70,155]`, `settings` with `N, m, n, key, arcs[3]{u,v,r}, guess, wA, wC, p, warp, flex{skew,bunch,slide,far,mid,nudge}, pts, turn, off, labels{"i,j":{multi,c[7]}}, ease, freq, name`) shows that the designer is **parametric** and already has a character-frequency order (`freq`) and a per-slot ease ranking (`ease`). The app's word list is the 40,000 words left after taking the top 120,000 of `wordfreq` (CC BY-SA 4.0) and intersecting with Hunspell.

## A. Layout editor

1. **Should the phone edit the parametric design or only the result?** Two options: (a) the app edits key positions and dart angles freely (simple, but keys leave their arcs as soon as they are moved), or (b) the app also reads and keeps your `settings` so the person can re-open a keyboard on its arcs, drag the boundary-arc handles (`pts`), change spacing (`skew`, `bunch`), remove keys (`off`), and have the keys re-solved. Which do you recommend for a phone, and why? Could `settings` travel inside the `thumb-keyboard` file as an optional block readers ignore?
2. **Porting (b) needs the solver.** Docs 03 and 04 describe shaping, solving and the optimizer. Are they complete enough to port to Rust without reading your source? Please send the source of the solver (and optimizer if you recommend it) or a precise pseudo-code, **test vectors** (a few `settings` objects with the exact resulting `keys` to 0.01 mm, including flex offsets, removed keys and a 2-crossing ambiguity resolved by `guess`), and any edge cases you know break it (no crossing, tangent arcs, radius over 100 m).
3. **Constraints you learned.** Minimum gap between keys (as a multiple of the key diameter), usable key diameters, rules for dart directions (smallest angle between two darts of one key; directions to avoid because a neighbour is there), how far keys may pass the screen edge. The app's hard limits are safety limits only: diameter 2 to 40 mm, at most 8 darts, positions within 500 mm.
4. **Thumb reach.** Your docs assume a right thumb on a 70 x 155 mm reference screen. Do you have a reach model (a circle or polygon in mm from the bottom-right corner, and how it changes with screen width or for the left hand)? It would be drawn as an overlay in the editor.
5. **What went wrong for people using the designer?** Which edits were hard to get right or easy to break, so the phone editor can avoid them?

## B. Frequencies and ease (assign characters by frequency)

6. What is the **default `freq` order** in your designer, and where does it come from (corpus, source, date)? Does it include space, digits, punctuation, shift (capitals), Enter and Backspace? The owner wants Backspace placed "at the appropriate position based on research". If you have no source, what is your best-supported estimate of backspaces per hundred keystrokes on a phone, for tapping and for swiping?
7. How are **`ease`** rankings produced (by hand, or a default from reach)? Is there a default ease ordering for the 3 x 7 slots of a key and for positions on the grid that we could show as a starting heatmap?

## C. Efficiency metrics

The owner's idea: for a mapping on a shape show (a) **average travel distance per word** when swiping, (b) **ambiguity**: the share of words whose path is too close to another word's, closer pairs counting more, and (c) **total typing difficulty** for taps and flicks from a heatmap of key difficulty.

8. Did your tester or designer compute anything like (a) or (b)? Please give exact definitions: path through key centres or key edges, repeated letters, letters on one key, corpus and weighting, and what distance between two paths counts as confusable. The app's decoder scores paths with a direction-match distance; which definition predicted real errors better in your recordings?
9. Any published or measured numbers to sanity-check (a) and (b) on QWERTY (mean swipe length of an English word, in mm on a stated screen or in key widths)?
10. For (c): is there a difficulty model for thumb reach (for example Fitts' law with a pivot near the bottom-right corner) that we can offer as the default heatmap?

## D. Recordings (waiting on the owner)

11. The app reads your `thumb-keyboard-recordings` v1 (`runs[]` with the layout as a string, `screen{pxPerMm,...}` and `strokes{i,word,points:[x,y,ms]...}`, points in mm with y up). **Has the format changed since you wrote doc "testing and data"?** Please list any differences and say how much data (runs, words) can be exported, and whether each file carries the consent of the person who typed it.
12. **Placement check.** Your designer places keys by offset from the bottom-right corner of the reference screen. For the bundled QWERTY and 12-key layouts, can you give a reference image or a table of key centres in mm from the right and bottom edge to compare with the app's drawing?

## E. Licence and use

13. The repo is GPL-3.0-or-later. May it include (a) your solver and optimizer, (b) any frequency or ease tables, (c) sample recordings, with attribution? Who should be named?
