# CLAUDE.md

Instructions for Claude Code or any other AI agent working on this repo. Useful reading for humans too.

## What this is

**cally** is an Android call recorder for Pixel 6+ and other modern Android devices, working through Shizuku with no root and no unlocked bootloader. It bypasses Google's block on the `VOICE_*` AudioSource via UID impersonation of `com.android.shell` inside a Shizuku UserService.

GPL-3.0-or-later. A Ukrainian project; English is the main language of the repo and docs.

## Architecture (3 Gradle modules)

- **`:app`**: Compose UI (Material 3 Expressive), foreground service, AAC encoder, MediaSession, transcription. JVM toolchain 21.
- **`:userservice`**: the privileged recorder, run in a Shizuku-spawned `app_process` (UID 2000 = shell). All the reflection magic lives here: `WrappedShellContext`, `HiddenApiBootstrap`, `AudioRecorderJob`.
- **`:aidl`**: the pure `IRecorderService` contract for Binder IPC between the app and shell processes.

Dependencies: `gradle/libs.versions.toml` (single source of truth, version catalog).

## Localization

- App UI default locale is **English** (`app/src/main/res/values/`). Ukrainian lives in `values-uk/`. Any new user-facing string goes into both.
- `README.md` is English-only.

## Load-bearing identifiers: do NOT rename without a big-bang refactor

| Identifier | Where it lives | Why it's load-bearing |
|---|---|---|
| `dev.lyo.callrec` | applicationId, namespace, all Kotlin package paths, AIDL paths | The signing pin (`callrec.signingSha256`) is bound to applicationId. ShizukuProvider authority = `${applicationId}.shizuku`. FileProvider authority = `${applicationId}.fileprovider`. Every `.kt` file imports `dev.lyo.callrec.*`. |
| `dev.lyo.callrec.userservice` | `:userservice` namespace, AIDL `Stub.asInterface` reflection | FQCN of the UserService daemon class; Shizuku launches it via reflection. An R8 keep rule prevents minification renames. |
| `keyAlias=callrec` | release keystore | Renaming needs a new keystore + new signingSha256 hash, and every user reinstalls (signature changed). |
| `callrec.signingSha256` | Gradle property name | Hardcoded in `userservice/build.gradle.kts:21` as `BuildConfig.APP_SIGNING_SHA256`. Renaming the property breaks CI/CD. |
| `CallrecAccessibilityService` | Class name + manifest entry + accessibility_service_config.xml | Users enable it in system Settings → Accessibility; renaming after release loses the activation for every existing user. |

**Brand** = "cally" (README, app_name, rootProject.name). **Internal identifiers** = `callrec` (legacy from the first iteration). This inconsistency is **intentional**: the brand can evolve, the signing identity can't.

If a full `callrec → cally` rebrand is ever needed, do it in a separate feature branch, don't mix it with functional changes, and always bump the userservice versionCode (`userServiceVersion` in `userservice/build.gradle.kts`).

## Critical files (don't break them)

- `userservice/.../WrappedShellContext.kt`: the heart of the bypass. Every method exists for a specific reason. Change it only with full understanding of the chain `AudioRecord.mAttributionSource ← Context ← Application ← ActivityThread`.
- `userservice/.../AudioRecorderJob.kt`: pump on the main Looper (AppOps thread-locals). Don't move it to a Binder thread.
- `userservice/.../RecorderService.kt::verifyCaller()`: runs on **every** AIDL call. UID + SHA-256 release-cert pin. Debug builds skip verification (signingSha256 is empty).
- `app/.../recorder/RecorderController.kt`: the 5-step fallback ladder. The strategy order is load-bearing for the compatibility matrix; changing it means device-matrix regressions.
- `aidl/src/main/aidl/.../IRecorderService.aidl`: any change = bump `userServiceVersion` in `userservice/build.gradle.kts`. The daemon with `daemon=true` outlives an APK upgrade and respawns itself on version mismatch.

## Disclosure hygiene (important)

This project is a clean-room implementation. Some files and notes the author keeps **locally** don't belong in the public repo. Rules:

