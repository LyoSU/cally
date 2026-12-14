<!--
Thanks for the PR. The checklist below saves us from asking basic questions in comments.
If something isn't relevant, strike it through or delete it.
-->

## What changed

<!-- Short description: why, not what (the diff shows that) -->

## Type of change

- [ ] Bug fix
- [ ] New feature
- [ ] Breaking change (change to public UI / behavior / data format)
- [ ] Change to `IRecorderService.aidl` / `AudioRecorderJob` / `verifyCaller()` / `WrappedShellContext` (requires a `userServiceVersion` bump)
- [ ] Documentation / tests / CI / build infra
- [ ] Refactor with no behavior change

## Checklist

- [ ] I've read [`CONTRIBUTING.md`](../CONTRIBUTING.md)
- [ ] Tests pass locally (`./gradlew test`)
- [ ] Lint passes (`./gradlew lintDebug`)
- [ ] I've updated the `## [Unreleased]` section in [`CHANGELOG.md`](../CHANGELOG.md) (if the change is user-visible)
- [ ] If AIDL / pump / verify / WrappedShellContext changed: bumped `userServiceVersion` in `userservice/build.gradle.kts` (see [`RELEASING.md`](../RELEASING.md))
- [ ] If this changes device coverage: updated `docs/device-matrix.md`
- [ ] No emoji in code, no self-describing comments (see CONTRIBUTING)

## Tested on

<!-- Pixel 7 / Samsung S22 / etc. Required for changes in `:userservice` -->

## Related issues / discussions

<!-- Closes #123 / Refs #456 -->
