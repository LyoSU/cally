// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.rules

import android.content.Context
import dev.lyo.callrec.contacts.ContactResolver
import dev.lyo.callrec.settings.AppSettings
import kotlinx.coroutines.flow.first

/** [RecordRules] with the user's settings and contacts plugged in. */
object RuleCheck {
    suspend fun allowed(ctx: Context, settings: AppSettings, number: String): Boolean {
        val whom = settings.recordWhom.first()
        val excluded = settings.excludedNumbers.first()
        if (whom == RecordWhom.ALL && excluded.isEmpty()) return true
        val isContact = if (whom == RecordWhom.ALL) null else ContactResolver.isContact(ctx, number)
        return RecordRules.shouldRecord(whom, excluded, number, isContact)
    }
}
