---
name: Bug report
about: Something doesn't work as described
title: 'bug: '
labels: bug
assignees: ''

---

## Description

<!-- What happens vs. what you expected -->

## Reproduce

1. ...
2. ...
3. ...

## Device

- Model: <!-- e.g. Pixel 7 -->
- Android: <!-- e.g. 14, patch 2026-03 -->
- cally version: <!-- from Settings → About -->
- Shizuku version:
- AccessibilityService toggle enabled:
- Battery optimization exemption:

## Logcat (if relevant)

```
adb logcat -d -s RecorderController RecorderService AudioRecorderJob CallMonitorService > log.txt
```

<!-- Attach log.txt or paste an excerpt here. CHECK that it contains no phone numbers / names from Contacts. -->

## Additional information

<!-- Screenshots, audio samples (test calls only, no real-call audio), anything useful -->

## Checklist

- [ ] I checked that this isn't a duplicate of an existing issue
- [ ] I removed sensitive information from the logs (numbers, names)
- [ ] I read [`docs/device-matrix.md`](../../docs/device-matrix.md) and compared my device with the documented state
