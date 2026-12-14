// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.recorder

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class UserServiceVersionTest {

    @Test fun `app expects the version the daemon reports`() {
        assertThat(ShizukuClient.USER_SERVICE_VERSION)
            .isEqualTo(dev.lyo.callrec.userservice.BuildConfig.VERSION_CODE_USERSERVICE)
    }
}
