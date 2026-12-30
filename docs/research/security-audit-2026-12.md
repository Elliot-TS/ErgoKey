ErgoKey security and privacy audit (commit 51ba63c)

I found nothing malicious and nothing that contradicts your privacy promise. ErgoKey today has no network access, stores nothing and doesn't log what you type. The issues below are gaps to close before you add swiping or layout import, or share builds.

I read all the code, build files and git history. I also ran the tests, checked the Rust dependencies for known vulnerabilities, and fed hostile layout files to the parser.

Issues in the code now

1. Password fields are treated like any other field (medium)

ErgoKeyService.onStartInputView never checks the field type, and KeyboardView lines 88–93 light up every pressed key. A screen recording or cast could therefore reveal a password.
The roadmap makes this worse. Swiping, suggestions and recording arrive in M4, but password detection is M5-3. For that stretch the app would break ADR 0005.
Fix: move M5-3 ahead of M4. Detect all the password types (text, web, visible and number), and turn off highlights, swiping, suggestions and recording there.
Also honour IME_FLAG_NO_PERSONALIZED_LEARNING, which apps set when they don't want a keyboard learning from a field. developer.android.com

2. Only debug builds exist (low now, fix before sharing)

run-emulator.sh installs a debuggable app, so a computer trusted for USB debugging could attach to it and watch your typing.
cargoNdk has no --release option, so even a release APK would contain the debug Rust library.
Compiled libraries also keep paths from your home folder, which can include your username. I confirmed this in a Linux build, in both debug and release modes.
Fix: build Rust with --release for release APKs, and use --remap-path-prefix.

3. "No network" is true but not enforced (low)

A library added later could bring in the internet permission without you noticing, because Android merges library manifests into yours.
Fix: declare INTERNET with tools:node="remove". Then have CI build the APK and fail if any unexpected permission appears. CI doesn't build Android at all yet.

4. Backspace reads more than it needs (low)

getSelectedText(0) pulls in the whole selection just to see whether it's empty. The text is discarded, but a keyboard shouldn't read it.
Fix: send KEYCODE_DEL instead, which also handles emoji better. Accents read only one character, which is reasonable.

5. Build dependencies could be locked down more (low)

GitHub Actions use movable tags, and rust-toolchain@stable is a branch. Pin them to commit hashes.
Gradle dependencies have no checksum verification. Add verification-metadata.xml.
Cargo runs without --locked, and nothing scans for vulnerabilities. Add both to CI.
The scan found no known vulnerabilities, only one unmaintained crate (basic-toml, pulled in by UniFFI).

6. Phone-to-phone transfer isn't blocked (low, nothing stored yet)

allowBackup="false" is set, but from Android 12 it stops only cloud and ADB backups, not direct device migration. developer.android.com
Fix: add dataExtractionRules before you store settings or recordings.
Fix before layout import (M2-4)

Only your bundled layouts load today. Once people share layouts, treat those files as hostile:

Test file	Result
10,000 overlapping keys (136 KB)	The validator used 6 GB of memory and 9 seconds, which would crash a phone
Two keys 1 km apart	Accepted, and would make the keyboard cover the screen
A dart that types hidden multi-line text	Accepted with no warning, and the key doesn't show it
Deep nesting, oversized numbers	Rejected cleanly

The hidden text matters most, because a newline could run a command in a terminal app. Limit file size, key count, coordinates and label length. Stop after a set number of errors, and list any multi-character output in the import report.

Things that are public
Your email: every commit shows your believershome.com address. GitHub's no-reply address would hide it in future commits.
Swipe recordings: M0-4 plans to put real ones in testdata/. They capture how you move and possibly what you typed, and git history is hard to erase. I'd ignore that folder by default.
What checked out
The keyboard service is protected so only Android can connect to it.
There are no secrets in the git history, and no hidden characters or scripts in the files.
The Gradle wrapper and download hash match the official 9.7.1 checksums. gradle.org
JNA, the only direct Android dependency, requests no permissions.
Two SVGs contain embedded metadata, but it only says that Claude provided the file.

For iOS: leave "Full Access" off (RequestsOpenAccess false), so that iOS itself blocks the keyboard from using the network.

What I couldn't check
I couldn't build the APK, because Google's and Maven's servers are blocked here. Check the final merged manifest yourself.
I checked JNA from its GitHub release, not the Maven copy your build downloads.
I couldn't see your GitHub settings. Check that branch protection, secret scanning and two-factor login are on.
