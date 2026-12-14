// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

/**
 * Typed cause behind a non-recording state, so user-facing surfaces map it to
 * a localized string instead of showing the internal diagnostic text carried
 * alongside it (which stays in logs only).
 */
enum class FailureReason {
    /** Session is being set up (service started, daemon not yet asked). */
    Starting,

    /** Walking the ladder, checking which source carries call audio. */
    Probing,

    /** Shizuku daemon not bound / not reachable over Binder. */
    DaemonUnavailable,

    /** Privileged bypass reports no patches applied on this OS build. */
    BypassBroken,

    /** Daemon rejected us: release signature pin mismatch. */
    SignatureMismatch,

    /** Every strategy failed to open its AudioRecord. */
    InitFailed,

    /** Every strategy opened but produced only silence. */
    AllSilent,

    MessengerUnsupported,
    Unknown,
}
