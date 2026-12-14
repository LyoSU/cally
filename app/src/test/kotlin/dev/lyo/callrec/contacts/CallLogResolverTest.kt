// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.contacts

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class CallLogResolverTest {

    @Test fun `picks the row closest to the session start, not the newest`() {
        val rows = listOf(
            "+380000000002" to 10_090_000L, // next call, newest
            "+380000000001" to 10_002_000L, // ours
        )
        assertThat(CallLogResolver.pickNearest(rows, targetMs = 10_000_000L)).isEqualTo("+380000000001")
    }

    @Test fun `blank numbers are ignored`() {
        val rows = listOf<Pair<String?, Long>>("" to 1_000L, null to 1_000L, "+380000000003" to 5_000L)
        assertThat(CallLogResolver.pickNearest(rows, targetMs = 1_000L)).isEqualTo("+380000000003")
    }

    @Test fun `no rows yields null`() {
        assertThat(CallLogResolver.pickNearest(emptyList(), 0L)).isNull()
    }
}
