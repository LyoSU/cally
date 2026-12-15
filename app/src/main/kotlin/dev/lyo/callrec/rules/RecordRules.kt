// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.rules

/** Which phone calls auto-record keeps. */
enum class RecordWhom { ALL, UNKNOWN, CONTACTS }

/**
 * Decides whether a phone call should be recorded. Pure, so it is shared by
 * the pre-start check (incoming calls, number known) and the post-call check
 * (outgoing calls, number only in the call log afterwards).
 */
object RecordRules {

    /**
     * @param isContact whether the number is saved in contacts; `null` when
     *   contacts can't be read, which never blocks a recording.
     */
    fun shouldRecord(whom: RecordWhom, excluded: Set<String>, number: String, isContact: Boolean?): Boolean {
        if (excluded.any { sameNumber(it, number) }) return false
        return when (whom) {
            RecordWhom.ALL -> true
            RecordWhom.UNKNOWN -> isContact != true
            RecordWhom.CONTACTS -> isContact != false
        }
    }

    /** Digits only, keeping a leading +. What we store in the exclusion list. */
    fun normalize(raw: String): String {
        val digits = raw.filter { it.isDigit() }
        return if (raw.trim().startsWith("+")) "+$digits" else digits
    }

    /**
     * The same subscriber in different formats: "+380 67 123 4567",
     * "0671234567" and "380671234567" all match. Compares the last nine
     * digits, the national significant number in most countries; numbers
     * shorter than seven digits (service codes) must match exactly.
     */
    fun sameNumber(a: String, b: String): Boolean {
        val da = a.filter { it.isDigit() }
        val db = b.filter { it.isDigit() }
        if (da.isEmpty() || db.isEmpty()) return false
        if (da.length < 7 || db.length < 7) return da == db
        val n = minOf(9, da.length, db.length)
        return da.takeLast(n) == db.takeLast(n)
    }
}
