# Questions for the author of the swipe and arc-grid artifact

This file is for the Claude instance that built the **arc-grid keyboard designer** and the **swipe-typing tester** artifacts. It explains enough about ErgoKey to answer without other context. Please answer in a Markdown file (or in the chat, and the owner will paste it back). Where you are not sure, say so rather than guess: a wrong number would end up in the app.

## What ErgoKey is

An Android keyboard for one thumb (iOS later). Keys are round and sized in real millimetres. A key can have a **tap** and up to eight **darts** (short flicks in a direction), and words are typed by **swiping** across keys. The keyboard shapes (`thumb-keyboard` JSON, described in [research/arc-grid/07-keyboard-json.md](research/arc-grid/07-keyboard-json.md)) came from your designer. The app reads them, draws them at true size, decodes swipes with a direction-matching decoder (decision 0002), and lets the person edit **what keys type** (the "mapping") on the phone. The owner now wants to edit **where keys are** (the "layout" or shape) on the phone too, and to add tools to the mapping editor. Details of what exists are in `docs/product-spec.md`, `docs/data-formats.md` and `docs/decisions/0009-*.md`.

## A. The layout (shape) editor

1. **Is a keyboard shape free-form or parametric in the designer?** Files contain only key centres and dart angles ("It carries no arc data"). Does the designer keep arc parameters (ring centres, radii, angular steps, spacing) that a phone editor could load to keep keys on their arcs while editing? If yes, what is the minimal parameter set, and could you add it to the export as an optional `arcs` block that readers can ignore?
2. **Which edits does the designer offer**, in the order people actually use them (move a key, shape a ring, change spacing, add or remove a key, change key size, set darts)? Which of them were hard to get right, and what went wrong for users?
3. **Constraints you learned.** Minimum gap between keys (centre to centre, in multiples of the key diameter), the smallest and largest key diameter that felt usable, how far keys may sit from the bottom-right corner, and any rule about dart directions (minimum angle between two darts of one key, directions to avoid because the neighbour key is there). The app's hard limits today are: diameter 2 to 40 mm, positions within 500 mm, at most 8 darts; those are safety limits, not comfort limits.
4. **Thumb reach.** Do you have a reach model (the region a right or left thumb reaches comfortably, given a screen width and how the phone is held)? A circle centre and radius, or a polygon, in millimetres from the bottom-right corner would be enough to draw a reach overlay in the editor.
5. **Do you have an auto-layout or optimiser** (the docs mention "shaping and solving" and an "optimizer")? Is the algorithm and its cost function written down well enough to port to Rust, and is it licensed so that the repo may include it (the repo is GPL-3.0-or-later)? If so, please list the files or give the pseudo-code.

## B. Character frequencies for "assign by frequency"

6. **A frequency ranking of everything typed on a phone**: letters, space, digits, punctuation, shift (capitals), return/enter and **backspace**. The owner asked that backspace "be inserted at the appropriate position based on research". Do you have a table or a source (corpus, paper, measured sessions from your tester)? If not, what is your best-supported estimate of how many backspaces there are per hundred keystrokes when typing on a phone (and how that differs for swiping)?
7. Which corpus would you use for English letter and word frequencies? (The app's word list is the top 40,000 words of `wordfreq`, CC BY-SA 4.0.) Are there other languages you tested or plan to?

## C. Mapping efficiency metrics

The owner's idea: show, for a mapping on a shape, (a) the **average travel distance per word** when swiping, (b) how **ambiguous** word paths are (share of words whose path is too close to another word's, closer pairs weighing more), and (c) the **total difficulty of tap/flick typing** using a user-painted heatmap of key difficulty.

8. Did your tester or designer compute anything like (a) or (b)? Please give the exact definitions: path length between key centres or through the key edges, how a word's path is built for repeated letters and for letters on the same key, how many words and which frequency weighting, and what distance between two paths counts as "confusable". The app's decoder compares paths with direction-match distances; if your definition differs, we would like to know which one predicted real errors better.
9. Any **published numbers** you trust to sanity-check (a) and (b) on QWERTY (for example the mean swipe length of an English word on a QWERTY keyboard in millimetres or in key widths)?
10. For (c): is there a known difficulty scale for thumb reach (for example a Fitts'-law model with the thumb's pivot at the corner), which we could offer as a default heatmap instead of making people paint one from nothing?

## D. Recordings and checks still waiting on the owner (for your information)

11. **Export format of recorded swipes** (issues M0-4 and M4-6): what exactly does your tester export (fields, units, the screen size and key layout each recording belongs to), and is there a consent note that travels with the data? The app never records swipes (decision 0008); the recordings come only from your tester.
12. **Placement check (M1-4).** The designer positions keys by offset from the bottom-right corner of a reference screen. Is there a reference screenshot or numbers we can compare the app's drawing against, for the two bundled layouts?

## E. Licence and use

13. May the repo include (a) the designer's key-placement algorithm, (b) any frequency tables, and (c) example recordings, under GPL-3.0-or-later with attribution? Who should be named?
