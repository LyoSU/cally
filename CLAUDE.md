# CLAUDE.md

Brief for AI agents. Code conventions: [CONTRIBUTING.md](CONTRIBUTING.md#code-conventions). Versioning and releases: [RELEASING.md](RELEASING.md). Architecture: [docs/architecture.md](docs/architecture.md).

## Project

cally is an Android call recorder that needs no root. Shizuku runs a privileged recorder as the shell user (UID 2000, `com.android.shell`), which is allowed to open the `VOICE_*` audio sources. GPL-3.0-or-later; English is the repo language.

- `:app`: Compose UI (Material 3 Expressive), foreground service, encoding, playback, storage, transcription.
- `:userservice`: the privileged recorder in a Shizuku-spawned `app_process` (`RecorderService`, `WrappedShellContext`, `HiddenApiBootstrap`, `AudioRecorderJob`).
- `:aidl`: the `IRecorderService` Binder contract between them.

Dependency versions live only in `gradle/libs.versions.toml`.

## Don't rename

| Identifier | Why |
|---|---|
| `dev.lyo.callrec` (applicationId, namespaces, packages, AIDL paths) | Signing identity; Shizuku and FileProvider authorities derive from it |
| `dev.lyo.callrec.userservice` | Shizuku loads the daemon class by name; R8 keep rule |
| Release keystore and `keyAlias=callrec` | The `verifyCaller()` pin is derived from this certificate in `userservice/build.gradle.kts`; a new key forces every user to reinstall |
| `CallrecAccessibilityService` | Users enable it by name in system Settings; renaming silently turns it off |

The brand is "cally"; internal identifiers stay `callrec` on purpose.

## Critical code

- `WrappedShellContext`: core of the bypass. Understand the chain `AudioRecord.mAttributionSource ← Context ← Application ← ActivityThread` before touching it.
- `AudioRecorderJob`: the pump runs on the main Looper because AppOps state is thread-local. Don't move it to a Binder thread.
- `RecorderService.verifyCaller()`: runs on every AIDL call (UID plus release-certificate pin). Debug builds have an empty pin and skip it.
- `RecorderController`: the order of the fallback ladder matters for device compatibility.
- Changes to the AIDL contract or any of the above `:userservice` classes require a `userServiceVersion` bump, or the running daemon won't respawn after an upgrade.

## Disclosure hygiene

cally is a clean-room implementation.

- `IMPLEMENTATION_GUIDE.md` is private and gitignored. You may read it locally, but never commit it and never quote or cite it in anything public (commits, PRs, issues, code comments, docs).
- Public text describes only our own design. Don't name commercial or closed-source apps or reveal their package IDs, class names, symbols or internals; generic phrasing like "a closed-source competitor" is fine. If a task seems to need such a reference, ask the maintainer.
- Don't copy code or class structure from other call recorders, open or closed source.
- Keep the scrcpy / yume-chan attribution in the README.

## Off limits

- Analytics, crash reporting, telemetry, update checks or anything else that phones home. The only network use is transcription the user configures.
- Using the AccessibilityService for real work. It's an empty stub for the background-start exemption.
- Reading the call log or contacts beyond showing names in the UI.
- `pm grant CAPTURE_AUDIO_OUTPUT`: it's `signature|privileged|role` and can't be granted.
- Upgrading `material3` (pinned to an alpha outside the Compose BOM for the Expressive APIs) or `hiddenapibypass` (held at 4.3 until tested on devices) without checking release notes and testing.
- Switching to typed Compose Navigation routes without discussion.
- New documentation files unless asked.

## Localization

English is the default (`app/src/main/res/values/`), Ukrainian is in `values-uk/`. Every new user-visible string goes into both. The 18 other `values-*` locales are machine-translated; a missing string falls back to English (lint's MissingTranslation is off). When a locale is added, list it in `res/xml/locale_config.xml`.

## Build

AGP 9.5.1, Gradle 9.8.2, Kotlin 2.4.21, KSP 2.3.13 (no kapt), compileSdk 37, targetSdk 36, JVM toolchain 21. Gradle itself must run on JDK 21: set `JAVA_HOME`, for example to the JDK auto-provisioned under `~/.gradle/jdks`. Lint fails on a JDK 17 daemon.

```bash
./gradlew :app:assembleDebug :app:installDebug
./gradlew test :app:lintDebug
./gradlew :app:connectedAndroidTest    # needs a device
adb logcat -s RecorderController RecorderService AudioRecorderJob
```

AGP 9 has Kotlin built in: never apply `org.jetbrains.kotlin.android` (the build fails), and put `kotlin { }` inside `android { }`. `android.defaults.buildfeatures.buildconfig` no longer exists; modules enable `buildFeatures { buildConfig = true }` themselves.

## Versions

Current: `versionCode = 11`, `versionName = "0.6.0-beta.4"`, `userServiceVersion = 14`. User-visible changes get a line under `## [Unreleased]` in `CHANGELOG.md`. Everything else is in [RELEASING.md](RELEASING.md).
