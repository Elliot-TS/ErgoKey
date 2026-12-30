# 0001. Rust core with native platform shells

**Status:** Proposed (owner delegated the choice).

## Context
Android first, iOS later, owner has no Mac. The decoder is the hardest code to write and port and needs native speed (the research's JS version took about 745 ms a swipe). An iOS keyboard extension has tight memory limits. A keyboard must be a native Android `InputMethodService` regardless of language.

## Decision
Put layout, settings, transform, gesture classification, lexicon and decoder in a platform-free Rust core, exposed through UniFFI bindings. Android shell in Kotlin (Compose for settings). iOS shell in Swift later.

## Consequences
- Decoder and rules written once and tested on desktop.
- Extra build step (`cargo-ndk`) and a bridge to maintain.
- iOS cannot be built or tested without a Mac; only kept possible, not delivered.

## Alternatives considered
- Kotlin only, port later: faster start, but the decoder would be rewritten.
- Kotlin Multiplatform: viable; heavier runtime, weaker fit with the iOS extension memory limit.

## Revisit when
The M1 tracer shows the toolchain is too costly, or iOS plans change.
