# Release process: mandatory rules

This document is **load-bearing**. Breaking the versioning rules causes broken upgrades for users (Shizuku daemon mismatch, lost AccessibilityService activation, signing pin mismatch).

## Rules that are NOT optional

### 1. CHANGELOG.md is updated in EVERY user-visible PR

Every PR that changes user-visible behavior (UI, features, fixes, security, dependencies with runtime impact) **must** add a line to the `## [Unreleased]` section of `CHANGELOG.md` under the matching category:

- `### Added`: new features
- `### Changed`: behavior changes to existing features
- `### Fixed`: bug fixes
- `### Security`: security-relevant changes
- `### Removed`: removed features / APIs
- `### Deprecated`: to be removed in upcoming versions

**Not recorded in CHANGELOG:**
- Purely internal refactoring with no visible change
- Test changes
- CI/build infra (no impact on the APK)
- Documentation (CONTRIBUTING / SECURITY / README, unless it's a policy change)

When in doubt, update it. An empty entry is worse than an extra line.

### 2. Version bump matrix

Two separate versions, bumped by different rules:

| What changed | `versionCode` (app) | `versionName` (semver) | `userServiceVersion` |
|---|---|---|---|
| Any release build shipped to users | **+1** required | per semver | unchanged |
| Bug fix (nothing breaks) | +1 | **patch** (0.1.0 → 0.1.1) | unchanged |
| New user-visible feature, backward-compatible | +1 | **minor** (0.1.0 → 0.2.0) | unchanged |
| Breaking change to public UI / data format | +1 | **major** (0.1.0 → 1.0.0) | unchanged |
| Change to `IRecorderService.aidl` (methods, signatures, ParcelFileDescriptor semantics) | +1 | per semver | **+1 required** |
| Change to `AudioRecorderJob` pump semantics (sample rate handling, FD lifecycle, threading) | +1 | per semver | **+1 required** |
| Change to `RecorderService.verifyCaller()` logic | +1 | per semver | **+1 required** |
| Change to `WrappedShellContext` identity or `HiddenApiBootstrap` exemptions | +1 | per semver | **+1 required** |
| Internal-only refactor in `:userservice` without touching AIDL/pump/verify/wrap | +1 | per semver | optional |
| UI additions / fixes in `:app` that don't touch `:userservice` / `:aidl` | +1 | per semver | unchanged |

**Why `userServiceVersion`**: the Shizuku daemon with `daemon=true` outlives our APK. An old daemon at v=10 sees a new APK at v=11 and respawns. Without the bump the daemon keeps running its stale version, AIDL transactions don't match, and the user gets a silent failure.

**Why versionCode always gets +1**: Android Package Manager refuses to update an APK with the same versionCode (downgrade protection). If you build a release without the bump, users can't upgrade over the previous one.

### 3. Signing identity doesn't change between releases without an explicit breaking release

Ask yourself: are all users ready to **reinstall** the app from scratch (losing settings and recordings if backup rules exclude them)?

If not, you **can NOT** change:

- `keyAlias`
- The release keystore (new store = new SHA-256)
- `applicationId`
- The signing config in general

A signing change means the new APK isn't treated as an upgrade, and the old one has to be uninstalled. If your use case needs this (e.g. a rebrand `dev.lyo.callrec` → `dev.lyo.cally`), it's a **separate major release** with a 4-6 week advance announcement and migration tooling (export → reimport).

### 4. Tag format

```
v<MAJOR>.<MINOR>.<PATCH>          # regular release
v<MAJOR>.<MINOR>.<PATCH>-<pre>    # pre-release: -alpha.1, -beta.2, -rc.1
```

The tag is created from `main` after the CHANGELOG `[Unreleased]` section has been renamed to `[X.Y.Z]` with a date.

```bash
git tag -a v0.2.0 -m "cally v0.2.0 — short description"
git push origin v0.2.0
```

## Release checklist (pre-flight)

Before `git tag`, go through:

- [ ] All user-visible changes since the last tag are described under `## [Unreleased]` in CHANGELOG.md
- [ ] `## [Unreleased]` renamed to `## [X.Y.Z] — YYYY-MM-DD`
- [ ] A new empty `## [Unreleased]` heading with subsections created in CHANGELOG.md
- [ ] Compare links at the bottom of CHANGELOG.md updated
- [ ] `versionCode` in `app/build.gradle.kts` bumped
- [ ] `versionName` in `app/build.gradle.kts` matches the new tag
- [ ] `userServiceVersion` in `userservice/build.gradle.kts` bumped if needed (see the matrix above)
- [ ] `./gradlew test lintRelease assembleRelease` passes without errors
- [ ] Release APK tested on a real device (at least one Pixel + one Samsung)
- [ ] Release APK tested as an upgrade over the previous release (not a fresh install)
- [ ] If AIDL changed: **mandatory** soak test, 5+ calls in a row after the upgrade without rebooting the device (verifies daemon respawn)
- [ ] Signed APK uploaded to the GitHub Release with its SHA-256 in the release notes
- [ ] CHANGELOG entry copied into the release notes
- [ ] Tag created and pushed

## Rollback

If a release is broken:

1. **Do NOT `git tag -d` a tag that's already pushed**: users may have cloned it.
2. Ship a **patch release** (X.Y.Z+1) with the fix. Never "replace" a tag.
3. In CHANGELOG under X.Y.Z, add: `> ⚠️ This release has a critical defect — use X.Y.Z+1.`
4. In the GitHub Release, click "Mark as pre-release", or remove it from the releases list if critical.
5. Don't delete the signed APK from release assets: users already have it.

## Who can tag

Only maintainers with commit access to `main`. A tag is a public promise about compatibility and security. Don't tag from a feature branch.
