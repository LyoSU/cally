# Security Policy

## Reporting vulnerabilities

**Do not open a public issue for security vulnerabilities.**

cally works with a sensitive surface (telephony audio, a privileged Shizuku binder, AIDL to a shell-UID process). A bug in `verifyCaller()`, a lifecycle race or a backdoor in transcription can have real consequences for users.

### How to report

- **Email:** `ua.lyo.su@gmail.com` (subject line: `[cally-security] short description`)
- **GitHub Private Vulnerability Reporting:** the repository's Security tab → Report a vulnerability
- Encrypted (PGP): on request, I'll send the key fingerprint in reply

### What to include

- App version (`versionName` + `versionCode`)
- Android version, device, whether Shizuku is active
- Steps to reproduce
- Expected vs actual behavior
- Impact: confidentiality / integrity / availability
- A PoC or crash stacktrace, if possible

### SLA

- **Acknowledgement:** 72 hours
- **Triage + severity classification:** 7 days
- **Fix:** Critical: 14 days, High: 30 days, Medium: 90 days, Low: no hard deadline
- **Coordinated disclosure:** 90 days from the report OR the day of the fix (whichever comes first). A longer embargo can be arranged if an exploit is actively in the wild.

### Hall of Fame

Researchers who report responsibly are added to `docs/security-credits.md` (with your permission). There's no monetary bug bounty yet, since the project is non-commercial; for active research I can invite you as a co-author on grant applications.

## Scope

In scope:

- AIDL contract `:aidl/IRecorderService`: any caller bypass of `verifyCaller()`
- `WrappedShellContext` / `HiddenApiBootstrap`: privilege escalation beyond the intended "AudioRecord with shell identity"
- `RecorderService` lifecycle: race conditions, FD/PID leaks, witness-confused-deputy
- Transcription: API key leaks, MITM on the user endpoint, log injection via transcript text
- DataStore / `AppSettings`: unauthorized access to the key from outside the app sandbox

Out of scope:

- Excessive battery drain in soak tests (a performance bug, not a security one)
- Attacks on the Shizuku server (report them to the Shizuku build you use, e.g. [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku/issues) or [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku/issues))
- Attacks on the user-configured STT endpoint (that's the provider's responsibility)
- DoS via local storage exhaustion (the user is in control)
- `apk_extracted/` or other local artifacts: local research, not shipped

## What is **not** a vulnerability

- The INTERNET permission being present: documented (cloud STT opt-in). Not a vulnerability.
- The API key stored in DataStore: it's encrypted at rest with an Android Keystore-backed AES/GCM key (since v0.2.0) and lives in app-private storage. If you find a way to extract it from another app's sandbox without root, **that is a vulnerability**.
- The user-configurable endpoint URL: even HTTP is rejected by `network_security_config`. If a user enters `http://...` and gets refused, that's by design, not a vulnerability.
