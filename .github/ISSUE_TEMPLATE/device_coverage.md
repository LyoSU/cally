---
name: Device coverage report
about: Results from testing cally on a device not yet in the matrix
title: 'device: '
labels: device-coverage
assignees: ''

---

**Device:** <!-- e.g. Samsung Galaxy S24 Ultra -->
**Android / skin:** <!-- e.g. 14, One UI 6.1 -->
**Security patch:** <!-- e.g. 2026-04 -->
**Build fingerprint:** <!-- adb shell getprop ro.build.fingerprint -->

**Strategy:** <!-- as shown in Settings: DualUplinkDownlink / DualMicDownlink / SingleVoiceCallStereo / SingleVoiceCallMono / SingleMic -->
**Result:** <!-- OK / Partial / Mic-only / Failed, see docs/device-matrix.md -->
**Stable over 5+ calls:** <!-- yes / no / not tested -->

Tested with:

- [ ] Regular cellular call
- [ ] Bluetooth headset
- [ ] Speakerphone toggled during the call
- [ ] SIM switch during the call
- [ ] Call longer than 10 minutes

## Notes

<!-- HAL quirks, anything unusual. An optional 10-20 s sample of a call to yourself helps;
     never upload calls with other people. Remove numbers and names from logs. -->
