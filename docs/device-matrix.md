# Device compatibility matrix

Recording results on real devices. To add yours, see [below](#how-to-contribute-a-row).

## Result scale

| Result | Meaning |
|---|---|
| **OK** | Both sides clearly audible (uplink and downlink RMS above −40 dBFS), no crash |
| **Partial** | Records, but one side is quiet or has artifacts |
| **Mic-only** | The ladder fell back to `MIC`; no downlink |
| **Failed** | `STATE_UNINITIALIZED`, `SecurityException` or a crash |

## Pixel

| Device | Android | Patch | Strategy | Result | Notes |
|---|---|---|---|---|---|
| _add yours_ | | | | | |

## Samsung

| Device | Android / One UI | Patch | Strategy | Result | Notes |
|---|---|---|---|---|---|
| _add yours_ | | | | | |

## Others (Xiaomi, Nothing, OnePlus, Honor, ...)

| Device | Android | Patch | Strategy | Result | Notes |
|---|---|---|---|---|---|
| _add yours_ | | | | | |

## How to contribute a row

1. Install cally (release or `./gradlew :app:installDebug`), start Shizuku and grant access.
2. Call yourself from a second SIM or a SIP number, ideally 5+ times.
3. Note the strategy shown in Settings (or `adb logcat -s RecorderController`): `DualUplinkDownlink`, `DualMicDownlink`, `SingleVoiceCallStereo`, `SingleVoiceCallMono` or `SingleMic`.
4. Listen to both tracks and rate the result on the scale above.
5. Add a row in a PR, or open a *Device coverage report* issue.
