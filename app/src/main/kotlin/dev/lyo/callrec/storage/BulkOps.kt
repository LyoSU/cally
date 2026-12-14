// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.storage

import android.content.Context

object BulkOps {
    /** Best-effort: [RecordingPaths.delete] never throws, and a missing file is fine. */
    fun deleteFiles(ctx: Context, records: List<CallRecord>) {
        for (r in records) {
            RecordingPaths.delete(ctx, r.uplinkPath)
            r.downlinkPath?.let { RecordingPaths.delete(ctx, it) }
        }
    }
}
