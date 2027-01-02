# Working principles

How we build ErgoKey, and why. Each principle ends in a concrete project rule, so the list can be checked, not just admired.

**Provenance.** The Pragmatic Programmer, Design of Everyday Things and trunk-based development points were checked against web sources (linked below). The Agile and Git sections come from general knowledge and were not looked up; treat them as our working interpretation.

## 1. From *The Pragmatic Programmer* (Hunt & Thomas)

| Principle | What it means | Rule here |
|---|---|---|
| **Tracer bullets** | Build a thin, real, end-to-end slice first, then adjust aim. Unlike a prototype, the code is kept. | Milestone M1 is a keyboard that types one letter from a layout JSON through every layer (IME, core, layout). Everything else grows from it. See [roadmap](roadmap.md). |
| **Prototypes are for learning** | A prototype's value is the lesson, not the code. | The old `ErgoKey-Prototype` and the two artifacts are research. Their *findings* live in [`research/`](research/); we port ideas, not code. |
| **DRY** | Every piece of knowledge has one authoritative home. | Layout parsing, the transform, hit-testing and decoding exist once, in the Rust core. Shells never reimplement them. Constants (thresholds, weights) live in one config module. |
| **Orthogonality** | Independent parts, so a change in one does not ripple. | Core has no platform dependencies. Layout (shape, mapping) is separate from settings (fit, sensitivity, theme). The decoder is replaceable behind one trait. |
| **Hide third parties** | Wrap external APIs in your own abstraction. | Android `InputConnection`, the Rust↔Kotlin bridge and any ML runtime sit behind small interfaces we own. |
| **Good-enough software / don't over-engineer** | Ship something useful, then refine. | the layout editor arrives after the beta basics (decision 0012) and there is no frequency learning (only the personal dictionary, decision 0011). See [product spec](product-spec.md#out-of-scope-for-v1). |
| **Design by contract / crash early** | State preconditions; fail loudly on bad input. | Layout import validates and reports problems with a reason; the core returns typed errors, never silently "fixes" data. |
| **Test ruthlessly** | Automated tests, including against real data. | Decoder accuracy is measured on recorded real swipes, not only simulated ones (the research showed simulation misleads). |
| **Reversibility** | Avoid decisions you cannot undo. | Decisions are logged as short ADRs in [`decisions/`](decisions/) with what would make us revisit. |

## 2. From *The Design of Everyday Things* (Norman)

The product is a physical-feeling control surface, so these apply directly.

| Concept | Meaning | Rule here |
|---|---|---|
| **Conceptual model** | The user's mental picture must match how it works. | Three gestures only, taught plainly: *tap* = main letter, *dart* = short flick, *swipe* = word. The tutorial teaches exactly this. |
| **Signifiers** | Perceivable cues showing what is possible. | Dart hints on keys (toggle in settings). A key's flick characters are drawn spread apart even if the true angles are close. |
| **Affordances** | What the thing allows. | Round keys on arcs the thumb already traces; the grid itself suggests reach. |
| **Mapping** | Controls correspond to effects. | Fit screen: drag, pinch and rotate the keyboard directly, not sliders alone. Left/right mirror is a real mirror. |
| **Feedback** | Tell the user what just happened. | Preview bubble while a dart is held; haptics; the typed word and 5 alternatives after a swipe. |
| **Constraints** | Make wrong actions hard. | Keys cannot be fitted off-screen; import rejects layouts with overlapping keys; presets are read-only. |
| **Error tolerance** | Assume mistakes; make recovery cheap. | Backspace deletes a whole swiped word; holding it offers alternatives. Every setting has a reset. |
| **Discoverability** | The user can find out what to do. | First-run walkthrough, a practice area, and a live preview text box on the settings screen. |

## 3. Agile practice (our interpretation)

We are one product owner plus AI assistants, so we keep the *values* and drop ceremony.

- **Working software over documents.** Docs are short and kept next to the code; the spec is a living file, not a contract.
- **Small, vertical slices.** Each task delivers something a person can try on a phone. No "build the whole core, then the UI".
- **Short feedback loops.** Each milestone ends with a build the owner tries on a real Android device. Thumb feel cannot be tested by automation.
- **Kanban-style flow.** A single prioritised backlog ([roadmap](roadmap.md)); limit work in progress to one milestone at a time; pull the next item when the current one is done.
- **Definition of done.** Builds, tests pass, documented if it changes behaviour or a format, tried on the device when it touches input or UI.
- **Retrospect cheaply.** When something surprising happens (a wrong guess, a failed approach), add a line to the relevant ADR or research doc. The swipe research's "tried and rejected" lists are the model.
- **Evidence over opinion.** Decoder and sensitivity defaults change only with measured data and paired win/loss counts, not totals alone.

## 4. Git practice

Sources for trunk-based development: see links below. The rest is standard practice.

- **Short-lived branches off `main`; merge often.** Trunk-based development favours small, frequent merges into one main branch that is always releasable. Branch names: `type/short-topic` (`docs/…`, `feat/…`, `fix/…`).
- **`main` stays green.** No direct pushes of unfinished work; merge by pull request once builds and tests pass.
- **Atomic commits.** One logical change each, with a message that explains *why*. Do not mix refactors with behaviour changes.
- **Conventional-style subjects:** `feat:`, `fix:`, `docs:`, `test:`, `refactor:`, `build:`, `chore:`. Imperative mood, under about 72 characters.
- **No generated or secret files.** Build outputs, keystores and local config are ignored. Test data (recordings) is committed only with the owner's consent.
- **Feature flags over long branches** for work that spans several merges.
- **History is documentation.** Prefer rebase or squash to keep history linear and readable; never rewrite history that others have pulled.

## Sources

- The Pragmatic Programmer notes: [quick reference](https://www.ccs.neu.edu/home/lieber/courses/csg110/sp08/Pragmatic%20Quick%20Reference.htm), [tracer bullets](https://dev.to/iteration-podcast/tracer-bullets), [DRY and orthogonality interview](https://www.artima.com/intv/dry.html). These are secondary summaries; the book is the authority.
- Norman: [Wikipedia overview](https://en.wikipedia.org/wiki/The_Design_of_Everyday_Things), [author's page](https://www.jnd.org/books/the-design-of-everyday-things-revised-and-expanded/), [UW course slides](https://courses.cs.washington.edu/cse440/18au/slides/CSE440-04-DesignOfEverydayThings.pdf).
- Trunk-based development: [Atlassian](https://www.atlassian.com/continuous-delivery/continuous-integration/trunk-based-development), [Splunk comparison with GitFlow](https://www.splunk.com/en_us/blog/learn/trunk-based-development-vs-gitflow).
- Android keyboards: [Create an input method](https://developer.android.com/guide/topics/text/creating-input-method).
