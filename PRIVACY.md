# Privacy Policy

**Last updated: 2026-04-27**

This document is the truth about how cally handles data. Not a legalese template; we tried to write it in plain language. If you find a mismatch between this document and the app's actual behavior, that's a bug: report it via [SECURITY.md](SECURITY.md).

## In short

- cally **sends no telemetry, analytics, crash reports or diagnostic data of any kind**.
- cally **doesn't use Firebase, Crashlytics, Sentry, Mixpanel, Amplitude, Google Analytics, the Facebook SDK** or any other third-party SDK.
- cally **has no account**: it doesn't register you anywhere, doesn't ask for an email or phone number, and doesn't "link" anything.
- Call recordings are **stored locally on your device**. cally itself never sends them anywhere.

## What data is processed

### On the device (inside the app sandbox)

- **Phone call audio**, while you have an active call. Stored in `Android/data/dev.lyo.callrec/files/recordings/`. AAC or WAV format.
- **Recording metadata**: number, name (from your Contacts), call time, duration, which AudioSource worked, success/failure. Stored in the app's Room database.
- **Transcripts**, if you enabled cloud transcription. A JSON structure with segments, speakers and tone. Stored alongside the recording metadata.
- **Settings**: recording format, sample rate, theme, STT API key (if entered), STT endpoint URL, STT model. Android DataStore Preferences.
- **Export cache**: when you tap Share, a stereo mix-down is created in `cacheDir/export/`. Android clears cacheDir automatically under storage pressure.

### Which system permissions cally requests and why

| Permission | Why |
|---|---|
| `RECORD_AUDIO` | API requirement for the AudioRecord constructor (actual recording happens in the Shizuku process). |
| `READ_PHONE_STATE` | Detect OFFHOOK / IDLE to start/stop recording automatically. |
| `READ_CALL_LOG`, `READ_CONTACTS` | Resolve the other party's name from the number for the UI. Contacts never leave the device. |
| `POST_NOTIFICATIONS` | Notification for an active recording (mandatory for an FGS) and for a saved recording. |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keep the recorder alive during a call. |
| `SYSTEM_ALERT_WINDOW` | A 1×1 px overlay for ~3 seconds, a workaround for the Android 14+ "FGS-from-background" restriction. Nothing is drawn over the screen. |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Without the exemption, Doze kills the FGS during long calls. |
| `INTERNET` | **Only** for optional cloud transcription. Until you enter an API key, zero network requests. |
| `moe.shizuku.manager.permission.API_V23` | Bind the UserService through Shizuku. |
| `BIND_ACCESSIBILITY_SERVICE` | AccessibilityService is an empty stub. Declared for the exemption on starting an FG service from the background. **We read no accessibility events.** |

## Cloud transcription (optional)

This is an **opt-in feature**, disabled by default. It's enabled when you:

1. Open Settings → Transcription.
2. Enter an API key.
3. Optionally choose another endpoint URL (default: OpenRouter) or model (default: Gemini 3.1 Flash).
4. Tap "Transcribe" on a specific recording in the player.

**What happens:**

- cally sends **the audio file of that specific recording** (as base64 in a chat-completions JSON payload with an `input_audio` content part) to the endpoint URL you configured.
- HTTPS only. `network_security_config.xml` forbids cleartext, even if you accidentally enter `http://`.
- Bearer token (your API key) in the Authorization header.
- The endpoint processes it and returns JSON with the transcript.
- cally stores the result locally, attached to the recording.

**Where the audio goes:** wherever your endpoint URL points. By default, `https://openrouter.ai/api/v1`. You can replace it with:

- Another cloud provider (OpenAI, Groq, Together AI, etc.)
- A self-hosted server (vLLM-Omni with Qwen2.5-Omni-7B, or vLLM with Gemma 4 multimodal; in that case the audio never leaves your network at all)

**What cally does **not** do with audio during cloud transcription:**

- Doesn't send a copy to the cally developers
- Doesn't store it in any database of ours
- Doesn't send metadata about you (your number, your contacts, call time)
- Doesn't reuse audio for model training (that depends on the endpoint provider's policy, not ours)

**What depends on the endpoint provider:**

Once you send audio to an endpoint, the endpoint provider's privacy policy ALREADY applies. We don't control how OpenRouter / OpenAI / Google / Anthropic handle your request. If that's critical for you, use a self-hosted endpoint.

## Who is the data controller (GDPR terminology)

- **cally as software**: neither controller nor processor. The software stores no data outside your device.
- **You as the user**: data controller for recordings of your own conversations. Compliance with local law is your responsibility (see README → Legal).
- **Your STT endpoint provider** (if you enabled cloud transcription): processor of the audio at processing time. You are the controller.

## Data retention / deletion

- **Delete a single recording**: long-press → Delete in the recordings list.
- **Delete all app data**: Android Settings → Apps → cally → Storage → Clear data. This removes the database, settings and all WAV/M4A files.
- **Backup**: we **disabled** Android cloud backup and device transfer in `data_extraction_rules.xml` and `backup_rules.xml`. Recordings are not replicated to your Google account.

## Children's data (COPPA / GDPR Art. 8)

cally is not intended for users under 16 and does not knowingly collect their data. If you learn that a minor is using cally, the app treats their recordings like any others (stores them locally, sends nothing).

## How we announce policy changes

Changes to this privacy policy are visible in `git log` (the repository is public) and in `CHANGELOG.md` under the "Security" section. Material changes (new data flows, new permissions) are also announced in the release notes of the corresponding release.

## Contact

Privacy questions: `ua.lyo.su@gmail.com` (subject: `[cally-privacy] ...`). Vulnerability disclosure is handled separately in [SECURITY.md](SECURITY.md).
