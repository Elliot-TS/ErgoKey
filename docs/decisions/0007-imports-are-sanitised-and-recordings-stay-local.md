# 0007. Imports are made safe, and recordings stay out of git

## Context
A security audit (`docs/research/security-audit-2026-12.md`) found that a layout file can make a key type hidden multi-line text (a newline after other characters can run a command in a terminal app), that a hostile layout can exhaust memory in the validator, and that swipe recordings would be committed to a public repository where history cannot be erased.

## Decision
- **Imported layouts are sanitised by the parser, not just reported.** The parser enforces hard limits and refuses a file that breaks them: file size, key count, layer count, coordinate range, key size range, and text length per key action.
- **A key can enter at most 8 characters, and a newline is allowed only as the whole output of a key** (a plain Enter). Text that contains a newline after, before or among other characters is rejected, so no key can type a command and run it.
- Validation stops after a fixed number of errors, and its cost is bounded by the key count limit.
- Every text a layout can enter is listed in the import report so the user sees what the keys type.
- **Recordings of real typing never enter git.** `testdata/` ignores everything but its README. Fixtures for tests are synthetic, or explicitly approved by the owner one by one.
- Password fields turn off key highlights, swipe and suggestions; fields that ask for no personalised learning turn off suggestions. (The app has no recording at all: decision 0008.)
- Security is a standing part of testing: every feature gets tests for hostile input and for what it might leak, not only for the happy path.

## Consequences
- Some legitimate but exotic layouts (long macros) are not importable. That is accepted for v1.
- The limits are constants in the core with tests; changing one needs a decision update.
- Layout authors cannot ship multi-character output with a newline; use the layer's own keys instead.

## Revisit when
There is a real need for macros, or a sandboxed way to confirm them with the user.
