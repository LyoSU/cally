# Architecture

A public overview of the cally architecture, without internal bypass cookbooks (detailed engineering notes are private).

## High-level

```
┌─────────────────────────────────────────────────────────────────┐
│   App process (UID = u0_aXXX)                                   │
│   dev.lyo.callrec                                               │
│                                                                 │
│   ┌──────────────┐  ┌───────────────────┐  ┌────────────────┐   │
│   │ Compose UI   │  │ CallStateReceiver │  │ AAC Encoder    │   │
│   │ (4 screens)  │  │ + CallMonitorSrvc │  │ (MediaCodec +  │   │
│   │              │  │ (PHONE_STATE →    │  │  MediaMuxer)   │   │
│   │ Onboarding   │  │  bind UserSrv)    │  │                │   │
│   │ Primary      │  │                   │  │ AudioMixer     │   │
│   │ Playback     │  │ FGS               │  │ (mix-to-stereo │   │
│   │ Settings     │  │ type=specialUse   │  │  for share)    │   │
│   └──────────────┘  └───────────────────┘  └────────────────┘   │
│        │                    │                       │           │
│        │                    │  Shizuku.bindUserSrv  │           │
│        │                    ▼  (daemon=true)        │           │
│        │            ┌───────────────────┐           │           │
│        │            │ ShizukuClient     │           │           │
│        │            └───────┬───────────┘           │           │
│        │                    │                       │           │
│        ▼                    │                       ▼           │
│   ┌──────────┐               │              ┌──────────────┐    │
│   │ Room DB  │               │              │ FileProvider │    │
│   │ (call    │               │              │ (share with  │    │
│   │  meta)   │               │              │  external)   │    │
│   └──────────┘               │              └──────────────┘    │
│   ┌──────────┐               │                                  │
│   │DataStore │               │                                  │
│   │(settings)│               │                                  │
│   └──────────┘               │                                  │
└─────────────────────────────┼──────────────────────────────────┘
                               │ AIDL (1-way Binder)
                               │ IRecorderService
                               │
┌─────────────────────────────┼──────────────────────────────────┐
│   Shizuku UserService process (UID = 2000 = shell)              │
│   (spawned from app_process by Shizuku)                         │
│                                                                 │
│   ┌──────────────────┐    ┌─────────────────────────────────┐   │
│   │ RecorderService  │    │ AudioRecorderJob × 2 (parallel) │   │
│   │ (AIDL Stub)      │───▶│  - uplink pump                  │   │
│   │ verifyCaller()   │    │  - downlink pump                │   │
│   │  on every call   │    │ AudioRecord with attribution    │   │
│   └──────────────────┘    │ as com.android.shell             │   │
│                           │ (UID 2000 + valid pkg DB entry) │   │
│                           └─────────────────────────────────┘   │
│                                       │                         │
│                                       ▼                         │
│                           ParcelFileDescriptor (PCM frames)     │
└────────────────────────────────────────┼────────────────────────┘
                                         │
                                         ▼
                                  back to app process
                                  AAC encoder writes to
                                  Android/data/.../recordings/
```

## Why 3 modules

- **`:aidl`**: a separate Android library module containing only the AIDL contract. It's separate because both `:app` (caller side) and `:userservice` (callee side) import it, and neither of them should import the other.
- **`:userservice`**: a separate Android library module for code that is loaded and run in the Shizuku-spawned `app_process` (UID shell). Its own R8/ProGuard preset (`consumer-rules.pro`) keeps `RecorderService` and `AudioRecorderJob` from being renamed by minification, because Shizuku finds them by FQCN via reflection.
- **`:app`**: a regular Android application module: UI + foreground service + transcription + storage.

This isolation lets us:
1. Run aggressive R8 minification on `:app` code (UI, transcription, storage) without touching load-bearing classes in `:userservice`.
2. Change the `:aidl` contract atomically, updating both sides with a single `userServiceVersion` bump.
3. Focus security audits of critical code on ~6 files in `:userservice` instead of the whole app.

## Why Shizuku, not root / accessibility / a system app

| Approach | Why not |
|---|---|
| **Magisk root + system app** | Breaks Verified Boot. Play Integrity fails, so banking apps break. |
| **Magisk + LSPosed hooks** | Same. Plus tail risk: LSPosed modules break on Android updates. |
| **AccessibilityService for core recording** | Forbidden by Play Store policy since 2022. Bad faith. |
| **InCallService** | Available only to the default dialer app. The user would have to switch Phone apps, a UX killer. |
| **VOICE_RECOGNITION + post-processing** | On Pixel Tensor, most calls are uplink-only, downlink dropped. On Samsung, gain mismatch. |
| **`pm grant CAPTURE_AUDIO_OUTPUT`** | The permission's protection level is `signature\|privileged\|role`. `pm grant` can't grant it. |
| **Shizuku** | The user opts in via Wireless Debugging, no USB needed. Provides "privileged execution as needed" without a permanently elevated state. |

