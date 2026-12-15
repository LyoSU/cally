// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class DaemonHealthTest {
    @Test fun `only install, start and grant send the user to setup`() {
        assertThat(DaemonHealth.NotInstalled.needsSetup).isTrue()
        assertThat(DaemonHealth.NotRunning.needsSetup).isTrue()
        assertThat(DaemonHealth.NoPermission.needsSetup).isTrue()
    }

    // A daemon left over from an older version once held setup forever.
    @Test fun `daemon trouble is not a setup problem`() {
        assertThat(DaemonHealth.Stale.needsSetup).isFalse()
        assertThat(DaemonHealth.Unhealthy("x").needsSetup).isFalse()
        assertThat(DaemonHealth.Idle.needsSetup).isFalse()
    }
}
