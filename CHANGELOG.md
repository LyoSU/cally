# Changelog

All notable changes are listed here. Format: [Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versioning: [SemVer](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [0.7.0-beta.2] — 2026-12-24

### Added
- Messenger calls on Android 12 and 13 (Settings → Messenger calls, off by default), microphone only: turn on the speaker to record the other person too (#27).

### Changed
- When a phone refuses to record both sides of a messenger call, cally records the microphone instead of nothing (#27).
- The log (`adb logcat -s Callrec`) shows which device carries the call and what each track is connected to, to track down one-sided recordings with Bluetooth headsets (#55).

### Fixed
- A track that broke off mid-call, for example while switching to a headset, stayed lost until the end. It is now reopened, and the gap is filled with silence so both sides stay in sync.
- Messenger calls on Android 14+: recording could mute your microphone for the other person, or miss your side.

## [0.7.0-beta.1] — 2026-12-15

### Added
- Call summary: new transcripts open with a short summary of the call and a to-do list of what was promised.
- Delete calls shorter than 5, 15 or 30 seconds automatically (Settings, off by default).

### Changed
- Search also looks through notes and transcripts.

### Fixed
- The player kept the old title after a recording was transcribed again.

## [0.6.0] — 2026-12-15

First stable 0.6.0. Everything from 0.6.0-beta.1 to beta.4, plus:

### Added
- Record rules: auto-record all calls, only unknown numbers or only contacts, plus a "Never record" list. Add numbers from contacts in Settings or from a call's player. Incoming calls on the list aren't recorded at all; outgoing ones are deleted right after the call, since their number is only known then.

### Fixed
- Transcripts showed "null" next to the time when the model left a field empty.

## [0.6.0-beta.4] — 2026-12-15

### Added
- "Test connection" in transcription settings sends one tiny real request with your address, key and model, and says whether it went through.
- 18 more languages: Arabic, Chinese (Simplified and Traditional), Czech, Dutch, French, German, Hindi, Indonesian, Italian, Japanese, Korean, Polish, Portuguese (Brazil), Romanian, Spanish, Turkish and Vietnamese.

### Changed
- Recordings are grouped by day in rounded blocks. Voice memos get a mic badge, unknown numbers a phone badge, and the time and length sit under the name.
- The player shows the recording's name instead of an ID, a clearer waveform and a big "Transcribe" button.
- Auto-cleanup is set with a slider instead of a wall of buttons.
- Settings text fields are filled and borderless, with icons and a button to show the API key.

### Fixed
- The app could crash at launch with Shizuku Next when it was asked about the permission before it had finished connecting.
- Opening the app right after Shizuku connected could briefly show setup again.
- A recording with no speech showed raw JSON after transcription; it now says there is no speech.

## [0.6.0-beta.3] — 2026-12-15

> **Warning:** can crash at launch with Shizuku Next; use 0.6.0-beta.4.

### Added
- Model picker for transcription: lists the audio models your server offers, Google's first, with prices and search.
- Live timer while recording.

### Changed
- New look: the list scrolls under a frosted header, and a big record button sits under your thumb.
- Setup shows one step at a time and moves on by itself when everything is ready.
- Settings: lighter cards, tap anywhere on a row to flip a switch.
- Setup now points to Shizuku Next, the maintained Shizuku build that restarts itself.

### Fixed
- Opening the app no longer flashes the setup screen while Shizuku is still connecting.
- Setup no longer gets stuck on the Shizuku access step when a recorder from an older version is still running (#54).
- Recording didn't start at all in 0.6.0-beta.1 and beta.2: the app treated its own recorder as outdated and kept restarting it, leaving extra recorder processes behind.

## [0.6.0-beta.2] — 2026-12-14

> **Warning:** critical defect: recording never starts; use 0.6.0-beta.3.

### Added
- Messenger calls on Android 14+ (Settings → Messenger calls, off by default). Both sides are recorded when the phone allows it, otherwise just the other person (#27).

### Changed
- If Shizuku stops mid-call (for example when the phone is plugged into a computer), the recording so far is saved and a new one starts as soon as Shizuku is back. The "Shizuku stopped" notification now opens Shizuku.
- Simpler settings and setup: fewer explanations, recording method is one row.

### Removed
- The sample-rate and "Record ringing" settings. "Record ringing" did nothing and the sample rate reset on restart; recording is always 16 kHz.

## [0.6.0-beta.1] — 2026-12-14

> **Warning:** critical defect: recording never starts; use 0.6.0-beta.3.

### Added
- English UI, now the default language. Ukrainian stays available and is picked automatically on Ukrainian devices (#44, thanks @Claydoesnotplay).
- Choose where recordings are saved (Settings → Recordings folder), with an optional one-time move of existing recordings. Folders that can't be written to properly, such as some cloud folders, fall back to the app's own folder (#12, #32, thanks @elphamale).
- When a recording fails, the notification and the home screen say why, in plain words.

### Changed
- Recording starts once the call is answered. Before, a slowly answered call was probed while still ringing, which could lock the phone into mic-only recording.
- A method that records silence is only blacklisted when another method in the same call proves the call audio was live, and old blacklist entries expire after 20 good calls or 30 days.
- A quiet track is kept instead of deleted.
- Transcript titles follow the app language.
- Shorter, plainer text across the app.
- Toolchain: AGP 9.5.1, Gradle 9.8.2, Kotlin 2.4.21, KSP 2.3.13, compileSdk 37, Compose BOM 2026.09.00, Room 2.8.5. `targetSdk` stays at 36.

### Fixed
- A call that ended while recording was starting could leave the recorder stuck until the app was restarted.
- A full disk or an encoder error crashed the app mid-call and lost both tracks.
- The recorder didn't recover after Shizuku or its service died, or after an app update.
- After Android restarted the service, it could start a recording with no call.
- Play/pause in the playback notification crashed the app.
- The first recording after a cold start ignored the chosen folder and format.
- Two recordings could get the same ID, and the newer one overwrote the older one's notes and transcript.
- Sharing or transcribing a long call could run out of memory; mixes made at a non-default sample rate played at the wrong speed.
- Transcription broke on some provider error responses and on JSON wrapped in text.
- Onboarding couldn't be finished on Android 12.
- Swiping a recording away sometimes didn't delete it.
- Typing in the transcription settings could drop characters.
- The caller's number was taken from the wrong call-log entry during call waiting.

## [0.5.1] — 2026-08-15

### Changed
- **Compose BOM 2025.04.00 → 2026.06.01** ([#21](https://github.com/LyoSU/cally/pull/21)). `material3` stays pinned to `1.5.0-alpha14` separately from the BOM: even 2026.06.01 caps it at 1.4.0, where the Expressive surface is still `internal`. The other androidx bumps ([#17](https://github.com/LyoSU/cally/pull/17)) didn't make it: `core-ktx` 1.19.0 and `lifecycle` 2.11.0 require `compileSdk 37` and AGP 9.1+, so they are tied to the toolchain upgrade.
- **UI strings are resolved through `stringResource` instead of `LocalContext.getString`.** The new BOM brought the `NonObservableLocale` and `LocalContextGetResourceValueCall` lint rules, which exposed a real defect: reading a resource through `LocalContext` isn't tracked by composition, so after changing the app language (Android 13+ per-app language) snackbars and dialogs stayed in the previous language until restart. The manual `String.format(Locale.getDefault(), …)` is gone too: `stringResource(id, args)` formats with the correct locale itself.
- **Auto-recording reacts only to real SIM calls.** `ACTION_PHONE_STATE_CHANGED` isn't broadcast only by telephony: Telecom does the same for calls through a self-managed `ConnectionService`, so Discord, WhatsApp, Telegram and Signal triggered `CallStateReceiver` just like a regular call. This was worse than a stray file: the ladder tried `VOICE_CALL`/`VOICE_UPLINK`/`VOICE_DOWNLINK`, modem-path sources that are silent by design during a VoIP call, and wrote those strategies into the device capability cache as `knownSilent`, breaking the next real call. Start is now also checked against per-SIM telephony state (`CellularCall`), which knows nothing about self-managed calls. VoIP and anything else can be recorded manually via voice-memo mode.

### Fixed
- **The "cally: permission needed" notification no longer appears after every call** ([#13](https://github.com/LyoSU/cally/issues/13), fix by [@elphamale](https://github.com/elphamale) in [#26](https://github.com/LyoSU/cally/pull/26)). `CallMonitorService.onDestroy` unbinds our `ServiceConnection` at the end of every call, and `ShizukuClient.unbind()` derived `DaemonHealth.NoPermission` from that, simply because Shizuku's own binder was still alive. The permission was never actually revoked. `unbind()` now re-reads `checkSelfPermission()` and settles on a new `DaemonHealth.Idle` state, meaning "Shizuku is healthy, we're just not bound".
- **The main screen, onboarding and `SetupChecks` no longer show "Shizuku unavailable" between calls.** All three checked `!is DaemonHealth.Bound`, treating any other state as a fault. The checks moved to `DaemonHealth.isFault`, a single source of truth for "is there anything to show the user". This was also visible in `SetupStatus.probe()`: `refresh()` binds asynchronously, so a read right after it saw `Idle` and reported a broken setup.

## [0.5.0] — 2026-05-01

### Changed
- **The STT mix is now RMS-normalized mono** (`AudioMixer.mixNormalizedMonoForStt`). Previously we sent soft-panned stereo, counting on channel-based diarization, but the official Gemini docs ([ai.google.dev/gemini-api/docs/audio](https://ai.google.dev/gemini-api/docs/audio)) state that multi-channel audio is automatically combined into a single channel: panning is ignored, and stereo also introduces ±10% timestamp drift. The real reason the model heard only the user: uplink (mic-direct) is ~12 dB louder than downlink (post-codec) in the sum. Each side is now scaled to ~−18 dBFS RMS before summing, so both speakers are present at comparable loudness in the mono mix. The prompt was updated: the left/right channel instruction (false for the model) is gone, and diarization by voice characteristics is emphasized. The soft-pan stereo mix stays for sharing/playback, where it does its job for human ears.

### Fixed
- **Call transcription no longer attributes the whole conversation to "Me"**, a consequence of the change above. Symptom: on dual-stream recordings `Transcriber` returned segments only with `speaker_id="ME"`; the other party's voice was either ignored or merged into the user's lines.

## [0.4.1] — 2026-04-28

### Changed
- Removed a duplicated KDoc block above `RecorderController.stop()`.

### Fixed
- **`RecorderController.tryDual` / `trySingle`**: the inner `catch (DeadObjectException)` was narrower than the outer `catch (RemoteException)` in `openStrategy`, so every other `RemoteException` subclass (TransactionTooLargeException etc.) was swallowed by the following `catch (Throwable) { 0 }` and classified as `InitFailure`, poisoning the capability cache. We now catch the whole `RemoteException` hierarchy, and dead-object takes the same path, yielding a correct `Transient` without cache poisoning.
- **`DaemonHealth.NotInstalled` is now actually reachable.** `ShizukuClient.recompute()` additionally tries `PackageManager.getPackageInfo("moe.shizuku.privileged.api", 0)` to tell "not installed" apart from "installed but not running". Previously both ended up as `NotRunning`, so the "cally: Shizuku not installed" notification and the matching onboarding StepCard were dead code.
- **Onboarding step indices.** On Android 13+ POST_NOTIFICATIONS and "System permissions" both had `index = 4`, so users saw "1, 2, 3, 4, 4, 5, 6". Replaced with a counter `var stepIdx = 4; index = stepIdx++`, giving a consistent 4/5/6/7 on Tiramisu+ and 4/5/6 on older versions.
- **`AudioLevelMeter` warmup is now 500 ms of real audio.** Calibration used to last 50 `update()` calls, which with 8 KB pump chunks meant ~25 seconds. The Pixel ringback (~1 s) ended up in the median, inflating calibratedFloor, so real conversation registered as silence and the strategy needlessly degraded down the ladder. The gate is now `totalFrames >= sampleRate / 2`, a guaranteed 500 ms regardless of buffer size.

### Security
- **`SeedDataActivity` (debug-only) now checks the caller.** Previously `exported=true` with no runtime guard let any app on a device with a debug install wipe the recordings DB with a plain Intent. Added a check `Activity.referrer.host == "com.android.shell" || == packageName`: `am start` from ADB passes, other on-device calls are blocked with an "untrusted caller blocked" Toast. We tried `exported=false` first, but Samsung One UI 16 refuses shell starts of non-exported activities even on debuggable builds.
- **`CompletedRecordingNotification.visibility = VISIBILITY_PRIVATE`.** It used to be `VISIBILITY_PUBLIC`, and the lockscreen showed the full contact name ("Call recorded: Source — Kharkiv · 3:42"). A real OPSEC problem for T2 (journalist). The active recording notification stays `PUBLIC` per the threat-model decision "we don't hide the fact of recording".

## [0.4.0] — 2026-04-28

### Added
- **Voice-memo mode for manual recording.** `RecorderController.start(callId, voiceMemo = true)` skips the whole dual/voicecall fallback ladder and opens `Strategy.SingleMic` right away. Without a call audio path the other strategies would degrade to MIC anyway, but only after 5 seconds of silence and with a misleading "downlink silent" banner. Sessions are marked in the DB as `mode = "VoiceMemo"`; the CallLog post-mortem is skipped so a random contact isn't attached to a dictaphone recording.
- **Multi-speaker diarization + smart title in transcription.** The `Transcriber` prompt now asks the model to return `speakers: [{id, label}]` instead of fixed me/them, plus a `title` field (a short description up to 60 characters). The `TranscriptCodec` parser handles the new schema with backward compatibility for legacy records (the old `speaker: "me"|"them"` is translated into synthetic speakers). In the recordings list, voice memos finally get a meaningful name (e.g. "Shopping list and weekend plans") instead of a date once the user transcribes them.
- **Telegram-style chat layout for transcripts.** `TranscriptView` renders like a messenger: the primary speaker (id=ME or the first in the list) on the right in a `primaryContainer` bubble, others on the left in neutral `surfaceContainerHigh`, with an initial avatar (only on the first line of a group) and an asymmetric `RoundedCornerShape` for the bubble silhouette. Time and tone sit in the bubble's bottom-right corner.
- **Curated 8-color speaker palette, on avatars only.** Each distinct voice gets its own hue (azure / amber / teal / rose / indigo / olive / terracotta / cyan) with separate variants for light and dark themes. Color lives only on the initial avatar and the header label above a group's first line; bubbles stay neutral (Telegram pattern: "painted avatar, grey cloud"). The palette is local to `PlaybackScreen.chatAccents()` because M3 `colorScheme` offers only ~3 container roles, not enough for categorical colors in meetings with 4+ speakers.

### Changed
- **The stop button now lives in the status banner.** It used to sit in a bottom-right floating toolbar, poorly connected to the recording status in the top banner. A `FilledIconButton` with a Stop icon now sits on the right of the banner itself, next to "Recording on". The FAB is gone (no duplication).
- **The recordings list and live meter hide the second track for voice memos.** `Levels.voiceMemo: Boolean` flows from `RecorderController` to the UI; `StatusBanner` renders only the uplink meter, and RecordingRow shows "Voice recording · Apr 28, 15:42" instead of a dash.
- **Transcripts render flush, without a wrapping Card.** `TranscriptionSection` used to be wrapped in a `surfaceContainerLow` Card, which ate ~32 dp of padding and doubled the visual hierarchy (Card inside Card). Chat bubbles now sit directly on the playback screen surface, like a Telegram message feed.

### Fixed
- Recordings without a contact no longer show "—" as the name: voice memos correctly show "Voice recording" + date/time, or the AI title if the recording has been transcribed.

## [0.3.0] — 2026-04-28

### Added
- **Bypass-health AIDL signal.** `WrappedShellContext` now tracks coverage of the reflection patches (sCurrentActivityThread / mSystemThread / mInitialApplication / mBoundApplication) as a `BypassHealth` enum (Failed / Degraded / Full), exposed through the new AIDL method `getBypassHealth() = 4`. The calibration ladder in `RecorderController` no longer poisons the `Capabilities` cache with strategy failures when the real cause is bypass degradation.
- **`DaemonHealth` sealed state machine.** Replaces the legacy `ShizukuState` enum plus the separate `service: StateFlow<IRecorderService?>`. Six states: `NotInstalled / NotRunning / NoPermission / Stale / Bound(service) / Unhealthy(reason)`. A single source of truth for every UI and service consumer of Shizuku/UserService state.
- **System notification for daemon health.** A new notification on the `callrec.status` channel appears when `DaemonHealth != Bound` and disappears automatically on recovery. Tapping it opens the setup screen with a state-aware deep-link action (`EXTRA_FROM_HEALTH_NOTIF`). VISIBILITY_PRIVATE for privacy.
- **Adaptive noise floor in `AudioLevelMeter`.** `calibratedFloor` is learned as the RMS median of the first ~500 ms of samples; `isAudible` returns `lastRms > calibratedFloor + AUDIBLE_DELTA (0.008f)`. Replaces the fixed `AUDIBLE_THRESHOLD = 0.005` with an adaptive per-stream threshold.
- **`OpenResult` sealed type for failure classification** in `RecorderController.openStrategy`: `Success(outcome) / InitFailure(reason) / Transient(reason)`. Transient failures (DeadObjectException / RemoteException / SecurityException) bail out without mutating the cache.
- **POST_NOTIFICATIONS opt-in step** in onboarding (Android 13+), so daemon health notifications actually reach the user.
- **Onboarding tip card** recommending the community Shizuku build with an auto-restart watchdog (`thedjchi/Shizuku`).
- **Debug-only `DaemonHealthDebugActivity`** for triaging device-matrix issues: shows BypassHealth, DaemonHealth and the Capabilities cache. Not included in release (`app/src/debug/`).
- **One-shot health verification on `Lifecycle.State.RESUMED`** via `ProcessLifecycleOwner`: detects a zombie daemon when the user opens the app. Zero idle polling (the remaining cases are event-driven).

### Changed
- `CallMonitorService.kickoff()` now waits on `health.filterIsInstance<DaemonHealth.Bound>().first().service` instead of separate `bind()` + `service.filterNotNull()`: a single composite signal that covers "bound + version match + permission OK".
- `recordingStarted` is now reset in a `try/finally` block in `kickoff()` on any error (closes a race where a STICKY restart saw `recordingStarted=true` after a failed kickoff).
- `OverlayTrick.briefly()` now strictly asserts the `canShow=true` precondition; the check moved up into `CallStateReceiver`, which posts a user-visible notification if the overlay permission is missing.
- `RecorderController` calibration writes are now gated on `mutateCache: Boolean = (bypassHealth == Full)`, so a Degraded bypass doesn't poison the cache.
- `MainActivity` has `launchMode="singleTop"`, and `onNewIntent` handles `EXTRA_FROM_HEALTH_NOTIF` by triggering a health re-check.

### Removed
- AIDL method `probeSource = 20` (never called from the app, dead surface). Transaction code 20 is reserved with a comment.
- AIDL method `grantPermission = 30` (never called from the app, dead surface). Transaction code 30 is reserved with a comment.
- `ALLOWED_GRANT_PERMS` companion field in `RecorderService`.
- `READ_LOGS` permission from the manifest (only `grantPermission` used it; both removed).
- `ShizukuState` enum file (replaced by `DaemonHealth`).
- Silent no-op branch in `OverlayTrick.briefly` (now strict).
- `bailedOnDeadDaemon: Boolean` flag in `RecorderController` (replaced by `OpenResult.Transient` semantics).

## [0.2.0] — 2026-04-28

### Added
- First-run legal disclaimer (ModalBottomSheet) with a 3-tier jurisdiction taxonomy: (1) one-party consent: no notice needed, (2) all-party + implied consent: a warning is enough, (3) explicit consent required (DE/AT/BE). Each tier expands on tap to show legal references (§ 201 StGB, 18 U.S.C. § 2511, CA Penal Code § 632, etc.). An always-visible tech block explains why a beep notice over uplink isn't possible.
- Settings → About → "Legal notice" reopens the same sheet read-only.
- Versioned DataStore flag `disclaimer_accepted_v1` to re-prompt after substantial text changes in the future.
- The WAV encoder rewrites the RIFF header every ~1 MB, so a hard-killed recording stays playable.
- A DB↔FS reconciliation pass flags recordings whose audio file was deleted outside the app.
- The cloud STT API key is encrypted at rest with Android Keystore-backed AES/GCM.

### Changed
- README: the "Users outside Ukraine" section was rewritten into the 3-tier structure (no notice / a warning is enough / explicit consent) with a summary matrix of what each tier allows.
- Phone numbers and contact names no longer appear in release logcat at INFO level (DEBUG only).
- The AAC encoder retries the EOS input slot up to 5 times on close, so the MP4 container's moov atom is always written.
- Recorder pump joins extended to 5 s; if the pump is still blocked, the pipe FD is force-closed.
- The strategy ladder now terminates honestly when the Shizuku daemon binder dies mid-attempt, instead of reporting "all silent".

### Fixed
- Release builds now enforce the verifyCaller signing-cert pin (signingSha256 used to be empty).
- Cleanup queries skip recordings still in progress (ended_at IS NULL).
- WRITE_SECURE_SETTINGS removed from the UserService grant allow-list; nothing in v0.2.0 uses it.
- The strategy ladder no longer puts a working strategy into `knownFailedInit` when the Shizuku daemon binder dies mid-attempt, so the cached choice stays valid.

### UserService
- `userServiceVersion` 10 → 11. AudioRecorderJob.stop() now force-closes the pipe FD on join timeout, and RecorderService dropped `WRITE_SECURE_SETTINGS` from the allow-list. A daemon with `daemon=true` respawns automatically after the APK update via the version mismatch in `ShizukuClient.onServiceConnected`.

### Planned
- SAF integration (`OpenDocumentTree` + MediaStore mirror)
- English locale (`values-en/strings.xml`)
- Encrypted vault (AES-GCM, PIN/biometric)
- GitHub Actions CI (lint + test + assembleDebug)
- Material 3 ButtonGroup overload migration (5 callsites, `overflowIndicator` parameter)

## [0.1.0] — 2026-04-27

First public release. MVP scaffold.

### Added
- AIDL bridge `:aidl/IRecorderService` between the app process and the Shizuku UserService.
- Shizuku UserService with `daemon=true`: the process survives the app being swiped from recents.
- Privileged recorder in the shell process (UID 2000) via `WrappedShellContext` (impersonating `com.android.shell` to pass the AudioFlinger gate).
- 5-step fallback ladder with live-audibility verification, cached per `Build.FINGERPRINT`:
  1. `VOICE_UPLINK` + `VOICE_DOWNLINK` (dual parallel)
  2. `MIC` + `VOICE_DOWNLINK` (Samsung-friendly)
  3. `VOICE_CALL` stereo (L=uplink/R=downlink)
  4. `VOICE_CALL` mono
  5. `MIC` only (last resort)
- AAC-in-MP4 encoder by default (`MediaCodec` + `MediaMuxer`), WAV optional.
- Foreground service `type=specialUse` + invisible 1×1 overlay for the FGS-from-background bypass on Android 14+.
- Material 3 Expressive UI (theme, motion, shape morphing, wavy LoadingIndicator, FloatingToolbar).
- 4 screens: Onboarding, Primary (recordings list), Playback, Settings.
- Auto-start recording on `OFFHOOK` via `CallStateReceiver`.
- Contact and call log resolution for recording metadata.
- Mix-to-stereo export with custom balance (for the player's share dialog).
- Waveform view (peak-amplitude reducer + Canvas, tap and drag to seek).
- Transcription via a user-configured OpenAI-compatible endpoint (default OpenRouter + Gemini Flash); opt-in, disabled without an API key.
- Tap any transcript bubble to seek and play that segment.
- MediaSession + MediaStyle notification with transport buttons and BT headset media keys.
- Notification about the saved recording after every call.
- `verifyCaller()` on EVERY AIDL call: UID + SHA-256 release-cert pin.
- Per-app language config (Android 13+), currently uk-UA only.

### Security
- `cleartextTrafficPermitted=false` in `network_security_config.xml`.
- `data_extraction_rules.xml` + `backup_rules.xml` block adb backup and cloud restore.
- Hidden API exemptions scoped to 5 framework prefixes (defence in depth, not `""`).
- No Firebase / Crashlytics / Sentry / analytics.

### Known limitations
- uk-UA locale only.
- VoIP (WhatsApp/Telegram/Viber/Signal) is fundamentally unsupported: the telephony audio path isn't involved.
- A Bluetooth headset during a call may break recording on some HALs.
- Samsung One UI 5.1+ needs a fallback to MIC-only strategies: VOICE_* from the shell UID returns silence.

[Unreleased]: https://github.com/LyoSU/cally/compare/v0.7.0-beta.2...HEAD
[0.7.0-beta.2]: https://github.com/LyoSU/cally/compare/v0.7.0-beta.1...v0.7.0-beta.2
[0.7.0-beta.1]: https://github.com/LyoSU/cally/compare/v0.6.0...v0.7.0-beta.1
[0.6.0]: https://github.com/LyoSU/cally/compare/v0.6.0-beta.4...v0.6.0
[0.6.0-beta.4]: https://github.com/LyoSU/cally/compare/v0.6.0-beta.3...v0.6.0-beta.4
[0.6.0-beta.3]: https://github.com/LyoSU/cally/compare/v0.6.0-beta.2...v0.6.0-beta.3
[0.6.0-beta.2]: https://github.com/LyoSU/cally/compare/v0.6.0-beta.1...v0.6.0-beta.2
[0.6.0-beta.1]: https://github.com/LyoSU/cally/compare/v0.5.1...v0.6.0-beta.1
[0.5.1]: https://github.com/LyoSU/cally/compare/v0.5.0...v0.5.1
[0.5.0]: https://github.com/LyoSU/cally/compare/v0.4.1...v0.5.0
[0.4.1]: https://github.com/LyoSU/cally/compare/v0.4.0...v0.4.1
[0.4.0]: https://github.com/LyoSU/cally/compare/v0.3.0...v0.4.0
[0.3.0]: https://github.com/LyoSU/cally/compare/v0.2.0...v0.3.0
[0.2.0]: https://github.com/LyoSU/cally/compare/v0.1.0...v0.2.0
[0.1.0]: https://github.com/LyoSU/cally/releases/tag/v0.1.0
