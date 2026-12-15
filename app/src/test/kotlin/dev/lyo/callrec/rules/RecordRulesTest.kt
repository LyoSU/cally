// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.rules

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordRulesTest {

    @Test fun sameNumberAcrossFormats() {
        assertTrue(RecordRules.sameNumber("+380 67 123 4567", "0671234567"))
        assertTrue(RecordRules.sameNumber("380671234567", "+380671234567"))
        assertFalse(RecordRules.sameNumber("+380671234567", "+380671234568"))
        assertTrue(RecordRules.sameNumber("112", "112"))
        assertFalse(RecordRules.sameNumber("112", "0671234112"))
        assertFalse(RecordRules.sameNumber("", "112"))
    }

    @Test fun normalizeKeepsPlus() {
        assertEquals("+380671234567", RecordRules.normalize("+380 (67) 123-45-67"))
        assertEquals("0671234567", RecordRules.normalize("067 123 45 67"))
    }

    @Test fun exclusionWins() {
        val ex = setOf("+380671234567")
        assertFalse(RecordRules.shouldRecord(RecordWhom.ALL, ex, "0671234567", isContact = true))
        assertTrue(RecordRules.shouldRecord(RecordWhom.ALL, ex, "0501112233", isContact = true))
    }

    @Test fun whom() {
        assertTrue(RecordRules.shouldRecord(RecordWhom.UNKNOWN, emptySet(), "0501112233", isContact = false))
        assertFalse(RecordRules.shouldRecord(RecordWhom.UNKNOWN, emptySet(), "0501112233", isContact = true))
        assertTrue(RecordRules.shouldRecord(RecordWhom.CONTACTS, emptySet(), "0501112233", isContact = true))
        assertFalse(RecordRules.shouldRecord(RecordWhom.CONTACTS, emptySet(), "0501112233", isContact = false))
        // Unreadable contacts never block a recording.
        assertTrue(RecordRules.shouldRecord(RecordWhom.UNKNOWN, emptySet(), "0501112233", isContact = null))
        assertTrue(RecordRules.shouldRecord(RecordWhom.CONTACTS, emptySet(), "0501112233", isContact = null))
    }
}
