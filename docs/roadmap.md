# Roadmap and backlog

Kanban-style: one milestone in progress at a time, each ending in something the owner can try on a phone. Tasks are written to be issue-sized; each has an ID so commits and pull requests can refer to it (`M2-3`). The `gh` CLI is not installed here, so these have not been filed as GitHub issues. Once it is, each task line becomes one issue under a milestone of the same name.

Order follows the **tracer bullet** idea: get a thin, real slice through every layer first ([principles](principles.md)).

**Order: M0, M1, M2, M4, M5, M3, M8, M6, M9, M7.** Adjust to Fit (M3) comes after Dart polish (M5), the character mapping editor (M8) comes before onboarding and the tutorial (M6), and the design pass (M9) comes after every screen exists and before the beta (M7); IDs stay as they are so commits and issues keep their meaning. Security work ([security.md](security.md), decision 0007) is part of M2 and M4, not a later phase.

## M0. Foundations
*Done when: the repo builds and tests run empty on CI.*
- M0-1 Docs: principles, spec, architecture, decisions *(this branch)*
- M0-2 Repo layout: `core/` Rust workspace, `android/` Gradle project, `testdata/`, `.gitignore`
- M0-3 CI: Rust tests + clippy + fmt on pull requests
- M0-4 Export real recordings from the swipe artifact into `testdata/` (owner; with consent)

## M1. Tracer bullet: one letter, end to end
*Done when: the keyboard installed on the phone types letters from `QWERTY.json` into any app.*
- M1-1 Core: parse a layout (valid files only), hit-test a touch to a key
- M1-2 Rust↔Kotlin bridge via UniFFI; Android build of the core with `cargo-ndk`
- M1-3 Android `InputMethodService` draws the bundled QWERTY keys and commits a tapped letter
- M1-4 Bottom-right anchoring matches the designer's placement (visual check against the artifact)
- M1-5 Space and backspace work

## M2. Settings shell and layouts
*Done when: the app opens on the settings screen and switches between QWERTY and 12-key.*
- M2-1 Settings model, defaults, persistence (core + Android)
- M2-2 Settings screen: preview box, layout card, appearance *(first version done: layout, hand, haptics, trail, swipe timing, calibration, try-out box; the card design comes later)*
- M2-3 Layout list: presets, select, rename, duplicate, delete, export *(select, import and delete done: two bundled layouts plus up to 8 imported, long-press to delete; rename, duplicate and export wait for the layout editor, which v1 does not have)*
- M2-4 Layout import *(done: parser limits, hostile-file tests and the import screen: pick a file, the core judges it, a dialog lists the multi-character texts, up to 20, and only then is it saved under a generated name in private storage)*: hard limits (file size, key and layer counts, coordinates, at most 8 characters per key, newline only as a whole output), bounded validation, hostile-file tests, report that lists every text a layout enters. Unsafe files are refused, not just flagged
- M2-5 Hand mirror (left/right) *(done: the view mirrors; the core never knows)*
- M2-6 Haptics and swipe-trail toggles *(done; dart hints come with M5-1)*
- M2-7 Field awareness: password and no-learning fields *(done)*
- M2-8 Security CI: manifest permission allowlist, pinned actions, `--locked`, `cargo audit` *(done; merged-APK check later)*
- M2-9 Settings and keyboard polish pass *(themes, polished keys, radial dart previews and the fan menus are done: nothing is above the keyboard any more, decision 0010; the settings redesign with a keyboard picker, per-keyboard fit and more typing and look options are done; the fit screen has a dashed box with corner handles to resize about the opposite corner and a round handle to turn about the centre, besides pinch and twist)*: grouped settings, themes, the layout picker, a nicer fit screen with handles, dart previews placed above the key, per-keyboard fit storage (decision 0009)
- M2-10 Keyboard package v2 in the core: geometry with key ids plus named mappings, v1 files converted on read, mapping-only files, same limits as v1 ([decision 0009](decisions/0009-geometry-mapping-and-settings-are-separate.md)); tests with hostile files *(done: `package.rs`; the FFI and the app still load one flattened layout, the library step M2-11 adds mapping choice)*
- M2-11 Library: index of presets, mine and imported; select a keyboard and a mapping; duplicate, rename, export; a preview of each shape *(done so far: shape previews, presets/imported, and a second step to choose a mapping when a file has several; the choice is kept per keyboard and the fit stays. Still to do: duplicate, rename, export, and the Mine group, which come with the mapping editor in M8)*
- M2-9 Release build hygiene: `-PrustRelease`, path remapping, no cloud backup or device transfer *(done)*
- M2-10 Switch layout (QWERTY / 12-key) from the settings screen and from the keyboard *(done)*

