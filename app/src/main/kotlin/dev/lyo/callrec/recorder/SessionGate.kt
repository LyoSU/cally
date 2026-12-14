// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Serialises recorder start/stop so a stop can never be lost.
 *
 * start is fire-and-forget, so a stop may land before the start body ran,
 * while it is probing, or just after it adopted a recording. Each stop bumps
 * [generation]: a start body that has not begun yet sees the new generation
 * and does nothing; one that is running is cancelled and joined; and the stop's
 * finish block then runs under the same mutex, so it always observes whatever
 * the start body managed to adopt and can tear it down.
 */
internal class SessionGate(private val scope: CoroutineScope) {

    private val mutex = Mutex()
    private val generation = AtomicLong(0)

    @Volatile private var startJob: Job? = null

    fun isCurrent(gen: Long): Boolean = generation.get() == gen

    fun launchStart(body: suspend (gen: Long) -> Unit): Job {
        val gen = generation.get()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            mutex.withLock {
                if (isCurrent(gen)) body(gen)
            }
        }
        startJob = job
        job.start()
        return job
    }

    /**
     * @param interrupt runs before joining the start body — use it to unblock
     *   anything the body may be waiting on (e.g. the daemon's pipes).
     * @param finish runs exclusively and non-cancellably after the start body ended.
     */
    suspend fun <T> stop(interrupt: suspend () -> Unit = {}, finish: suspend () -> T): T {
        generation.incrementAndGet()
        interrupt()
        startJob?.cancelAndJoin()
        startJob = null
        return mutex.withLock { withContext(NonCancellable) { finish() } }
    }
}
