# cally

Call recorder for stock **Pixel 6+** and other modern Android phones. **No root, no unlocked bootloader** — it runs through [Shizuku](https://github.com/thedjchi/Shizuku/releases).

<p align="center">
  <img src="docs/screenshots/01-home.jpg" width="180" alt="Call list">
  <img src="docs/screenshots/02-playback.jpg" width="180" alt="Playback">
  <img src="docs/screenshots/03-transcript.jpg" width="180" alt="Transcript">
  <img src="docs/screenshots/04-settings.jpg" width="180" alt="Settings">
</p>

## Why

Since Android 10, ordinary apps can't open the `VOICE_CALL` / `VOICE_UPLINK` / `VOICE_DOWNLINK` audio sources, so third-party recorders only hear your side of the call. Pixel's built-in recorder is region-locked, and the remaining workarounds need root or record a lopsided mono mix from the mic.

cally records both sides as separate, clean tracks on an unmodified phone.

## Features

- Automatic recording of SIM calls (VoIP calls are skipped — their audio never reaches the modem)
- Two tracks per call (you / other party), AAC in M4A or WAV
- Manual voice-memo mode
- Playback with waveform, seek, MediaSession and Bluetooth media keys
- Stereo export for sharing
- Optional cloud transcription with speaker separation — bring your own key for any OpenAI-compatible endpoint, including a self-hosted one
- Material 3 Expressive UI, English and Ukrainian

## Install

1. Install Shizuku. Recommended: [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku/releases) 13.7.0 — stable, adds auto-restart and persistent ADB pairing, supports Android 17. Its maintenance is paused, so if you want an actively developed build, [Shizuku+](https://github.com/thejaustin/ShizukuPlus/releases) is built on top of it. Any Shizuku build works, including the [original](https://github.com/RikkaApps/Shizuku/releases).
2. Start it via **Wireless debugging**: Developer options → Wireless debugging → on, then *Pair via Wireless debugging* in Shizuku.
3. Install the cally APK from [Releases](https://github.com/LyoSU/cally/releases) and grant the Shizuku permission on first launch.
4. Make a test call.

Recordings live in the app's private storage (`Android/data/dev.lyo.callrec/files/recordings/`) unless you pick another folder in Settings.

## How it works

Shizuku launches cally's recorder inside a shell-UID process (UID 2000). There, `AudioRecord` is built with a context attributed to the real `com.android.shell` package, which owns the permissions AudioFlinger checks for telephony sources. The call audio is streamed back to the app over a pipe and encoded there.

Since capture behaviour varies by vendor, a fallback ladder tries five strategies — dual uplink/downlink, mic + downlink, stereo `VOICE_CALL`, mono `VOICE_CALL`, mic only — and checks each one for real audio against an adaptive noise floor. The working strategy is cached per device build.

The privileged service checks every caller's UID and release signing certificate, so other Shizuku-enabled apps can't use it.

The first layers of the attribution technique come from [scrcpy](https://github.com/Genymobile/scrcpy/blob/master/server/src/main/java/com/genymobile/scrcpy/Workarounds.java) (yume-chan, 2023), where it's used for audio mirroring. cally applies it to telephony sources. Full write-up: [`docs/architecture.md`](docs/architecture.md).

## Privacy

- No analytics, crash reporting or third-party SDKs. Nothing phones home.
- The network is used only for transcription, and only after you enter an API key and endpoint yourself.
- Recordings are excluded from adb backup and cloud restore.

Details: [`PRIVACY.md`](PRIVACY.md), [`docs/threat-model.md`](docs/threat-model.md).

## Legal

Call-recording law differs by country. Some places allow it with one party's consent; others (e.g. California, Germany, much of the EU) require everyone on the call to agree, and GDPR may apply on top. cally can't play a beep to the other side, so telling them is up to you. **Check your local law before recording.**

## Build

Requires JDK 21 (auto-provisioned) and Android SDK 37.

```bash
./gradlew :app:assembleDebug     # debug APK
./gradlew test                   # unit tests
./gradlew :app:lintDebug         # lint
```

Release builds need `keystore.properties` and the `callrec.signingSha256` Gradle property (the release-cert pin checked by the privileged service). See [`RELEASING.md`](RELEASING.md).

Modules: `:app` (UI, service, encoder, transcription), `:userservice` (privileged recorder running under Shizuku), `:aidl` (Binder contract).

## Contributing

Device reports help most: install it, make a test call, and open a *device coverage* issue. See [`CONTRIBUTING.md`](CONTRIBUTING.md) and [`docs/device-matrix.md`](docs/device-matrix.md). Report security issues privately — see [`SECURITY.md`](SECURITY.md).

## License

[GPL-3.0-or-later](LICENSE). Architecturally related to [BCR](https://github.com/chenxiaolong/BCR) by chenxiaolong.
