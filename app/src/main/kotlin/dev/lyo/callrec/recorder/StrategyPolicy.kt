// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

/**
 * Pure ladder-ordering and capability-cache policy, split out of
 * [RecorderController] so it can be unit-tested without a daemon.
 *
 * Cache-poisoning rule: a silent probe on its own proves nothing — the modem
 * may simply not have opened the voice path yet (slow answer, Samsung's
 * 3-5 s lag). So silent probes from one ladder run are only turned into
 * strikes when a *later* strategy in the same run was audible, which shows
 * call audio was live while the earlier ones heard nothing.
 */
object StrategyPolicy {

    const val DECAY_AFTER_CALLS = 20
    const val DECAY_AFTER_MS = 30L * 24 * 60 * 60 * 1_000

    /**
     * Try-order: cached preferred first, then the natural enum ladder, minus
     * known init failures and known-silent strategies. If every survivor is
     * known-silent, they all get another chance — silent history may be
     * stale (HAL behaviour can flip after a BT switch). May return empty when
     * everything failed init; the caller decides how to recover.
     */
    fun orderedLadder(caps: Capabilities): List<Strategy> {
        val natural = Strategy.entries.filterNot { it.isMessenger }
        val withPreferred = caps.preferredStrategy
            ?.takeUnless { it.isMessenger }
            ?.let { listOf(it) + natural.filter { s -> s != it } }
            ?: natural
        val usable = withPreferred.filterNot { it in caps.knownFailedInit }
        return if (usable.any { it !in caps.knownSilent }) usable.filterNot { it in caps.knownSilent } else usable
    }

    /**
     * Forget negative knowledge after [DECAY_AFTER_CALLS] audible calls or
     * [DECAY_AFTER_MS], so a transient bad period (OEM update rollout,
     * flaky BT headset) cannot exclude a strategy forever.
     */
    fun decay(caps: Capabilities, nowMs: Long): Capabilities {
        if (caps.negativeCacheSince == 0L) return caps.copy(negativeCacheSince = nowMs)
        val expired = caps.successfulCallsSinceReset >= DECAY_AFTER_CALLS ||
            nowMs - caps.negativeCacheSince >= DECAY_AFTER_MS ||
            nowMs < caps.negativeCacheSince
        if (!expired) return caps
        return caps.copy(
            knownSilent = emptySet(),
            knownFailedInit = emptySet(),
            silentStrikes = emptyMap(),
            successfulCallsSinceReset = 0,
            negativeCacheSince = nowMs,
        )
    }

    fun recordInitFailure(caps: Capabilities, strategy: Strategy): Capabilities = caps.copy(knownFailedInit = caps.knownFailedInit + strategy)

    /**
     * Commit the outcome of one ladder run.
     *
     * @param silentProbes strategies that were probed silent during this run, in order
     * @param audible the strategy that ended up audible, or null if none did
     * @param heardCallPath whether the audible evidence came from the call path
     *   itself; false for a Dual whose only live side was the uplink/mic, which
     *   says nothing about the downlink
     */
    fun commitRun(
        caps: Capabilities,
        silentProbes: List<Strategy>,
        audible: Strategy?,
        heardCallPath: Boolean,
    ): Capabilities {
        if (audible == null) return caps
        var next = caps
        for (s in silentProbes.distinct()) {
            if (s != audible) next = addStrike(next, s)
        }
        next = next.copy(
            preferredStrategy = audible,
            successfulCallsSinceReset = next.successfulCallsSinceReset + 1,
        )
        if (heardCallPath) next = clearStrikes(next, audible)
        return next
    }

    /**
     * End-of-call verdict for a Dual recording. A downlink that stayed silent
     * for the whole call while the uplink was live is the typical "HAL hands
     * out an empty VOICE_DOWNLINK" failure: count a strike so the ladder moves
     * on. Both sides silent is no evidence either way.
     */
    fun commitDualEndOfCall(
        caps: Capabilities,
        strategy: Strategy,
        uplinkAudible: Boolean,
        downlinkAudible: Boolean,
    ): Capabilities = when {
        !strategy.isDual -> caps
        downlinkAudible -> clearStrikes(caps, strategy)
        uplinkAudible -> addStrike(caps, strategy)
        else -> caps
    }

    private fun addStrike(caps: Capabilities, s: Strategy): Capabilities {
        val strikes = (caps.silentStrikes[s] ?: 0) + 1
        return caps.copy(
            silentStrikes = caps.silentStrikes + (s to strikes),
            knownSilent = if (strikes >= Capabilities.SILENT_STRIKES_BEFORE_BLACKLIST) {
                caps.knownSilent + s
            } else {
                caps.knownSilent
            },
        )
    }

    private fun clearStrikes(caps: Capabilities, s: Strategy): Capabilities = caps.copy(knownSilent = caps.knownSilent - s, silentStrikes = caps.silentStrikes - s)
}
