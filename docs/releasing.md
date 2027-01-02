# Releasing and installing the beta

The beta is installed with adb on a few phones. There is no store listing and no network permission: nothing is
downloaded, so an update is always a new APK installed over the old one.

## Versions

`versionName` (shown to people) and `versionCode` (a whole number that must go up with every build handed out) are in
`android/app/build.gradle.kts`. Raise both for every build that leaves the developer's machine: a patch (0.2.0 → 0.2.1)
for fixes, a minor (0.3.0) for a finished roadmap milestone. Tag the commit that was built: `git tag v0.2.0`.

## Signing

A phone only accepts an update signed with the same key as the installed app, so the key is a long-term identity.

* Make one key and keep it safe (a password manager and one offline copy; it is never committed — `*.jks`, `*.keystore`
  and `keystore.properties` are in `.gitignore`):
  `keytool -genkeypair -v -keystore ~/ergokey-release.jks -alias ergokey -keyalg RSA -keysize 4096 -validity 10000`
* Create `android/keystore.properties` (also never committed):
  ```
  storeFile=/home/you/ergokey-release.jks
  storePassword=...
  keyAlias=ergokey
  keyPassword=...
  ```
* Without that file the release is signed with the debug key. That is fine for the first few phones but those phones can
  then only be updated by a build made with the same debug key (the one in `~/.android`). Changing to the release key
  later means uninstalling first, which **erases the personal dictionary and settings** on that phone.

## Building and installing

```
adb devices                      # find the phone's serial
scripts/install.sh <serial>      # builds the release APK and installs it over the old one
```

The serial is required on purpose. Turn on USB debugging on the phone (Developer options) and accept the computer's key
when asked. On the phone, turn ErgoKey on under Settings → System → Keyboard → On-screen keyboard → Manage keyboards.

## Before handing a build out

1. `cd core && cargo fmt --check && cargo clippy --workspace --all-targets -- -D warnings && cargo test --workspace`
2. Build and run on the emulator: type with swipe and taps, open every settings screen.
3. Update check (on the emulator or a spare phone, never a phone someone relies on): install the previous release, type a word into the personal dictionary, change a setting, install the new
   APK with `adb install -r` (not uninstall), and confirm the setting and the dictionary word are still there. App data is
   kept by `-r`; the package name and signing key must be the same.
4. Bump the versions, commit, tag, build.

## What testers should know

ErgoKey has no network access, keeps no record of what is typed, and only remembers the words of the personal dictionary
(Settings → Dictionary, where they can be seen and removed). Problems are reported by hand (there is no crash
reporting); ask for the version shown at the top of the About screen (Privacy and licences).
