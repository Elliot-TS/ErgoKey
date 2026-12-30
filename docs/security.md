# Security and privacy

What the app promises (decision 0005) and how it is enforced. A keyboard sees everything its user types, so the defaults are strict.

## Promises
1. **No network.** The manifest removes `INTERNET` (`tools:node="remove"`), and CI fails if any other permission appears (`android/tools/check-manifest.py`). On iOS, "Full Access" stays off so the system blocks network use.
2. **No storage of typed text, no logging of keystrokes.** Recording is opt-in, and never in password or no-learning fields.
3. **Password fields are inert.** `FieldKind` marks text, web, visible and number passwords as secure: no key highlights, no swipe, no suggestions, no recording. Fields that set `IME_FLAG_NO_PERSONALIZED_LEARNING` get no suggestions or recording.
4. **Nothing leaves the phone.** No cloud backup, no phone-to-phone transfer (`data_extraction_rules.xml`).
5. **Layout files are untrusted** (decision 0007): hard limits, no hidden commands, bounded validation.
6. **The keyboard never reads text it does not need.** Backspace sends a real delete key; accents read at most one character before the cursor.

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
