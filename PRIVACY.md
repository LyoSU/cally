# Privacy Policy

Last updated: 2026-12-14

If the app behaves differently from what's described here, that's a bug; please report it via [SECURITY.md](SECURITY.md).

## Summary

- No telemetry, analytics, crash reports or third-party SDKs.
- No account. cally never asks for an email or phone number.
- Recordings stay on your device. The only network traffic is opt-in transcription, sent to an endpoint you configure.

## Data on the device

| Data | Where |
|---|---|
| Call audio (M4A or WAV) | `Android/data/dev.lyo.callrec/files/recordings/`, or a folder you pick in Settings. A folder you pick is readable by anything else with access to it. |
| Metadata: number, contact name, time, duration, recording strategy | App database |
| Transcripts, if you request them | App database |
| Settings, including the STT API key (encrypted with an Android Keystore key) | App DataStore |
| Temporary mixes for sharing and transcription | App cache, cleared by Android as needed |

Android cloud backup, device transfer and adb backup are disabled, so recordings are never copied to your Google account.

## Permissions

| Permission | Used for |
|---|---|
| `RECORD_AUDIO` | Required by the `AudioRecord` API; the actual capture runs in the Shizuku process |
| `READ_PHONE_STATE` | Starting and stopping recording with the call |
| `READ_CALL_LOG`, `READ_CONTACTS` | Showing the caller's name. Never leaves the device. |
| `POST_NOTIFICATIONS` | Recording and status notifications |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Keeping the recorder alive during a call |
| `SYSTEM_ALERT_WINDOW` | An invisible 1×1 px window for about 3 seconds, which Android 14+ requires to start the recorder from the background |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Keeping Doze from killing long recordings |
| `INTERNET` | Opt-in transcription only. No requests until you enter an API key. |
| `moe.shizuku.manager.permission.API_V23` | Talking to Shizuku |
| `BIND_ACCESSIBILITY_SERVICE` | An empty service that only grants the background-start exemption. No accessibility events are read. |

## Cloud transcription

Off by default. It runs only when you enter an API key in Settings and tap Transcribe on a recording. Then cally:

- sends that recording's audio (mixed to mono) over HTTPS to the endpoint you set, with your key as a bearer token; cleartext HTTP is blocked;
- stores the returned transcript locally.

The default endpoint is OpenRouter (`https://openrouter.ai/api/v1`) with Gemini 3.1 Flash Lite. You can use any OpenAI-compatible endpoint, including a self-hosted one, in which case audio never leaves your network.

No copy goes to the cally developers, and no other data about you or the call is sent. Once audio reaches the endpoint, the provider's own privacy policy applies.

Under GDPR, cally is neither controller nor processor. You are the controller of your recordings and responsible for complying with local law (see [README → Legal](README.md#legal)); your STT provider is a processor while handling a request.

## Deleting data

- Delete recordings from the player, or select several in the list.
- Android Settings → Apps → cally → Storage → Clear data removes the database, settings and recordings in the default folder. Recordings in a folder you picked stay until you delete them.

## Children

cally is not intended for anyone under 16.

## Changes and contact

Changes are visible in the git history and noted in `CHANGELOG.md`; new data flows or permissions are also called out in release notes. Questions: `ua.lyo.su@gmail.com`, subject `[cally-privacy] …`.
