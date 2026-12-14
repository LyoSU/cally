// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.contacts

import android.content.Context
import android.provider.CallLog
import dev.lyo.callrec.core.L
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Post-mortem fallback: the system commits the dialed number into CallLog
// only after IDLE on most OEMs. We pick the row whose DATE is closest to the
// moment we first saw the call — "newest row" would grab a call that started
// after ours (back-to-back calls, call waiting).
object CallLogResolver {

    private const val SLOP_MS = 60_000L
    private const val MAX_ROWS = 20

    suspend fun numberNearest(ctx: Context, targetMs: Long): String? = withContext(Dispatchers.IO) {
        val rows = runCatching {
            ctx.contentResolver.query(
                CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE),
                "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} <= ?",
                arrayOf((targetMs - SLOP_MS).toString(), (targetMs + SLOP_MS).toString()),
                "${CallLog.Calls.DATE} DESC LIMIT $MAX_ROWS",
            )?.use { c ->
                buildList {
                    while (c.moveToNext()) add(c.getString(0) to c.getLong(1))
                }
            }.orEmpty()
        }.getOrElse {
            // READ_CALL_LOG may be revoked on some OEMs even when manifest-declared.
            L.w("CallLog", "query failed: ${it.message}")
            emptyList()
        }
        pickNearest(rows, targetMs)
    }

    internal fun pickNearest(rows: List<Pair<String?, Long>>, targetMs: Long): String? = rows.filter { !it.first.isNullOrBlank() }
        .minByOrNull { abs(it.second - targetMs) }
        ?.first
}
