# Releasing

Breaking these rules breaks upgrades for existing users.

## Changelog

Every user-visible change (UI, features, fixes, security, runtime-relevant dependencies) gets a line under `## [Unreleased]` in [CHANGELOG.md](CHANGELOG.md). Sections, in order: `Added`, `Changed`, `Deprecated`, `Removed`, `Fixed`, `Security`. Skip internal refactors, tests, build infra and docs (unless a policy changes). When in doubt, add it.

## Version bumps

| Change | `versionCode` | `versionName` | `userServiceVersion` |
|---|---|---|---|
| Any release | **+1** | SemVer: patch / minor / major | unchanged |
| `IRecorderService.aidl` | +1 | SemVer | **+1** |
| `AudioRecorderJob` pump (format, FD lifecycle, threading) | +1 | SemVer | **+1** |
| `RecorderService.verifyCaller()` | +1 | SemVer | **+1** |
| `WrappedShellContext` / `HiddenApiBootstrap` | +1 | SemVer | **+1** |
| Other `:userservice` internals | +1 | SemVer | optional |

- `versionCode`, `versionName`: `app/build.gradle.kts`. Android refuses an update with the same code.
- `userServiceVersion`: `userservice/build.gradle.kts`. The `daemon=true` UserService outlives the APK and respawns only on a version mismatch; without a bump the old daemon keeps running and recording fails silently.

## Signing identity

Never change the release key, `keyAlias`, `applicationId` or signing config in an ordinary release: it changes the `verifyCaller()` pin and forces every user to reinstall. If unavoidable, it's a separate major release, announced weeks ahead, with an export/import path.

## Tags

`vX.Y.Z`, or `vX.Y.Z-alpha.1` / `-beta.1` / `-rc.1`. Annotated, from `main`, maintainers only.

## Checklist

- [ ] `## [Unreleased]` → `## [X.Y.Z] — YYYY-MM-DD`, empty sections removed, new empty `## [Unreleased]` above, compare links updated.
- [ ] `versionCode` bumped, `versionName` = tag, `userServiceVersion` per the matrix.
- [ ] `./gradlew test lintRelease assembleRelease` passes (Gradle on JDK 21).
- [ ] Tested on a Pixel and a Samsung, as an upgrade over the previous release.
- [ ] AIDL changed: 5+ calls in a row after the upgrade, no reboot.
- [ ] GitHub Release: signed APK, its SHA-256, changelog entry.
- [ ] Tag pushed.

## Broken release

Never delete or move a pushed tag. Ship X.Y.Z+1, add `> **Warning:** critical defect; use X.Y.Z+1.` under X.Y.Z in the changelog, mark the GitHub Release as pre-release and keep its APK.
