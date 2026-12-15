# Security Policy

## Reporting

Don't open a public issue. Report privately via:

- GitHub: **Security** tab → **Report a vulnerability**
- Email: `ua.lyo.su@gmail.com`, subject `[cally-security] …` (PGP key on request)

Include: app version, Android version and device, Shizuku build, steps to reproduce, impact, and a PoC or stack trace if you have one.

| Step | Target |
|---|---|
| Acknowledgement | 72 hours |
| Triage | 7 days |
| Fix | Critical 14 days, High 30, Medium 90, Low best effort |
| Disclosure | 90 days after report or at the fix, whichever is first |

No paid bounty; reporters are credited in the advisory if they wish.

## Scope

In scope:

- Bypassing `verifyCaller()` on `IRecorderService`
- `WrappedShellContext` / `HiddenApiBootstrap` granting more than shell-identity `AudioRecord`
- `RecorderService` races, FD or process leaks, confused deputy
- Transcription: API key leaks, MITM against the endpoint, injection via transcript text
- Reading the stored API key from outside the app sandbox without root

Out of scope: Shizuku itself ([Shizuku Next](https://github.com/rushiranpise/Shizuku-Next/issues), [thedjchi/Shizuku](https://github.com/thedjchi/Shizuku/issues), [RikkaApps/Shizuku](https://github.com/RikkaApps/Shizuku/issues)), your STT provider, battery drain, local storage exhaustion.

Not vulnerabilities: the `INTERNET` permission (opt-in transcription only), rejection of `http://` endpoints (cleartext is blocked on purpose).
