# Architecture

How cally is put together. For a short summary see [README → How it works](../README.md#how-it-works).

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
                               │ AIDL (Binder)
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
│   └──────────────────┘    │ as com.android.shell            │   │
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

## Modules

- `:aidl` holds only the `IRecorderService` contract, so `:app` (caller) and `:userservice` (callee) share it without depending on each other.
- `:userservice` runs inside the Shizuku-spawned `app_process` as UID 2000. Shizuku loads `RecorderService` by class name, so `consumer-rules.pro` keeps it and `AudioRecorderJob` from being renamed by R8.
- `:app` is everything else: UI, foreground service, encoding, storage, transcription.

The split lets R8 minify `:app` freely and keeps the security-critical code to a few files.

## Why Shizuku

| Alternative | Problem |
|---|---|
| Root (Magisk, LSPosed) | Breaks Verified Boot and Play Integrity; hooks break on updates |
| AccessibilityService | Not meant for this, and against Play policy |
| InCallService | Only for the default dialer app |
| `VOICE_RECOGNITION` | Usually uplink only on Pixel; unbalanced on Samsung |
| `pm grant CAPTURE_AUDIO_OUTPUT` | `signature\|privileged\|role`; can't be granted |

Shizuku needs only Wireless debugging and gives privileged execution without rooting.

## Fallback ladder

Vendor HALs treat shell-UID telephony capture differently, so `RecorderController` tries, in order:

1. `VOICE_UPLINK` + `VOICE_DOWNLINK`: two clean tracks.
2. `MIC` + `VOICE_DOWNLINK`: for modems that block uplink (common on Samsung).
3. `VOICE_CALL` stereo, if the HAL puts uplink and downlink on separate channels.
4. `VOICE_CALL` mono.
5. `MIC` only.

Each attempt must produce audible sound within 5 seconds. The threshold is per stream: a noise floor taken as the median RMS of the first 500 ms, plus a fixed delta (`AudioLevelMeter`). A strategy is blacklisted after 3 silent attempts, since some modems open the path late. The working strategy is cached per `Build.FINGERPRINT`, so an OS update resets it.

## Foreground service

`CallMonitorService` uses `type=specialUse`, not `microphone`: the microphone is opened by the Shizuku process, not this one. Android 14+ restricts starting it from the background, so `CallStateReceiver` briefly shows an invisible 1×1 overlay (`SYSTEM_ALERT_WINDOW`), which grants the exemption.

## Daemon lifecycle

The UserService runs with `daemon=true` and survives the app process, so the next recording starts without a spawn. Because any Shizuku-enabled app could try to call it, every AIDL method runs `verifyCaller()`: the calling UID plus a SHA-256 pin of the release certificate. After an upgrade a version mismatch with `BuildConfig.VERSION_CODE_USERSERVICE` makes it respawn, which is why contract and pump changes bump `userServiceVersion` ([RELEASING.md](../RELEASING.md#version-bumps)).

## Storage

```
Android/data/dev.lyo.callrec/files/recordings/   (default, or a folder picked in Settings)
├── 2026-04-15_14-22-31__<callId>__uplink.m4a
└── 2026-04-15_14-22-31__<callId>__downlink.m4a

cache/export/<callId>-stereo.wav   stereo mix for sharing
cache/stt/<callId>-stt.wav         mono mix for transcription
```

Single-source strategies and voice memos write one file. A picked folder goes through the Storage Access Framework; if it's gone or can't do seekable writes, recording falls back to the default folder. Metadata and transcripts live in the Room database.

See also: [PRIVACY.md](../PRIVACY.md), [threat-model.md](threat-model.md), [device-matrix.md](device-matrix.md).
