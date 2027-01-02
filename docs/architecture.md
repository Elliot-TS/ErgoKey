# Architecture

Decisions behind this design are logged in [`decisions/`](decisions/).

## 1. Shape of the system

```
┌────────────────────────── Android app (Kotlin) ──────────────────────────┐
│  Settings app (Compose)        Keyboard service (InputMethodService)       │
│  - onboarding, settings        - draws keys, collects touches              │
│  - layouts, fit screen         - sends text via InputConnection            │
│            └───────── shared canvas renderer ─────────┘                    │
└──────────────────────────────────┬────────────────────────────────────────┘
                                   │ UniFFI bindings (generated)
┌──────────────────────────────────▼────────────────────────────────────────┐
│  core (Rust, no platform dependencies)                                     │
│  layout  ·  settings  ·  transform  ·  gesture  ·  decoder  ·  lexicon     │
└────────────────────────────────────────────────────────────────────────────┘
        later: iOS keyboard extension (Swift) over the same core
```

Principles applied: DRY and orthogonality ([principles](principles.md)). Anything that decides *what a touch means* lives in the core, once. Shells only translate between the platform and the core.

## 2. Core modules

| Module | Responsibility | Key types |
|---|---|---|
| `layout` | Parse and validate `thumb-keyboard` v1; mirror for left hand; compute dart angle separation warnings | `Layout`, `Key`, `Label`, `ValidationReport` |
| `settings` | Typed settings, defaults, migration between versions | `Settings`, `Fit` |
| `transform` | Fit transform between device and layout frames | `Transform` |
| `gesture` | Hit testing; classify tap, dart or word stroke on release | `Touch`, `Gesture` |
| `decoder` | Trace → ranked words | trait `Decoder`, `DirectionMatch` |
| `lexicon` | Word list with frequency; trie for pruning | `Lexicon` |
| `config` | The one home for numeric constants and weights | |

Rules:
- No module imports Android or iOS APIs. All I/O is passed in (bytes in, values out), so the core runs in desktop tests.
- Functions are pure where possible; state (current layout, settings) is held by the shell and passed in, or by one small `Engine` object.
- Errors are typed values, not panics, at the FFI boundary.

## 3. Coordinates

- **Layout frame:** millimetres, origin bottom-left of the layout's reference screen, y up, angles 0° right and 90° up counter-clockwise. Layouts are anchored to the **bottom-right** corner. The shell converts millimetres to pixels with one factor, the screen's short side divided by its calibrated width in mm, so rotation and window size do not change key size.
- **Anchor frame:** layout coordinates relative to the bottom-right of the reference screen: `r = (x − screen.width, y)`. Right-hand keys have `r.x ≤ 0`.
- **Device frame:** millimetres, origin at the bottom-right of the physical display, y up. Pixels convert with `pxPerMm = view width ÷ calibrated screen width (mm)`; the screen width is a user setting, defaulting to the width Android reports, because reported densities are unreliable. Layout `y = 0` is the bottom of the keyboard area above the navigation bar, not the lowest key.

## 4. Fit transform

The user's fit is a similarity transform from anchor frame to device frame:

```
d = s · R(θ) · r + t
```

with scale `s`, rotation `θ` (counter-clockwise) and offset `t`. It is stored as `(s, θ, t)` per hand. With two fingers the UI turns and scales about the keyboard point under the middle of the fingers, so both stay locked to the keyboard; that only changes how `t` is recomputed, stored data does not depend on it.

Consequences:

- **Drawing and hit-testing** use `d`. Key radius = `s × keyDiameter / 2`.
- **Dart angles** rotate with the keyboard: device angle = layout angle + θ.
- **Decoding stays in the layout frame.** Each touch point is inverse-transformed, `r = R(−θ) · (d − t) / s`, before it reaches the gesture classifier or decoder. Neither needs to know about fit. Finger-motion thresholds measured in physical millimetres (dart threshold, stroke minimum) are divided by `s` when applied in the layout frame.
- **Left hand:** mirror the layout (`x → screen.width − x`, angle `θ → 180° − θ`), anchor it to the bottom-left corner and put the device-frame origin there; the maths is unchanged, and the left hand has its own `(s, θ, t)`.
- **Limits:** scale and offset are clamped so all keys remain on screen and key diameter stays ≥ a minimum physical size.

