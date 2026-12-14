# Threat model

This document covers what cally protects against, what it **doesn't** protect against, and why. A privacy tool without a clear threat model is a false sense of security.

## Target audience (who the typical user is)

Three personas that drive the design trade-offs:

1. **Privacy-conscious individual**: wants to keep their own conversations (medical consultations, bank negotiations, verbal contract agreements). Doesn't trust Google's native call recording. Can't or won't root their phone.
2. **Journalist / researcher in wartime**: needs evidence-grade recordings of interviews and communications with sources. Threats: RU/BY surveillance, pressure from influence operations to withdraw requests, hardware compromise.
3. **Lawyer / consultant**: needs chain-of-custody-friendly recordings of negotiations for later use in court. Threats: tampering, plausible deniability, corrupt pressure.

## Threat actors and their capabilities

### T1. Corporate surveillance (Google, Meta, etc.)

**Capabilities:** Google controls AOSP, Pixel firmware, the Phone app, Play Services and the Android update channel.

**What we do about it:**
- No Google services. No Firebase / Crashlytics / Play Services APIs.
- Not on the Play Store (Google can't ban the app or remove it from devices via Play Protect).
- HTTPS only for STT (the bearer token never travels unencrypted).
- AudioRecord isn't created through the Phone app, minimizing the path where Google could hook in.

**What we don't do:**
- No protection against Google Play Protect (if installed) flagging the app as "harmful"; the user may have to dismiss a warning.
- No protection against firmware-level capture by the OEM (Samsung Knox, Xiaomi MIUI tracker, etc.).
- No protection against breaking changes in AOSP: the next Android update may close the bypass.

### T2. State-level adversary (RU, BY, other authoritarian regimes)

**Capabilities:** legal compulsion of cloud providers, network-level traffic analysis, malware deployment targeting specific individuals.

**What we do about it:**
- Audio stays on-device by default (no API key entered, zero network).
- A self-hosted endpoint option removes the cloud dependency entirely.
- Backup rules exclude data, so there's no cloud replication through Google.
- `verifyCaller()` + signing pin stop another Shizuku-permitted app from quietly binding to our daemon.

**What we don't do:**
- No protection against physical seizure of an unlocked phone (recordings in the app sandbox are visible via `pm list packages` + `/data/data/...`).
- No protection against a forensic image taken from a powered-off rooted phone.
- No protection against targeted malware with root on the same device.
- No protection against traffic analysis (timing/size) during cloud transcription: the pattern "call → ~5 MB payload to a known endpoint 5 minutes later" is easy for a passive network observer to detect.

### T3. Jealous spouse / corporate espionage / targeted opportunist

**Capabilities:** brief physical access to an unlocked phone, social engineering, ADB exploitation.

**What we do about it:**
- App-private storage: a non-root shell from sideloaded malware can't reach recordings without explicit access.
- ADB backup disabled in `backup_rules.xml`.
- Persistent recording notification (`setOngoing(true)`, `VISIBILITY_PUBLIC`): we don't hide the fact that recording is active.

**What we don't do:**
- No PIN / biometric app lock (planned for v0.x). Anyone with the unlocked phone can open the app and listen.
- Recordings aren't encrypted on disk; the vault feature is on the roadmap, not in v0.1.0.
- The STT API key is encrypted at rest with an Android Keystore-backed key (since v0.2.0), but an adversary with root on the device can still extract it.

### T4. The user themselves, caught in an all-party-consent jurisdiction

**Capabilities:** the user unintentionally records without the other party's knowledge in a jurisdiction that requires consent.

**What we do:**
- README → Legal, plus the in-app legal disclaimer, warn about the different legal regimes.
- The active recording notification is VISIBLE (`VISIBILITY_PUBLIC`): we don't hide the recording from the other party if they glance at the screen.
- An onboarding hint about the legal disclaimer.

**What we don't do:**
- No automatic disclosure beep. This is a policy decision: the Ukrainian legal context doesn't require it, and building it into the tool contradicts the privacy-by-default design. Users can play a tone through the speaker themselves if they want.
- No automatic location detection, to avoid imposing jurisdiction gating.

### T5. Supply chain compromise

**Capabilities:** a malicious dependency, a malicious commit after a maintainer account compromise.

**What we do about it:**
- GPL-3.0 + public source: anyone can audit it.
- `gradle/libs.versions.toml` is the single source of truth for dependency versions, which makes auditing easier.
- No binary blobs in the source (no prebuilt .aar / .so).
- The signing key is kept separate from the dev machine; the signing config is gitignored.
- Reproducible builds are on the roadmap (required for F-Droid by v1.0).

**What we don't do:**
- No checksum verification of transitive dependencies. We can't detect a compromised Maven Central artifact.
- No CI with an isolated signing machine (signing happens locally on the author's machine).
- Single-maintainer project, bus factor 1. If the author is compromised, the project is compromised.

## Out of scope

cally **deliberately doesn't try** to protect against:

1. **A compromised phone** (root malware, OEM backdoor, hardware-level keylogger).
2. **A compromised endpoint provider** during cloud transcription: choosing the endpoint is your responsibility.
3. **Voice cloning / deepfake risk**: cally makes the recording, but if someone uses it to clone your voice for fraud, that's not our attack surface.
4. **Network traffic correlation**: we don't plan Tor support, since OpenAI-compatible endpoints usually block Tor.
5. **VoIP**: fundamentally impossible without an accessibility tap or system app status. Telegram/WhatsApp/Signal are excluded by design.
6. **Recording detection by the other party**: some mobile platforms already add a watermark / inaudible signal to detect recording. We don't fight it. If the other party detects it, so be it.

## Open risks (known gaps)

- ❌ Encrypted vault: not yet. Recordings are in app-private storage but unencrypted.
- ❌ App lock (PIN/biometric): none.
- ❌ Tamper evidence (chain of custody): no hash chain between segments.
- ❌ Reproducible build: none.
- ❌ Multiple maintainers: none.
- ❌ Hardware-keyed encryption: no StrongBox / Titan integration.
- ❌ TLS pinning: we use the system trust store. MITM via a compromised CA is possible (low likelihood).

All of these gaps are on the roadmap. We don't hide them.

## What users can do themselves

1. **Don't enable cloud transcription** if you're not comfortable with audio going to an endpoint. You can transcribe by hand while listening.
2. **Self-host the endpoint** if you need transcription without the cloud: vLLM-Omni with Qwen2.5-Omni-7B, or vLLM with Gemma 4 audio-multimodal on your own GPU server (the endpoint must support OpenAI chat-completions with `input_audio`).
3. **Unlock your phone only when needed**, and keep a PIN/biometric lock.
4. **Export and clean up old recordings regularly** (the cleanup job already does this per policy).
5. **Watch the notification**: if a recording is active and you didn't expect it, something is wrong.
6. **GitHub releases SHA-256**: verify the checksum of the downloaded APK before installing.
