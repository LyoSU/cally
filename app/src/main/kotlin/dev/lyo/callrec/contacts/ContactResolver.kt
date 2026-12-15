// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.contacts

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import dev.lyo.callrec.core.L
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// Looks up the display name for a phone number via PhoneLookup. PhoneLookup
// matches against multiple stored formats (E.164, national, partial) so we
// don't have to normalise heavily — but we still strip separators in case
// some ROMs are picky.
object ContactResolver {

    suspend fun resolveName(ctx: Context, e164OrLocal: String): String? = withContext(Dispatchers.IO) {
        if (e164OrLocal.isBlank()) return@withContext null
        val cleaned = normalize(e164OrLocal)
        runCatching {
            val uri: Uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(cleaned),
            )
            ctx.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrElse {
            // READ_CONTACTS may not be granted at runtime — degrade gracefully.
            L.w("Contacts", "PhoneLookup failed: ${it.message}")
            null
        }
    }

    suspend fun resolvePhotoUri(ctx: Context, e164OrLocal: String): String? = withContext(Dispatchers.IO) {
        if (e164OrLocal.isBlank()) return@withContext null
        val cleaned = normalize(e164OrLocal)
        runCatching {
            val uri: Uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(cleaned),
            )
            ctx.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.PHOTO_THUMBNAIL_URI),
                null,
                null,
                null,
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() } else null
            }
        }.getOrElse {
            L.w("Contacts", "PhotoLookup failed: ${it.message}")
            null
        }
    }

    /** Whether the number is saved in contacts; `null` if contacts can't be read. */
    suspend fun isContact(ctx: Context, number: String): Boolean? = withContext(Dispatchers.IO) {
        if (number.isBlank()) return@withContext null
        runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(normalize(number)))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)
                ?.use { it.moveToFirst() }
        }.getOrElse {
            L.w("Contacts", "isContact failed: ${it.message}")
            null
        }
    }

    fun normalize(raw: String): String = PhoneNumberUtils.stripSeparators(raw) ?: raw
}
