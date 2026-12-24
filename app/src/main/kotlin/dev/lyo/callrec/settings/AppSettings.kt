// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import dev.lyo.callrec.core.CryptoBox
import dev.lyo.callrec.rules.RecordRules
import dev.lyo.callrec.rules.RecordWhom
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** On-disk container choice. AAC defaults — ~5–8x smaller than WAV for voice. */
enum class RecordingFormat { WAV, AAC }

/** User settings. Recording is always 16 kHz mono, the native rate of the voice path. */
class AppSettings(private val store: DataStore<Preferences>) {

    val autoRecord: Flow<Boolean> = store.data.map { it[Keys.AUTO_RECORD] ?: true }
    suspend fun setAutoRecord(v: Boolean) = store.edit { it[Keys.AUTO_RECORD] = v }

    /** Messenger calls; mic only before Android 14. Off by default: it is new and less tested. */
    val recordMessengers: Flow<Boolean> = store.data.map { it[Keys.RECORD_MESSENGERS] ?: false }
    suspend fun setRecordMessengers(v: Boolean) = store.edit { it[Keys.RECORD_MESSENGERS] = v }

    /** Which phone calls auto-record keeps. Messenger calls carry no number and ignore this. */
    val recordWhom: Flow<RecordWhom> = store.data.map {
        runCatching { RecordWhom.valueOf(it[Keys.RECORD_WHOM] ?: RecordWhom.ALL.name) }.getOrDefault(RecordWhom.ALL)
    }
    suspend fun setRecordWhom(v: RecordWhom) = store.edit { it[Keys.RECORD_WHOM] = v.name }

    /** Phone calls shorter than this are deleted when they end; 0 keeps everything. */
    val minCallSec: Flow<Int> = store.data.map { it[Keys.MIN_CALL_SEC] ?: 0 }
    suspend fun setMinCallSec(v: Int) = store.edit { it[Keys.MIN_CALL_SEC] = v.coerceAtLeast(0) }

    /** Numbers never recorded, normalised by [RecordRules.normalize]. */
    val excludedNumbers: Flow<Set<String>> = store.data.map { it[Keys.EXCLUDED_NUMBERS] ?: emptySet() }
    suspend fun excludeNumber(number: String) = store.edit {
        val n = RecordRules.normalize(number)
        if (n.isNotEmpty()) it[Keys.EXCLUDED_NUMBERS] = (it[Keys.EXCLUDED_NUMBERS] ?: emptySet()) + n
    }
    suspend fun includeNumber(number: String) = store.edit {
        val left = (it[Keys.EXCLUDED_NUMBERS] ?: emptySet()).filterNot { e -> RecordRules.sameNumber(e, number) }.toSet()
        if (left.isEmpty()) it.remove(Keys.EXCLUDED_NUMBERS) else it[Keys.EXCLUDED_NUMBERS] = left
    }

    suspend fun setOnboardingDone(v: Boolean) = store.edit { it[Keys.ONBOARDING_DONE] = v }

    // Versioned key (`_v1`) so a future material change to the disclaimer text
    // can be republished by bumping to `_v2` — all users see the refreshed
    // sheet again without a one-shot migration.
    val disclaimerAccepted: Flow<Boolean> = store.data.map { it[Keys.DISCLAIMER_ACCEPTED] ?: false }
    suspend fun setDisclaimerAccepted(v: Boolean) = store.edit { it[Keys.DISCLAIMER_ACCEPTED] = v }

    val format: Flow<RecordingFormat> = store.data.map {
        runCatching { RecordingFormat.valueOf(it[Keys.FORMAT] ?: RecordingFormat.AAC.name) }
            .getOrDefault(RecordingFormat.AAC)
    }
    suspend fun setFormat(v: RecordingFormat) = store.edit { it[Keys.FORMAT] = v.name }

    // Cloud STT via an OpenAI-compatible API with the user's own key; we never proxy.
    val sttBaseUrl: Flow<String> = store.data.map {
        it[Keys.STT_BASE_URL] ?: DEFAULT_STT_BASE_URL
    }
    suspend fun setSttBaseUrl(v: String) = store.edit { it[Keys.STT_BASE_URL] = v }