Caveat: the Direction+ constants in the research (aim drift, flick length) were fitted at 10 mm keys on one phone and "were not designed to rescale". v1 does not use them.

## 5. Gesture classification

Implemented in `gesture`, using the rules in [the swipe research](research/swipe-typing/swipe-typing-dart-layouts.md#2-telling-a-single-flick-from-a-word-stroke).

With trace points a (first) to b (last) in layout-frame mm: `far` = max distance from a; `chord` = |ab|; `path` = polyline length; `off` = max distance from line ab; `ms` = duration excluding the final rest and capping gaps at 40 ms.

- `straight` = chord ≥ 0.8·far AND off ≤ max(1.5, 0.2·chord) AND path ≤ 1.25·chord + 1.
- **Word stroke** = far ≥ stroke minimum AND (not straight OR ms > stroke time).
- Otherwise tap (movement < dart threshold) or dart (largest dot product with a dart direction).

## 6. Decoder

One decoder for all layouts: **Direction match** ([research §4](research/swipe-typing/swipe-typing-dart-layouts.md#4-direction-match-template-matcher-the-default)). It scored 83% top-1 and 94% top-5 on real dart swipes, and 100% top-1 on the tap-only words (35 words, one person). The decoder is behind a trait, so alternatives can be added without touching callers:

```rust
trait Decoder {
    fn decode(&self, layout: &Layout, trace: &Trace, lexicon: &Lexicon, n: usize) -> Vec<Candidate>;
}
```

Plan:
- Template per word is cached per layout (key centres plus flick tips).
- A trie or start/end-key index prunes the 40k lexicon before DTW.
- Typed arrays, no per-call allocation in the inner loop; run on a background thread in the shell.
- Verified against recorded real swipes (see [testing](testing.md)).

Not in v1: FUTO Swipe (adds licence duties and a model file; stage 2 cannot recover a key the neural stage misses), Direction+ (fitted to one person), context language model.

## 7. Android shell

- `InputMethodService` declared in the manifest with the input-method permission and intent filter ([Android guide](https://developer.android.com/guide/topics/text/creating-input-method)). Text is committed through the `InputConnection`; `EditorInfo` in `onStartInputView()` drives field awareness (password, number, URL).
- Keyboard view is a custom `View` or Compose surface drawing from the **shared renderer**, also used by the fit screen so the two cannot drift. (The research hit exactly that bug: manual placement was not accurate; bottom-right anchoring had to match the designer.)
- Touches: pointer events with coalesced history (`MotionEvent` historical points) to keep fidelity.
- Settings and layouts stored as files in app-private storage (`filesDir`), plus a small DataStore or plain JSON for settings. No network permission.
- Rust built as a native library with `cargo-ndk`, bound with UniFFI.

## 8. iOS notes (deferred)

A keyboard extension is a separate target with strict memory limits and its own rules for access to settings (App Group shared container). The shared core and the JSON files carry over. The UI is rewritten in Swift. The owner has no Mac, so iOS is not on the v1 critical path; we only avoid decisions that would block it (no Android-only logic in the core).

## 9. Repository layout (planned)

```
core/        Rust workspace (crates for modules above) + tests
android/     Gradle project: app (settings + IME), bindings
layouts/     bundled layouts (JSON)
testdata/    recordings and expected results (with consent)
docs/        spec, architecture, decisions, research
```

## 10. Risks

| Risk | Mitigation |
|---|---|
| Decoder too slow on device | Pruning by start/end key first; profile on a real phone in M4; WASM-free native code helps |
| Real QWERTY accuracy unknown (only simulated) | Record a real session before locking constants |
| Fit transform breaks decoding assumptions | Decode in layout frame; unit-test with random transforms |
| Rust + Android build friction | Tracer bullet (M1) proves the whole toolchain first |
| iOS differences discovered late | Keep core pure; try UniFFI-Swift build on a CI mac runner when available |
