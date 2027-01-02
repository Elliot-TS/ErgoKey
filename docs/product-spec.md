# Product spec: ErgoKey v1

## 1. Goal

A system keyboard for fast, comfortable one-thumb typing on a curved key grid, with dart keys and swipe typing. A beginner installs it, types on QWERTY and is comfortable in minutes. A power user imports layouts designed in the layout-designer artifact.

**Platforms.** Android first (tested on a real phone). iOS later; the core must not block it. See [architecture](architecture.md).

**Out of scope for v1** (see [roadmap](roadmap.md) for later):
- Designing a shape with arcs on the phone. Shapes come from the designer artifact (imported as JSON) or are made on the phone by moving, adding and removing keys on a copy ([decision 0012](decisions/0012-the-layout-editor-edits-copies-of-the-shape.md)); the mapping editor exists.
- On-device learning of the user's typing style (frequencies, next words). Only the personal dictionary of words taught by hand or by correcting a swipe exists (decision 0011).
- Context language model, emoji, clipboard, voice, themes beyond light/dark/system, languages other than English.
- Cloud anything. The app requests no network permission in v1.

## 2. Users

| User | Needs |
|---|---|
| **Beginner** | Install, enable, type. Few choices, safe defaults, nothing to break. |
| **Tinkerer** | Hand, size, sensitivity, swipe on/off. |
| **Power user** | Imports custom layouts, shares them, exports settings. |

## 3. First run

Goal: from install to typing with no dead ends.

1. **Welcome.** One sentence on what ErgoKey is, one button.
2. **Enable.** Explain what is about to happen, then open the system input-method list. Detect when ErgoKey is enabled and move on automatically.
3. **Select.** Prompt to switch to ErgoKey (system picker). Detect when it is the active method.
4. **Try it.** Land on the settings screen with the preview text box focused, so the keyboard is already up.
5. **Offer the tutorial** (skippable, reachable later): tap, dart, swipe. See §7.

If the user quits mid-way, reopening the app resumes at the first incomplete step. Each step says what is wrong in plain words if detection fails (e.g. "ErgoKey is installed but not turned on").

**Privacy notice.** Android warns that any keyboard can see what is typed. Our screen states plainly: no network access, nothing is sent, and the only thing stored is your personal dictionary. Password fields never get suggestions or swipe learning.

## 4. Settings screen

Top to bottom:

1. **Preview text box.** Tapping raises the real keyboard so every change can be felt at once.
2. **Current layout card.** Name, small picture, "Change" opens the layout list (§6).
3. **Common settings.**

   | Setting | Values | Default |
   |---|---|---|
   | Appearance | Light / Dark / System | System |
   | Swipe typing | On / Off | On |
   | Hand | Right / Left | Right |
   | Sensitivity | one slider, "easy ↔ strict" | middle |
   | Dart hints on keys | On / Off | On |
   | Haptic feedback | On / Off | On |
   | Auto-space after a swiped word | On / Off | On |
   | Auto-capitalise | On / Off | On |
| Hold time on space for the menu fan | 300 to 800 ms | 380 ms |

4. **Adjust fit** button → fit screen (§5).
5. **Layouts** button → layout management (§6).
6. **Advanced** (collapsed): the three raw sensitivity values, reset all settings, about and licences.

Every control has a reset-to-default. "Reset all" asks for confirmation.

### Sensitivity

One slider drives three values that the research found interact. Defaults come from the [swipe research](research/swipe-typing/swipe-typing-dart-layouts.md); the end points are to be tuned on a device.

| Value | Meaning | Default |
|---|---|---|
| Dart threshold | finger travel at which a tap becomes a dart | 3 mm |
| Stroke time | a gesture longer than this, or not straight, is a word stroke, not a dart | 200 ms |
| Stroke minimum | smallest travel counted as a word stroke | 4 mm |

"Strict" means a bigger threshold and shorter stroke time (fewer accidental darts). "Easy" means the reverse. Raw values are editable under Advanced. Sensitivity is global, not per layout.

## 5. Adjust fit

