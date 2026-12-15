# Contributing

Issues, PRs and commits in English or Ukrainian.

## Most wanted

- **Device reports**: test on a phone not in [docs/device-matrix.md](docs/device-matrix.md) and add a row ([how](docs/device-matrix.md#how-to-contribute-a-row)) or open a *Device coverage report* issue.
- More UI languages, an encrypted vault (AES-GCM behind PIN/biometric), UX polish.

## Workflow

1. Branch from `main`: `feat/…`, `fix/…`, `docs/…`.
2. Small commits in [Conventional Commits](https://www.conventionalcommits.org/) form: `feat(playback): …`, `fix: …`, `docs: …`, `chore: …`.
3. Before pushing: `./gradlew spotlessApply test :app:lintDebug :app:assembleDebug`, with Gradle on JDK 21. CI runs the same checks on every push and PR.
4. User-visible change: add a line under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md).
5. `:aidl` or privileged-recorder change: check the [version bump matrix](RELEASING.md#version-bumps).
6. PR description: why, not what.

Build details: [README → Build](README.md#build).

## Code conventions

- Kotlin official style, enforced by [.editorconfig](.editorconfig) (4 spaces, 100 columns, LF).
- `// SPDX-License-Identifier: GPL-3.0-or-later` at the top of every Kotlin and AIDL file.
- Comments explain why, not what. No emoji in code, comments or logs.
- KDoc on public API in `:userservice`.
- User-visible text only in string resources, in both `values/` (English) and `values-uk/` (Ukrainian). The other `values-*` locales are machine-translated; a string missing there falls back to English, so adding it is welcome but optional. In Compose use `stringResource(...)`, not `LocalContext.current.getString(...)`.
- No blocking I/O (disk, network, database, blocking Binder calls) on the main thread.
- Manual DI via `AppContainer`; no Hilt, Dagger or Koin.
- Dependencies only via `gradle/libs.versions.toml`; no analytics, crash reporting or other network SDKs.
- Don't add lint warnings.

## Also

- Security issues: [SECURITY.md](SECURITY.md), not public issues.
- [Code of Conduct](CODE_OF_CONDUCT.md) applies.
- Contributions are GPL-3.0-or-later; no CLA.
