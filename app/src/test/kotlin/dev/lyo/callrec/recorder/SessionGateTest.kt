// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Test

class SessionGateTest {

    @Test fun `stop before the start body ran prevents the start`() = runTest {
        val gate = SessionGate(backgroundScope)
        var started = false
        gate.launchStart { started = true }
        // No runCurrent(): the start body is queued but has not run yet.
        val result = gate.stop { "finished" }
        advanceUntilIdle()
        assertThat(started).isFalse()
        assertThat(result).isEqualTo("finished")
    }

    @Test fun `stop during probing cancels the start and finish sees what it adopted`() = runTest {
        val gate = SessionGate(backgroundScope)
        var adopted: String? = null
        gate.launchStart {
            adopted = "recording"
            awaitCancellation() // simulates waitForSignalOrSilence
        }
        runCurrent()
        assertThat(adopted).isEqualTo("recording")
        val seen = gate.stop { adopted.also { adopted = null } }
        assertThat(seen).isEqualTo("recording")
        assertThat(adopted).isNull()
    }

    @Test fun `start body checks generation so a superseded start bails`() = runTest {
        val gate = SessionGate(backgroundScope)
        var stillCurrentAfterStop: Boolean? = null
        gate.launchStart { gen ->
            delay(1_000)
            stillCurrentAfterStop = gate.isCurrent(gen)
        }
        runCurrent()
        launch { gate.stop { Unit } }
        advanceUntilIdle()
        // Cancelled before the delay finished — the body never observed a stale generation as current.
        assertThat(stillCurrentAfterStop).isNull()
    }

    @Test fun `a new start after stop runs normally`() = runTest {
        val gate = SessionGate(backgroundScope)
        gate.stop { Unit }
        var started = false
        gate.launchStart { started = true }
        runCurrent()
        assertThat(started).isTrue()
    }

    @Test fun `finish waits for a non-cancellable start section`() = runTest {
        val gate = SessionGate(backgroundScope)
        val order = mutableListOf<String>()
        gate.launchStart {
            // Models a section the start body cannot be cancelled out of
            // (e.g. a blocking daemon IPC call).
            withContext(NonCancellable) {
                order += "start-begin"
                delay(100)
                order += "start-end"
            }
        }
        runCurrent()
        gate.stop { order += "finish" }
        assertThat(order).containsExactly("start-begin", "start-end", "finish").inOrder()
    }
}