## Recording strategies (why a fallback ladder)

We don't rely on a single strategy because vendor HALs behave differently with shell UID + telephony sources. `RecorderController` tries in order:

1. `VOICE_UPLINK` + `VOICE_DOWNLINK` in parallel: ideal, two mono tracks for independent balance in the player.
2. `MIC` + `VOICE_DOWNLINK`: Samsung-friendly. The modem often blocks UPLINK; MIC uplink via the speakerphone path gets around it.
3. `VOICE_CALL` stereo: L=uplink, R=downlink, if the HAL separates them.
4. `VOICE_CALL` mono: mix-down from the HAL.
5. `MIC` only: last resort, through the loudspeaker.

Each attempt goes through **live-audibility verification**: a 5-second window of RMS metering on both tracks against an **adaptive noise floor** (`AudioLevelMeter.calibratedFloor`, the median of the first ~500 ms of samples) + `AUDIBLE_DELTA = 0.008` (~+6 dB). The threshold is learned per stream instead of being a fixed constant, so it works on both Pixel (mic drift ≈ -50 dBFS) and Samsung (NS chip active). If it's silent, the strategy has "failed" and we move to the next one. "3 strikes" before blacklisting, because the Samsung modem sometimes doesn't open the path right away.

The successful strategy is cached per `Build.FINGERPRINT`, so the next call starts with it directly.

## FGS architecture nuance

The `CallMonitorService` foreground service has **`type=specialUse`**, not `type=microphone`. Why:

- The real `AudioRecord` lives in the Shizuku UserService (a separate process, UID 2000).
- Our FGS doesn't open the mic itself; it coordinates lifecycle, notification, encoding/storage.
- Type=microphone would trigger Android's mic-attribution enforcement against a process that doesn't open the mic, which is architecturally wrong.
- Type=specialUse isn't subject to the Android 14+ "FGS-from-background" restrictions.

The full `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` rationale is declared in the manifest: Play Store-ready disclosure (even though we're not on Play).

To start the FGS from the background (from `CallStateReceiver` while the phone is in Doze), we use an invisible 1×1 px overlay via `SYSTEM_ALERT_WINDOW`, a standard Android exemption: apps that can draw overlays are allowed to start an FGS from the background.

## Daemon lifecycle (Shizuku UserService with `daemon=true`)

The UserService is spawned once and **keeps running after our `:app` process dies** or the user swipes cally from recents. Consequences:

- ✅ Fast recording start on the next call (zero spawn overhead).
- ✅ Stays bound to the AudioFlinger session, no re-init needed.
- ⚠️ The daemon is a security surface. In theory any Shizuku-permitted app can binder-transact with our Stub. Hence `verifyCaller()` on every AIDL method: a `Binder.getCallingUid()` check + SHA-256 release-cert pin.
- ⚠️ On APK upgrade, the daemon compares `BuildConfig.VERSION_CODE_USERSERVICE` against its in-memory copy and respawns on mismatch. That's why `userServiceVersion` is bumped on EVERY AIDL/pump/verify change (otherwise the old daemon silently breaks after an upgrade).

## Storage layout

```
/storage/emulated/0/Android/data/dev.lyo.callrec/files/
├── recordings/
│   ├── 2026-04-15T14-22-31_+380501234567_uplink.m4a
│   ├── 2026-04-15T14-22-31_+380501234567_downlink.m4a
│   └── ...
└── transcripts/
    └── 2026-04-15T14-22-31_+380501234567.json   (if requested)

cache/
└── export/
    └── <uuid>_stereo.m4a   (temporary stereo-mix files for Share)
```

Metadata (contact name, duration, strategy success) lives in the Room DB in app-private storage (`/data/data/dev.lyo.callrec/databases/`).

## Further reading

- [`PRIVACY.md`](../PRIVACY.md): the exact data-handling perimeter.
- [`docs/threat-model.md`](threat-model.md): what we protect against, and what we don't.
- [`docs/device-matrix.md`](device-matrix.md): real results on specific devices.
- README → "How it works": a short summary of the bypass.
- [`SECURITY.md`](../SECURITY.md): how to report security vulnerabilities.
