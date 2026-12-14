# Threat model

What cally protects against and what it doesn't.

## Users we design for

1. People keeping records of their own calls (doctors, banks, verbal agreements) who can't or won't root their phone.
2. Journalists and researchers in wartime talking to sources, facing RU/BY surveillance and device compromise.
3. Lawyers and consultants recording negotiations that may later be disputed.

## Threats

| Adversary | What cally does | What it doesn't |
|---|---|---|
| Platform vendors (Google, OEMs) | No Google services or Play Services APIs; not distributed through Play; HTTPS only for transcription | Play Protect warnings, OEM firmware-level capture, a future Android update closing the bypass |
| State-level (legal pressure on providers, network monitoring, targeted malware) | Audio stays on the device unless you enable transcription; self-hosted endpoints supported; backups disabled; `verifyCaller()` and the signing pin keep other Shizuku apps off the daemon | Seizure of an unlocked phone, forensics on a rooted device, root malware, traffic analysis of transcription uploads (a large upload shortly after a call is easy to spot) |
| Someone with brief access to your phone | App-specific storage other apps can't read (unless you pick a shared folder); no adb backup; a visible notification while recording | No app lock yet; recordings aren't encrypted on disk; root can extract the Keystore-protected API key |
| Your own legal exposure in all-party-consent jurisdictions | Legal notice on first run and in the README; the recording notification is public | No disclosure beep (Android doesn't let third-party apps play into a call); no location-based gating |
| Supply chain | Public GPL source; versions pinned in `gradle/libs.versions.toml`; no prebuilt binaries; signing key kept off the repo | No verification of transitive dependency checksums; signing happens on the maintainer's machine; single maintainer |

## Out of scope

- A compromised phone (root malware, OEM backdoor).
- A compromised transcription provider; choosing it is up to you.
- Misuse of recordings, such as voice cloning.
- Network anonymity (Tor): most OpenAI-compatible endpoints block it.
- VoIP calls: their audio never reaches the telephony path.
- The other party detecting the recording.

## Known gaps

All planned, none done yet: encrypted vault, app lock, tamper evidence (hashes or signatures over recordings), reproducible builds (needed for F-Droid), hardware-backed encryption (StrongBox), TLS pinning (the system trust store is used), a second maintainer.

## What you can do

- Leave transcription off, or point it at a self-hosted endpoint.
- Keep a screen lock and unlock the phone only when needed.
- Turn on auto-cleanup in Settings, or export and delete old recordings.
- If a recording notification appears unexpectedly, investigate.
- Check the APK's SHA-256 against the GitHub release notes before installing.
