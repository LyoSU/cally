# Device compatibility matrix

Real recording test results on specific devices. Contribute via PR (see [CONTRIBUTING.md](../CONTRIBUTING.md) → "What helps most right now").

## Result scale

- ✅ — both sides audible at a sufficient level (uplink RMS > -40 dBFS, downlink RMS > -40 dBFS), no crash
- ⚠️ — records, but one side is quiet or has artifacts
- 🟥 — fallback went down to MIC-only, no downlink
- ❌ — `STATE_UNINITIALIZED` / SecurityException / crash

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

1. Install the debug build: `./gradlew :app:installDebug`.
2. Start Shizuku and grant the permission.
3. Make a test call to yourself (to another SIM / SIP number).
4. In the app, open Settings → Debug to see which strategy was used (or in logcat: `adb logcat -s RecorderController`).
5. Listen to both tracks in the player and judge the level.
6. Add a row to the matching table, optionally with `Build.FINGERPRINT` in the notes.

Full format for reproducibility: `Build.MANUFACTURER` / `Build.MODEL` (Android `Build.VERSION.RELEASE`, patch `Build.VERSION.SECURITY_PATCH`), the strategy from `RecorderController` (e.g. `DualUplinkDownlink`), and the result on the scale above.
