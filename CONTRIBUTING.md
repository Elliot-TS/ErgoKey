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
