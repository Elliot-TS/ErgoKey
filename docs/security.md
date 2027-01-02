# Security and privacy

What the app promises (decision 0005) and how it is enforced. A keyboard sees everything its user types, so the defaults are strict.

## Promises
1. **No network.** The manifest removes `INTERNET` (`tools:node="remove"`), and CI fails if the source manifest asks for any other permission (`android/tools/check-manifest.py`); a library's own permission request is removed by the merge rule for `INTERNET` but other merged permissions are not yet checked in CI (see open items). On iOS, "Full Access" stays off so the system blocks network use.
2. **No storage of typed text, no logging of keystrokes.** The app has no recording feature at all (decision 0008).
3. **Password fields are inert.** `FieldKind` marks text, web, visible and number passwords as secure: no key highlights, no swipe, no suggestions and no word items in the menu fan (the menu's fit and settings items are not typed text and stay). Fields that set `IME_FLAG_NO_PERSONALIZED_LEARNING` or the no-suggestions flag get no suggestions but keys still light up (PIN fields that use a plain number field are not detected as secure). Unknown fields count as secure. Swipe, suggestions and recording arrive in M4 and must read `FieldKind.wordFeatures`.
4. **Nothing leaves the phone.** No cloud backup, no phone-to-phone transfer (`data_extraction_rules.xml`).
5. **Layout files are untrusted** (decision 0007): hard limits, no hidden commands, bounded validation.
6. **The keyboard never reads text it does not need.** Backspace sends a real delete key (as other keyboards do; the editor deletes the selection or one character); accents read at most two characters before the cursor, and none when marks are turned off.

## Builds
- Release builds use `-PrustRelease` so the optimised core ships, and `--remap-path-prefix` removes the home folder from the compiled library.
- Only debug builds run on development machines; a debuggable app can be inspected over USB.
- CI pins every action to a commit, runs cargo with `--locked`, and runs `cargo audit`.

## Reviewing a change
Ask: can this leak what is typed (screen, log, file, clipboard, backup)? Can untrusted input (a layout, a recording, an app's field type) make it do more than intended? Add a test for the answer.

## Known open items
- Gradle dependency checksum verification (before the first shared build).
- Check the final merged manifest of a built APK (not possible in CI yet; the source manifest is checked).
- GitHub settings (branch protection, secret scanning, two-factor login) are checked by the owner.
- `basic-toml` (via UniFFI) is unmaintained; no known vulnerability. Tracked.

## Imported layouts

The import screen uses the system file picker, so the app needs no storage permission. The file is read up to 256 KiB, judged by the core's parser (limits and safe-text rules, decision 0007), and shown to the person with every text of more than one character it can type. Only then is it saved, under a name the app generates (`custom-1.json` to `custom-8.json`) in private storage; the name inside the file is never used as a path. Every layout is parsed again each time the keyboard loads it, so a file edited on disk is still checked.

## What the keyboard reads

The personal dictionary (decision 0011) is a private file of at most 2000 plain words, never sent anywhere, left out of backups, read defensively and re-checked by the core; learning and use happen only where word features are allowed, and while a word is being typed its letters live in memory only.

Only in fields that allow word features (never password, no-learning or unknown fields): up to two characters before the cursor when a word is swiped, to decide whether a space goes in front of it (the second character only tells an opening quote from a closing one); and the text just before the cursor, only to check it is still the word the keyboard itself typed, before replacing or deleting it; and up to 64 characters before the cursor when backspace is held, to find where the last word starts (with a selection, or in other fields, a held backspace is a plain backspace). In any field except password and unknown ones, up to two characters before the cursor are read when an accent dart is used (a letter to combine the mark with, and a space between that letter and the mark that the mark may replace); with marks turned off, nothing is read. With double space turned on, the two characters before the cursor are read when a space is typed (only where word features are allowed). Editing commands (select all, cut, copy, paste, undo, redo) are carried out by the editor itself: the keyboard reads neither the clipboard nor the selection. The voice input action (and the settings choice of which keyboard it uses, stored as an input-method id) only switches to the system's voice input method; ErgoKey holds no audio permission and never handles audio. The editor's own capitalisation mode is asked for the shift state. Nothing read is stored or logged.
