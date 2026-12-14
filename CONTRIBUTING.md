# Contributing to cally

Thanks for wanting to help. This document explains how to get involved without going in circles.

> **Language:** issues, PRs and commits are welcome in English or Ukrainian.

## What helps most right now

The biggest gap is **device coverage**. We've tested on a limited set of Pixel/Samsung devices; the bypass is sensitive to the vendor HAL. If you have a phone not listed in `docs/device-matrix.md`, run `./gradlew installDebug`, make a test call, and report in an issue:

- `Build.MANUFACTURER`, `Build.MODEL`, `Build.FINGERPRINT`
- Android version, patch level
- Which of the 5 strategies worked (shown in Settings → Debug, or in logcat `RecorderController`)
- Whether the call involved ringback tones, a BT headset, or SIM switching
- A sample uplink/downlink WAV (10-20 s; a test call to yourself is fine)

Add the result to `docs/device-matrix.md` and open a PR.

## Other wanted areas

- **i18n**: more locales beyond English and Ukrainian are welcome.
- **SAF integration**: `OpenDocumentTree` + `MediaStore` mirror.
- **Encrypted vault**: AES-GCM encryption of recordings behind PIN/biometric.
- **Design**: the app is functional; UX critique and Material 3 Expressive polish are valuable.

## Workflow

1. Fork → branch (`feat/xyz`, `fix/xyz`, `docs/xyz`).
2. Small, logical commits (Conventional Commits encouraged: `feat(playback):`, `fix:`, `docs:`).
3. PR against `main`. Explain why, not what (the diff shows that).
4. Link the issue if there is one.
5. **If the PR changes user-visible behavior, update the `## [Unreleased]` section of `CHANGELOG.md`.** This is mandatory. Versioning and release rules are in [`RELEASING.md`](RELEASING.md).
6. CI must pass (lint + unit tests + assembleDebug).

## Releases and versioning

These rules are for maintainers, but contributors should know them too, so PRs don't get blocked during release prep:

- **Every release build → +1 to `versionCode`** (Android refuses to upgrade an APK with the same versionCode).
- **Changes to `IRecorderService.aidl`, `AudioRecorderJob` pump logic, `verifyCaller()`, `WrappedShellContext`, `HiddenApiBootstrap` → +1 to `userServiceVersion`.** Otherwise the Shizuku daemon with `daemon=true` won't respawn, AIDL transactions won't match, and the user gets a silent failure.
- Full matrix and pre-flight checklist: [`RELEASING.md`](RELEASING.md).

## Local build

```bash
./gradlew :app:assembleDebug                  # APK in app/build/outputs/apk/debug/
./gradlew :app:lintDebug                      # AGP lint
./gradlew test                                # unit tests
./gradlew :app:connectedAndroidTest           # instrumented (needs a device)
```

Release signing is optional for development: the `signingConfigs.release` block in `app/build.gradle.kts` activates only if `keystore.properties` exists in the project root. Instructions are in the README.

## Code style

- Kotlin official code style (`kotlin.code.style=official` in `gradle.properties`).
- Lint warnings don't fail the build (`warningsAsErrors=false`), but don't add new ones.
- No self-describing comments: a comment should explain **why**, not **what**. If a comment repeats the function name, delete it.
- Public API → KDoc; internal code can go without.

## Community conduct

See the [Code of Conduct](CODE_OF_CONDUCT.md) (Contributor Covenant 2.1).

## Security reports

Not in public issues; see [SECURITY.md](SECURITY.md).

## More documentation

- [`PRIVACY.md`](PRIVACY.md): the exact data-handling perimeter.
- [`docs/architecture.md`](docs/architecture.md): public architecture overview.
- [`docs/threat-model.md`](docs/threat-model.md): what we protect against, and what we don't.
- [`docs/device-matrix.md`](docs/device-matrix.md): real results on specific devices.
- [`RELEASING.md`](RELEASING.md): mandatory release process and versioning rules.
- [`CLAUDE.md`](CLAUDE.md): instructions for AI agents working on the code.

## License

All contributions are under GPL-3.0-or-later (like the rest of the code). Submitting a PR means agreeing to this license; no additional CLA.
