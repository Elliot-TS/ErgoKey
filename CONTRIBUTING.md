# Contributing

Read [docs/principles.md](docs/principles.md) first. In short:

## Git workflow

- `main` always builds and passes tests. Do not push unfinished work to it.
- Make a short-lived branch per task: `type/short-topic` (`feat/`, `fix/`, `docs/`, `test/`, `refactor/`, `build/`, `chore/`).
- Commit small, atomic changes. Subject in imperative mood, under about 72 characters, prefixed with the type: `feat: parse layout JSON`. The body says why.
- Refer to the roadmap task ID where there is one (`M1-1`).
- Open a pull request into `main`; merge once CI is green. Prefer squash or rebase to keep history linear. Do not rewrite history others have pulled.
- Never commit secrets, keystores, build output or personal recordings without the owner's consent.

## Definition of done

Builds; tests pass; docs and decision records updated if behaviour, a file format or an earlier decision changed; tried on a phone if it touches input or UI.

## Where things are

| Path | What |
|---|---|
| `docs/` | spec, architecture, decisions, roadmap, research |
| `layouts/` | bundled and example layouts (`*-arcs.json` are designer exports, not read by the keyboard) |
| `core/`, `android/` | code (from milestone M0) |

## Building and running

- **Core:** `cd core && cargo test` (also `cargo fmt --all` and `cargo clippy --all-targets -- -D warnings`).
- **Android:** needs `rustup` with the `aarch64-linux-android` and `x86_64-linux-android` targets, `cargo-ndk`, the Android NDK under `~/Android/Sdk/ndk`, and a device or emulator on `adb`. Gradle builds the Rust library and generates the Kotlin bindings itself (`android/app/build.gradle.kts`).
- `android/tools/run-emulator.sh` builds, installs, selects ErgoKey as the keyboard and opens the test app. Reinstalling resets the selected keyboard, which is why the script sets it again. It builds the Rust core optimised (`-PrustRelease`); a debug core decodes swipes about ten times slower.