## M4. Swipe typing
*Done when: word swipes on QWERTY and 12-key reach the recorded accuracy targets on the phone.*
- M4-1 Lexicon (40k words with frequency; licence notices) *(done; no trie: a linear scan with start and end distance tests, still to be timed on a phone in M4-4)*
- M4-2 Gesture classifier (tap, dart, word stroke) with sensitivity mapping *(done; the stroke-time setting is not exposed yet)*
- M4-3 Direction match decoder in Rust, validated against the research numbers on recorded data *(done on synthetic swipes: QWERTY 97% top-1 tidy, 93% sloppy; 12-key 92%; real recordings still to come)*
- M4-4 Latency profile on a real phone; pruning and threading as needed *(done: the owner tried it on the phone and found latency fine; about 12 ms per swipe measured in an optimised desktop build)*
- M4-5 Alternatives on a held space, space before a swiped word (never after, so punctuation can follow the word: the one character before the cursor is read to decide), backspace-deletes-word (the word and its space), hold for alternatives *(done: hold a space key after a swipe for the menu fan, decision 0010)*
- M4-7 Auto-capitalisation (sentence start, after `. ! ?` and in fields that ask for it) *(done; uses the editor's own caps mode, so the keyboard reads no text)*
- M4-8 Security tests: swipe and suggestions off in secure fields, nothing stored, no text in logs *(done: `FieldKindTest` covers every password kind, no-learning, no-suggestions, email, URL, number, phone and unknown fields; CI fails on any logging call except the two load-failure messages; nothing is stored because no code writes text)*
- M4-6 Evaluate on a real QWERTY session recorded in the swipe artifact and exported by the owner (the app itself never records, decision 0008); decision gate: lock constants

## M5. Dart keys polish
- M5-1 Dart preview bubble and trail drawing *(done, and each key shows its darts as in images/twelve-key-dark.svg: plain characters inside the key toward each direction, letters bright and symbols blue, no arrows; switch off in settings; a bubble above the finger shows what the dart will type, a trail follows a word swipe; neither is drawn in password fields; both can be switched off. The bubble shows the result, not a direction, so mirroring needs nothing extra)*
- M5-2 Accent and action labels (shift, cursor moves) *(done: keys show their captions, the preview bubble shows the label of the dart being held, including arrows for cursor moves)*
- M5-3 Field polish (number and URL fields; password handling moved to M2-7) *(done: number, phone and date fields open on the numeric layer; URL and email fields have no auto-space words; Enter performs the field's action)*
- M5-4 Layers: switch layer on a `layer` action; numeric layer in `QWERTY.json` *(done)*

## M3. Adjust fit
*Done when: scale, position and rotation can be set by hand and are respected by typing.*
- M3-1 Core `Transform` with round-trip and property tests *(done: plus matrices, translation and `fitted`, which brings any fit into its limits: scale 0.5 to 2, keys at least 4.5 mm, turn at most 90° either way, every key of every layer on the screen; applying it twice changes nothing more)*
- M3-2 Shared renderer used by keyboard and fit screen *(done: the fit screen is the keyboard view in `fitMode`; both draw through `Engine.fitMatrix`, and touches take `fitInverseMatrix` back to layout millimetres before the core sees them)*
- M3-3 Fit screen: drag, pinch, rotate; two fingers keep their keyboard points under them (scale and turn about the fingers' midpoint); clamping; reset *(done: one finger drags, two fingers resize and turn, the keys' real size in millimetres is shown; there are no sliders)*
- M3-4 Per-hand fit storage *(done: four numbers per hand in private settings; missing or non-finite values mean no fit)*

The dart distance stays the same physical distance whatever the size: the core divides its threshold by the fit scale. The preview and hint angles turn with the keyboard. Still to check by hand on a phone: turning a keyboard far from upright, and the left hand's fit.

## M8. Character mapping
*Done when: a user can change what keys type, on the phone, without touching shapes, and share the result.*
Needs M2-10 and M2-11. Not a shape editor: keys never move.
- M8-1 Mapping model in the core: edit a tap or a dart label with the same limits and checks as import; reset a key; reset a mapping *(done: `set_label`, duplicate, rename, remove; keys that do an action are fixed; reset = make a new copy of the preset)*
- M8-2 Mapping screen: the keyboard drawn large, tap a key to edit its tap and each dart; layer tabs; a dart is shown at its real angle *(done: `MappingActivity`, opened from "Edit keys" on each keyboard in the picker)*
- M8-3 Mapping library: duplicate a preset's mapping, rename, delete, switch mapping on a keyboard, export and import a mapping on its own *(done except importing a mapping file on its own: user mappings are small files per keyboard, up to 8, and can be exported)*
- M8-4 Safety: edits go through the same import report (a text longer than one character is listed and confirmed); never a newline after other characters *(done)*
- M8-5 Tests: round trip, hostile edits, switching mappings keeps the fit *(done in the core and FFI; the fit is stored per keyboard, so it is untouched by a mapping change)*

## M6. Onboarding and tutorial
- M6-1 Enable and select steps with detection and resume *(done: a Set up card on the main screen with two steps, detected through the system's keyboard list and default keyboard, refreshed when the person returns; it disappears when ErgoKey is the chosen keyboard)*
- M6-2 Privacy notice and licences screen (wordfreq CC BY-SA attribution) *(done: `AboutActivity`)*
- M6-3 Tutorial and practice area generated from the active layout *(done: `TutorialActivity`, opened from "Learn the keyboard"; steps for tap, flick, swipe, fix and menu are built from the keys of the layout in use; the practice field is local to the screen, never saved, and cleared when the screen stops)*

## M9. Design pass: polished, not stock Android and not machine-made
*Done when: the app's screens (settings, keyboard picker, fit, mapping editor, tutorial, the keyboard itself and its fans) share one deliberate visual language that a designer would not call stock Material or generic AI output, checked against the research below.* Runs after M6, so every screen exists, and before the beta (M7).
- M9-1 *(done: [docs/research/ui-design-principles.md](research/ui-design-principles.md))* Research, written up as a short design note in `docs/research/`: established principles of good UI and UX (hierarchy, spacing rhythm, type scale, colour and contrast, motion, feedback, affordance, consistency, accessibility, designing for one-thumb use and small touch targets), and what people have written about the tells of an "AI-generated" or template look (for example: uniform rounded cards and soft shadows everywhere, default fonts and spacing, gradient accents, emoji or icon-per-row decoration, over-explained copy, symmetrical layouts with no point of view) alongside the tells of an unstyled stock Android app (default toggles, sliders and buttons, the stock list and dialog look, default type). Cite sources.
- M9-2 *(first audit is in the research note, section 4; the full per-screen pass follows once every screen exists)* Audit: screenshot every screen on the emulator in each theme and mark where each tell appears; list what is generic and what is ours.
- M9-3 Direction: pick a visual identity from the product itself (the arc-grid, real millimetres, one thumb): a type pairing, a spacing scale, a small set of shapes and a restrained palette per theme, custom controls instead of the stock ones, empty and loading states, short plain copy. Record it as a decision.
- M9-4 Apply: restyle the settings, picker, fit, mapping and tutorial screens, the keys, and the fans to the direction; one shared set of components (`Ui.kt`).
- M9-5 Check: contrast and text-size tests per theme, a screenshot review with a fresh pair of eyes (a subagent plus the owner), and no loss of the privacy and security rules.

## M10. Layout editor
*Done when: a person can make a keyboard shape of their own on the phone from any keyboard, and it cannot produce a file the import would refuse.* Decision [0012](decisions/0012-the-layout-editor-edits-copies-of-the-shape.md).
- M10-1 Decision 0012 *(done)*
- M10-2 Core edit operations on a package's geometry: move, add, delete, key size, swipe threshold, dart directions, copy and rename, every edit checked like an import and undone on failure *(done: `Package::move_key` and friends, tests in `tests/package.rs`)*
- M10-3 Layout editor screen: drag keys at real size, add and delete, size, undo and redo *(done: `LayoutEditActivity`, opened by Shape on each keyboard in the picker; up to 16 keyboards of one's own and imported ones; saved as a new keyboard or over one's own)*
- M10-4 Dart directions in the editor
- M10-5 Library: make a keyboard from a copy, rename, duplicate, export

## M11. Mapping editor tools (from the owner's list)
- M11-1 Life-size reference keyboard, assign characters by frequency, cycle characters
- M11-2 QWERTY-analogous remaps (Dvorak, Colemak, Workman, ...) applied outside the editor
- M11-3 Efficiency metrics: swipe travel per word, path ambiguity, heatmap difficulty

## M7. Beta
- M7-1 Release build, signing, versioning, Gradle dependency verification
- M7-2 Crash-free soak test on the owner's phone for a week
- M7-3 Decide next scope (see below)

## Later (not scheduled)
Guided "fit to my thumb" calibration; on-device personalisation (Direction+); context language model; FUTO-style neural decoder as an alternative; more languages; iOS keyboard; opt-in data collection ("Simon says" game); landscape and tablets.

## Standing rules
- A task is done when it builds, tests pass, docs are updated if behaviour or a format changed, and it has been tried on the phone if it touches input or UI.
- Add a decision record when a task forces a real choice.