- **`IMPLEMENTATION_GUIDE.md` is gitignored and private.** It's an internal engineering brief that may later be adapted into a technical write-up / paid material. **Never commit it by accident**, never quote it in public artifacts (commit messages, PR descriptions, issues, code comments).
- **In public code / comments / README / commit messages / PRs / issues, describe only our own architecture.** In general, don't mention specific commercial / closed-source apps, their obfuscated class names, package IDs, internal symbol names or implementation details. Generic comparisons ("the leading proprietary call recorder", "closed-source competitor", "commercial Android voice-recording apps") are okay. Specific product references with internal details are not.
- The technical side of the bypass (`WrappedShellContext`, `HiddenApiBootstrap`, the fallback ladder) is our own engineering, public, and described in the README. Attribution to scrcpy/yume-chan for the first layers of the attribution technique is mandatory (it's in README → How it works).
- If a task requires referring to a closed-source product, ask the author; **don't** do it on your own.

## Forbidden dependencies and features

- ❌ Firebase / Crashlytics / Sentry / Mixpanel / Amplitude / any analytics
- ❌ AccessibilityService for core functionality (an empty stub service is OK; it exists only for the FGS-from-background exemption)
- ❌ INTERNET for anything other than user-opt-in transcription
- ❌ Reading CallLog / Contacts beyond metadata resolution for the UI
- ❌ Any "phone home": version checks, telemetry, error reporting

User-configurable cloud STT is okay (the user decided, entered an API key, picked an endpoint). Nothing else goes over the network.

## Build & test commands

```bash
./gradlew :app:assembleDebug              # Debug APK
./gradlew :app:assembleRelease            # Release APK (requires keystore.properties)
./gradlew :app:installDebug               # Install to connected device
./gradlew test                            # Unit tests
./gradlew :app:lintDebug                  # Android lint
./gradlew :app:connectedAndroidTest       # Instrumented (requires a device)
adb logcat -s RecorderController RecorderService AudioRecorderJob  # bypass debugging
```

JDK 21 toolchain (auto-provisioned via the foojay resolver). Gradle 9.6.1 + AGP 9.3.1 + Kotlin 2.3.21 (K2), compileSdk 37 / targetSdk 36. KSP, not kapt.

**AGP 9 gotcha:** the `org.jetbrains.kotlin.android` plugin is no longer applied; Kotlin support is built into AGP. Don't add it back to any module, or the build fails on apply. The `kotlin { }` block lives inside `android { }`. Likewise, `android.defaults.buildfeatures.buildconfig` was removed from `gradle.properties` (deleted in AGP 9); modules enable `buildFeatures { buildConfig = true }` explicitly.

## Code style

- Kotlin official style (`kotlin.code.style=official`)
- Conventional Commits encouraged: `feat(playback):`, `fix:`, `docs:`, `chore:`
- **No self-describing comments**: a comment explains **why**, not **what**. If a comment repeats the function name or describes logic that's obvious from the code, delete it.
- KDoc on public API in `:userservice` (the reflection magic there needs explaining).
- No emojis in code.
- Files start with `// SPDX-License-Identifier: GPL-3.0-or-later` (all 65 .kt files already do).

## What NOT to do (common agent mistakes)

- DON'T create documentation files (extra CHANGELOGs, ARCHITECTURE.md, ROADMAP.md, etc.) without an explicit request. The current set is enough.
- DON'T change the `material3` version without checking the alpha → alpha release notes (1.5.0-alpha14: the Material 3 Expressive surface is already public; before that it was internal).
- DON'T add Hilt, Dagger or Koin. DI in the project is manual (`AppContainer`), on purpose.
- DON'T switch to Compose Navigation typed routes without consideration; the current string-based approach costs nothing at this project size.
- DON'T copy code verbatim from other call recorders (open- or closed-source): this is a clean-room implementation. If you need a conceptual reference, write your own implementation on top of the ideas; don't copy symbols / class structures.
- DON'T add `pm grant CAPTURE_AUDIO_OUTPUT` to the debug flow. It won't work (signature|privileged|role permission); a wasted attempt.

## Memory and context

`IMPLEMENTATION_GUIDE.md` (gitignored, local) is a deep internal technical brief. If it exists locally you may read it for context, but **never quote it in public artifacts** (commit messages, PR descriptions, issue replies, code comments). Some sections of it are sensitive and meant for private use only.

## Releases and versioning

**Full rules are in [`RELEASING.md`](RELEASING.md). Don't improvise.**

Current version: `versionCode = 7`, `versionName = "0.5.1"`, `userServiceVersion = 12`.

Mandatory rules in short:

- Every release build → **+1 to `versionCode`** (Android refuses an upgrade with the same code).
- Changes to `IRecorderService.aidl` / the `AudioRecorderJob` pump / `verifyCaller()` / `WrappedShellContext` / `HiddenApiBootstrap` → **+1 to `userServiceVersion`** (otherwise the Shizuku daemon won't respawn).
- Every user-visible PR → **must update the `## [Unreleased]` section of `CHANGELOG.md`** (Keep a Changelog format).
- Tag format: `v<MAJOR>.<MINOR>.<PATCH>`. GitHub Release with the signed APK + SHA-256 in the release notes.

The pre-flight checklist before `git tag` is in [`RELEASING.md`](RELEASING.md). Do ALL of it.