Full-screen view that draws the keyboard in the app (not the real IME) so it can be dragged.

- **Scale** (pinch), **position** (drag), **rotation** (twist). v1 has no sliders.
- A dashed box around the keyboard has corner handles (drag to resize about the opposite corner) and a round handle above it (drag to turn about the centre).
- Two fingers resize and turn the keyboard about the point under the middle of the fingers, and follow it as the fingers move, so both fingers stay on the same points of the keyboard (as on a map). Only `(scale, rotation, offset)` is stored.
- Live preview of key size in real millimetres; sanity limits prevent keys leaving the screen or shrinking below a usable size.
- **Reset** and **Done**.
- Stored **per hand** (right and left have separate fits), because mirroring a right-hand fit does not suit the other thumb. Later, possibly per orientation.

**Real size.** Android's reported pixel density is often wrong, so the fit screen also has a *screen width (mm)* setting with a 30 mm ruler bar to hold against a real ruler, as in the layout designer. Everything is sized from it: the layout's reference width is mapped onto the real screen width, and the keys keep the height above the bottom edge that the layout gives them. Until the fit screen exists, the test app has the same field.

The layout file is never modified; fit lives in settings. Maths: [architecture §4](architecture.md#4-fit-transform).

## 6. Layouts

- **Bundled presets** (read-only): QWERTY, 12-key dart.
- **Library:** keyboards are grouped as *Presets*, *Mine* (copies) and *Imported*, each with a small picture of its shape and a search box for when the list is long. Choosing a keyboard is one step; choosing a *mapping* for it (what the keys type) is a second step. Actions: select, rename, duplicate, delete, export. Presets cannot be edited or deleted; "duplicate" makes a copy that can be renamed. Data model: decision 0009.
- **Import** from a `thumb-keyboard` v1 JSON file (file picker) or pasted text. Import **validates before saving** and shows a plain report:
  - **Errors (refuse):** malformed JSON, wrong format/version, missing fields, duplicate or overlapping keys, unknown action names, key centres outside the allowed area.
  - **Warnings (allow, flag):** two dart directions on a key less than 30° apart, keys partly off a typical screen, no space or backspace reachable, letters of the alphabet unreachable.
- The active layout and the saved list persist across restarts.
- The **fit belongs to the keyboard and the hand**: each keyboard remembers its own fit. Switching only the mapping keeps the fit. Other settings are app-wide.
- A **character mapping editor** (roadmap M8) changes what keys do, never where they are. Tap a key to change its tap, flick toward a dart to change that dart, hold a key to set its long press. Each opens a small dialog for that one thing: type text, do an action (backspace, shift, cursor keys, menu, a page switch) or nothing. Holding a key does its long press instead of the tap; a space key's default long press opens the menu.

### Editing a shape
On each keyboard in the picker, **Shape** opens the layout editor ([decision 0012](decisions/0012-the-layout-editor-edits-copies-of-the-shape.md)): the keys at the size they really are on this phone, without the per-hand fit (anchored to the bottom right like the keyboard), a faint 10 mm grid and the reference screen's outline. Drag a key to move it (it snaps to half a millimetre); a move that would overlap another key is refused and the key stays. Arrows nudge the chosen key by half a millimetre, **Add key** puts a key where you tap, **Delete** removes the chosen key (its labels go with it), **Darts** sets the flick directions of the chosen key (add, remove, turn by 15° or type an angle, spread evenly; it says how many labels a removal takes with it), **Size** changes the key size and the flick distance of the page, **Fit** zooms to the keys, and Undo and Redo walk back through the changes. Save makes a keyboard of one's own (up to 16 with imported ones) or replaces one of them; presets are never changed. Leaving with unsaved changes asks first.

## 7. Tutorial and practice

Skippable; reachable from settings. For QWERTY: tap and swipe. For dart layouts: tap, then dart (target prompts: "flick down-left on **e** to type **w**"), then swipe a word. Practice area shows the same preview bubbles as the real keyboard. Content is generated from the active layout so it stays correct for imports.

## 8. The keyboard itself

### Input
- A touch is tied to the nearest key centre within 0.575 × key diameter of the touch-down point; otherwise ignored.
- Gestures are classified **on release**:
  - no movement beyond the dart threshold → **tap**;
  - a key with darts and short, straight movement → **dart** (the swipe whose angle is nearest the direction of travel; an empty slot types nothing);
  - travel ≥ stroke minimum that is not straight, or slower than stroke time → **word stroke** (when swipe typing is on).
- Space and backspace darts fire at any duration.
- On dart layouts there is no flick menu while the finger is down; the trail is drawn, and after a dart a 350 ms preview bubble shows what was typed. On regular layouts, a bubble may show the character under the thumb.
- Shift applies to the next character and then clears. Accent labels combine with a preceding letter; otherwise insert their text.

### Swipe typing
- Decoder: **Direction match** for every layout, regular or dart (see [architecture §6](architecture.md#6-decoder)). Lexicon: 40k English words.
- The best word plus a space is typed. Nothing is drawn above the keyboard ([decision 0010](decisions/0010-nothing-above-the-keyboard-fans-instead.md)): the swipe is typed at once. If it is the wrong word, hold a space key: a fan of up to four words opens away from the thumb (move toward another, or out and sideways for its capitalised or upper-case form), with Fit and Settings.
- Backspace right after a swiped word deletes the word. Holding backspace deletes the last word, swiped or typed (a key's long press can be changed, see the mapping editor).
- Swiping is off in password and number fields.
- **Personal dictionary** ([decision 0011](decisions/0011-a-personal-dictionary-stays-on-the-phone.md)). Swipe a word, delete it, then type a different word by taps that is in neither the word list nor the dictionary: the word is kept and a small bubble at the top of the keyboard says so for five seconds; tapping the bubble removes the word again. The letters being typed are held in memory only and the idea is dropped after 30 seconds or on anything but typing. Learning is off in password, no-learning and unknown fields and can be turned off in Typing. The dictionary screen (Settings, About) lists the words and removes, adds or clears them.

### Field awareness
The keyboard reads the field's input type: no suggestions or swipe in passwords, URL/email types may change the default key behaviour, number fields open the layout's numeric layer when it has one, otherwise the platform's numeric entry. Exact behaviours are tracked in the roadmap.

## 9. Data

| File | Contents | Defined in |
|---|---|---|
| Layout (`thumb-keyboard` v1) | key positions, taps, darts | [arc-grid keyboard JSON](research/arc-grid/07-keyboard-json.md) |
| Settings | active layout, appearance, hand, swipe on/off, sensitivity, per-hand fit, toggles | [data-formats](data-formats.md) |

All data stays on the device. Export/import of settings is a v1 nice-to-have.

## 10. Quality bars

- **Latency:** a tap appears in the field within one frame of release; a word swipe decodes in well under 300 ms on a mid-range phone (research baseline was about 745 ms in unoptimised JS).
- **Accuracy targets** (to confirm on real recordings): top-5 ≥ 94% and top-1 ≥ 83% on dart words, matching the research. QWERTY has no real-user data yet; recording a session is milestone work.
- **Privacy:** no network permission; no logging of typed text; the app never records swipes (decision 0008); test recordings come from the swipe artifact.
- **Accessibility:** key size scalable; contrast in both themes; haptics optional.

## 11. Decisions for v1

- **Bundled QWERTY** is `layouts/QWERTY.json` exactly. It has letters, space, enter, backspace and shift, and one dart key (comma) carrying `- ? ! " . '`. Its shift key carries a dart (flick up) that opens the **numeric layer**: the 12-key structure with digits `0-9` on taps, symbols on flicks, taps for `.` and `,`, and an `abc` key to return. Tap shift still shifts.
- **Bundled 12-key** is `layouts/12-key.json`. Digits, symbols and cursor movement live on its darts.
- **Fit** is manual in v1 (drag, pinch, rotate). Guided "tap a few targets" calibration is later.
- **Sensitivity** end points are tuned on a device during M4 and then fixed.
- **Orientation:** portrait phones only. In landscape the keyboard falls back to its default size and position without fit.