    // Stored encrypted via Android Keystore-backed AES/GCM (see CryptoBox);
    // legacy plaintext keys load via passthrough until the next save re-encrypts.
    val sttApiKey: Flow<String> = store.data.map {
        val raw = it[Keys.STT_API_KEY] ?: ""
        if (raw.isBlank()) "" else CryptoBox.decryptOrPassthrough(raw)
    }
    suspend fun setSttApiKey(v: String) = store.edit {
        if (v.isBlank()) {
            it.remove(Keys.STT_API_KEY)
        } else {
            it[Keys.STT_API_KEY] = CryptoBox.encrypt(v)
        }
    }

    val sttModel: Flow<String> = store.data.map { it[Keys.STT_MODEL] ?: DEFAULT_STT_MODEL }
    suspend fun setSttModel(v: String) = store.edit { it[Keys.STT_MODEL] = v }

    /**
     * Auto-cleanup: max-age policy. `null` (the default) means OFF — no
     * recordings are deleted by age. When set, recordings older than N days
     * are pruned at app start. Allowed values: 7 / 14 / 30 / 60 / 90 / 180 / 365.
     */
    val autoCleanupMaxAgeDays: Flow<Int?> = store.data.map {
        val v = it[Keys.CLEANUP_MAX_AGE_DAYS] ?: 0
        if (v <= 0) null else v
    }
    suspend fun setAutoCleanupMaxAgeDays(v: Int?) = store.edit {
        if (v == null || v <= 0) {
            it.remove(Keys.CLEANUP_MAX_AGE_DAYS)
        } else {
            it[Keys.CLEANUP_MAX_AGE_DAYS] = v
        }
    }

    /**
     * Auto-cleanup: max-size policy in whole gigabytes. `null` means OFF.
     * When set, oldest non-favourite recordings are pruned until total
     * recording size is below the cap. Allowed values: 1 / 2 / 5 / 10 / 20 / 50.
     */
    val autoCleanupMaxSizeGb: Flow<Int?> = store.data.map {
        val v = it[Keys.CLEANUP_MAX_SIZE_GB] ?: 0
        if (v <= 0) null else v
    }
    suspend fun setAutoCleanupMaxSizeGb(v: Int?) = store.edit {
        if (v == null || v <= 0) {
            it.remove(Keys.CLEANUP_MAX_SIZE_GB)
        } else {
            it[Keys.CLEANUP_MAX_SIZE_GB] = v
        }
    }

    /**
     * SAF tree URI (as a `content://` string) the user picked as the
     * recording destination. `null` means the legacy app-private
     * `getExternalFilesDir(null)/recordings` directory — see
     * [dev.lyo.callrec.storage.RecordingStorage].
     */
    val recordingFolderUri: Flow<String?> = store.data.map { it[Keys.RECORDING_FOLDER_URI] }
    suspend fun setRecordingFolderUri(v: String?) = store.edit {
        if (v == null) it.remove(Keys.RECORDING_FOLDER_URI) else it[Keys.RECORDING_FOLDER_URI] = v
    }

    companion object {
        // OpenRouter — proxies the same OpenAI chat-completions schema across
        // hundreds of providers, accepts audio attachments natively for
        // multimodal models. The default model uses OpenRouter's slug format.
        const val DEFAULT_STT_BASE_URL = "https://openrouter.ai/api/v1"
        const val DEFAULT_STT_MODEL = "google/gemini-3.1-flash-lite-preview"
    }

    private object Keys {
        val AUTO_RECORD = booleanPreferencesKey("auto_record")
        val RECORD_MESSENGERS = booleanPreferencesKey("record_messengers")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val DISCLAIMER_ACCEPTED = booleanPreferencesKey("disclaimer_accepted_v1")
        val FORMAT = stringPreferencesKey("recording_format")
        val STT_BASE_URL = stringPreferencesKey("stt_base_url")
        val STT_API_KEY = stringPreferencesKey("stt_api_key")
        val STT_MODEL = stringPreferencesKey("stt_model")
        val CLEANUP_MAX_AGE_DAYS = intPreferencesKey("auto_cleanup_max_age_days")
        val CLEANUP_MAX_SIZE_GB = intPreferencesKey("auto_cleanup_max_size_gb")
        val RECORDING_FOLDER_URI = stringPreferencesKey("recording_folder_uri")
        val RECORD_WHOM = stringPreferencesKey("record_whom")
        val MIN_CALL_SEC = intPreferencesKey("min_call_sec")
        val EXCLUDED_NUMBERS = stringSetPreferencesKey("excluded_numbers")
    }
}
