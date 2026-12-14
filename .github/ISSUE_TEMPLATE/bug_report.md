---
name: Bug report
about: Something doesn't work as described
title: 'bug: '
labels: bug
assignees: ''

---

## What happened

<!-- What you saw, and what you expected instead -->

## Steps to reproduce

1.

## Device

- Model and Android version:
- cally version: <!-- Settings → About -->
- Shizuku build and version:
- cally accessibility service enabled: <!-- yes / no -->
- Battery optimization exemption: <!-- yes / no -->

## Logs

```
adb logcat -d -s RecorderController RecorderService AudioRecorderJob CallMonitorService > log.txt
```

<!-- Attach log.txt. Remove phone numbers and contact names first.
     Check docs/device-matrix.md and existing issues before filing. -->
