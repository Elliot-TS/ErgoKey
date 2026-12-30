# Testing strategy

What automation can judge, it judges. What it cannot (thumb feel, comfort) is tried by the owner on a real phone at the end of each milestone.

| Level | What | Where |
|---|---|---|
| Unit | layout parsing and validation, mirror, transform round-trip, hit-testing, classification, label effects (shift, accent) | `core/` tests, run on desktop |
| Property | random fit transforms never change decoded words; mirror twice is identity | `core/` |
| Golden | the bundled layouts parse with no errors and expected warnings | `core/` |
| Decoder accuracy | top-1/top-5 on recorded real swipes, split by words with and without darts, per run | `testdata/` + a report command |
| Android instrumented | the service starts, commits text through `InputConnection`, settings persist | `android/` |
| Manual device | each milestone checklist in the [roadmap](roadmap.md) | Android phone |

## Security and privacy in every test plan
Every feature's tests include the hostile case: untrusted input (layout files, recordings, field types, huge or malformed values) and leaks (screen, logs, files, backups, clipboard). See [security.md](security.md).

## Decoder evaluation rules

Lessons carried over from the swipe research:

- Report **top-1, top-5, misses beyond 100**, per run, with and without darts, and by word length.
- Compare decoders on **the same traces**, and report paired wins and losses, not only totals (8 fixed against 2 broken was only p ≈ 0.11).
- **Simulation finds bugs, not improvements.** One idea gained 6 points simulated and lost 2.5 on real swipes. Accept a decoder change only if real data agrees.
- Fit on one run, test on the other; do not tune on the test run.
- Check every corpus word exists in the lexicon.
- Show which decoder is active in any test tool.

## Data

Real recordings are needed to start M4. The app never records swipes (decision 0008); recordings come from the swipe artifact, which the owner exports. A QWERTY session can be recorded there. Recordings are personal data: commit only with the owner's consent, otherwise keep them out of the repo.

Until a real recording is approved, decoder accuracy is checked on synthetic swipes (`core/ergokey-core/tests/decoder.rs`): a path through each word's keys with Gaussian aim noise. The thresholds there are floors that guard against regressions, not claims about real users.

## Continuous integration

A CI job (GitHub Actions) runs core tests and lint on every pull request, then the Android build once M1 lands. `main` must stay green.

Android unit tests (`./gradlew :app:testDebugUnitTest`) cover the field rules in `FieldKindTest`: swipe and suggestions are off in every password kind, in no-learning and no-suggestions fields and in unknown fields, and auto-spacing words are off in email, URL, number and phone fields. CI also fails on any logging call apart from the two load-failure messages.

## Decode time

`cargo test --release -p ergokey-core --test decode_timing -- --ignored --nocapture` times the decoder on 3,000 synthetic swipes per keyboard and prints the slowest words. Before early rejection (December 2026) the 12-key board took 24 ms on average and up to 68 ms on a PC, several times that on a phone; the decoder now skips a word as soon as its cost cannot get below the worst of the candidates held (the result is the same), and takes about 2 ms on average and 8 ms at most on the same PC. Run it again after any change to the decoder.
