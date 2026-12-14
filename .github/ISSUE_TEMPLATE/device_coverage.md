---
name: Device coverage report
about: I tested on a new device and want to add the result to the device matrix
title: 'device: '
labels: device-coverage
assignees: ''

---

## Device

- **Manufacturer/Model:** <!-- e.g. Samsung Galaxy S24 Ultra -->
- **Android:** <!-- e.g. 14 (One UI 6.1) -->
- **Security patch:** <!-- e.g. 2026-04 -->
- **Build.FINGERPRINT:** <!-- adb shell getprop ro.build.fingerprint -->

## Result

- **Strategy that worked:** <!-- DualUplinkDownlink / DualMicDownlink / SingleVoiceCallStereo / SingleVoiceCallMono / SingleMic -->
- **Result scale:** <!-- ✅ both sides / ⚠️ imbalance / 🟥 MIC-only / ❌ crash -->
- **Uplink RMS (approx.):** <!-- from Settings → Debug -->
- **Downlink RMS (approx.):**
- **Stable over 5+ calls in a row:** <!-- yes / no / not tested -->

## Scenarios

- [ ] Regular call (cellular voice)
- [ ] With a BT headset during the call
- [ ] With speakerphone toggle
- [ ] Switching SIM 1↔2 during the call
- [ ] Long call (10+ min)

## Audio sample (optional)

<!-- 10-20 s of a test call to yourself (second SIM/SIP), so we can hear the quality.
     Do NOT upload real conversations with third parties without their consent. -->

## Notes

<!-- HAL quirks, vendor specifics, recurring issues -->

## Checklist

- [ ] I'm ready to add a row to [`docs/device-matrix.md`](../../docs/device-matrix.md) via PR (or I'd like a maintainer to add it)
- [ ] I removed sensitive information from logs / audio
