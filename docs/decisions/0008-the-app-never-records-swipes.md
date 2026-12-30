# 0008. The app never records swipes

## Context
Earlier notes allowed "recordings by explicit opt-in" inside the app, to gather real swipes for tuning the decoder. The owner does not want the keyboard to record anything, and real swipes are already available from the swipe test artifact, where people type into a test page on purpose.

## Decision
- **The keyboard has no recording feature**, opt-in or not. It never stores or exports touch paths, typed text or words, and has no code path that could.
- Real swipes for decoder tuning (M4-6) come from the swipe artifact's own recordings, exported by the owner into `testdata/` (git-ignored, added only with the owner's consent, one file at a time).
- Decoder accuracy is checked on synthetic swipes until such a file is approved.

## Consequences
- The privacy story is simple: the app reads only what it needs to type (see `docs/security.md`, "What the keyboard reads"), keeps none of it, and has no network permission.
- Nothing in the app needs consent screens for data collection.
- Tuning the QWERTY decoder depends on the owner supplying artifact recordings.

## Would make us reconsider
A wish to collect swipes from many users. That would need a new decision, a consent design and a way to send data, none of which v1 has.
