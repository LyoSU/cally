// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import dev.lyo.callrec.core.L
import org.json.JSONObject

/**
 * Structured transcript shape we ask the cloud model to produce. Multi-speaker
 * diarization with a smart auto-title is folded into the same JSON envelope
 * we already store in the DB's `transcript` column — no schema migration
 * needed; the parser is backward-compatible with the legacy me/them/unknown
 * shape.
 *
 * Design choices:
 *  - `title` is the smart 1-line description (≤60 chars). UI uses it as the
 *    display name for voice memos that would otherwise show as a date stamp.
 *  - `speakers` is the canonical list of distinct voices the model heard.
 *    Each `Segment.speakerId` references one of these. For phone-call
 *    recordings the model is asked to use ids "ME" / "THEM"; for general
 *    recordings it may emit "A", "B", "C", … with display labels populated
 *    from any names mentioned in the conversation.
 *  - Legacy transcripts (string speaker me|them|unknown, no `speakers`,
 *    no `title`) parse via a synthesised `speakers` list and a null title.
 */
data class Transcript(
    val title: String?,
    val language: String?,
    val durationSec: Double?,
    val speakers: List<SpeakerInfo>,
    val segments: List<Segment>,
    /** A few sentences on what was said; null in older transcripts. */
    val summary: String? = null,
    /** Promises, tasks and agreed next steps, one per entry. */
    val actions: List<String> = emptyList(),
) {
    data class SpeakerInfo(
        /** Stable id within this transcript — referenced by [Segment.speakerId]. */
        val id: String,
        /**
         * Name the model heard in the conversation, or null. The UI resolves
         * null to a localized role ("Me" / "Other party") or "Speaker N", so
         * parsing stays free of Android resources.
         */
        val label: String?,
    )

    data class Segment(
        val startSec: Double,
        val endSec: Double,
        val speakerId: String,
        val text: String,
        /** "friendly" | "tense" | "neutral" | "excited" | "sad" | "angry" | null. */
        val tone: String?,
        /** "laugh" | "sigh" | "pause" | "background_music" | "background_voice" | … */
        val nonSpeech: List<String>,
    )

    companion object {
        const val LEGACY_ME = "ME"
        const val LEGACY_THEM = "THEM"
        const val LEGACY_UNKNOWN = "UNK"
    }
}

object TranscriptCodec {

    fun parse(raw: String?): Transcript? {
        if (raw.isNullOrBlank()) {
            L.d("Transcript", "parse(null/blank) → null")
            return null
        }
        val trimmed = jsonObjectText(raw) ?: run {
            L.d("Transcript", "parse: not JSON, starts with '${raw.trim().take(40)}'")
            return null
        }
        return runCatching {
            val root = JSONObject(trimmed)
            val segs = root.optJSONArray("segments") ?: return@runCatching null

            val speakersFromRoot = root.optJSONArray("speakers")?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    Transcript.SpeakerInfo(
                        id = o.str("id").ifBlank { "S${i + 1}" },
                        label = o.str("label").takeIf { it.isNotBlank() },
                    )
                }
            }

            val outSegs = ArrayList<Transcript.Segment>(segs.length())
            // Tracks which legacy speaker tags we encountered so we can build
            // a synthetic `speakers` list when the JSON didn't include one.
            val legacySeen = LinkedHashSet<String>()
            for (i in 0 until segs.length()) {
                // Skip malformed entries rather than losing the whole transcript.
                val s = segs.optJSONObject(i) ?: continue
                val explicitId = s.str("speaker_id").takeIf { it.isNotBlank() }
                val legacyTag = s.str("speaker").takeIf { it.isNotBlank() }
                val resolvedId = explicitId
                    ?: legacyTag?.let { legacyToId(it) }
                    ?: Transcript.LEGACY_UNKNOWN
                if (speakersFromRoot == null && legacyTag != null) legacySeen += resolvedId
                outSegs += Transcript.Segment(
                    startSec = s.optDouble("start", 0.0),
                    endSec = s.optDouble("end", 0.0),
                    speakerId = resolvedId,
                    text = s.str("text").trim(),
                    tone = s.str("tone").takeIf { it.isNotBlank() },
                    nonSpeech = s.optJSONArray("non_speech")?.let { arr ->
                        List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() && it != "null" }
                    } ?: emptyList(),
                )
            }

            val speakers = speakersFromRoot ?: legacySeen.map { id ->
                Transcript.SpeakerInfo(id = id, label = null)
            }

            val t = Transcript(
                title = root.str("title").takeIf { it.isNotBlank() },
                language = root.str("language").takeIf { it.isNotBlank() },
                durationSec = if (root.has("duration_sec")) root.optDouble("duration_sec") else null,
                speakers = speakers,
                segments = outSegs,
                summary = root.str("summary").trim().takeIf { it.isNotBlank() },
                actions = root.optJSONArray("action_items")?.let { arr ->
                    (0 until arr.length()).mapNotNull { i ->
                        if (arr.isNull(i)) null else arr.optString(i).trim().takeIf { it.isNotBlank() }
                    }
                } ?: emptyList(),
            )
            L.i(
                "Transcript",
                "parsed ${outSegs.size} segs / ${speakers.size} speakers, lang=${t.language}, " +
                    "summary=${t.summary != null}, actions=${t.actions.size}",
            )
            t
        }.onFailure { L.w("Transcript", "parse failed: ${it.message}") }.getOrNull()
    }

    /**
     * Cheap title extractor — used by the recordings list to avoid full
     * transcript parsing on every recomposition of every row. Returns the
     * `title` JSON field or null.
     */
    fun extractTitle(raw: String?): String? {
        val trimmed = jsonObjectText(raw) ?: return null
        return runCatching {
            JSONObject(trimmed).str("title").takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun legacyToId(legacy: String): String = when (legacy.lowercase()) {
        "me" -> Transcript.LEGACY_ME
        "them" -> Transcript.LEGACY_THEM
        else -> Transcript.LEGACY_UNKNOWN
    }

    /**
     * The JSON object inside a model reply. Despite json_object mode, some
     * models wrap it in a ``` fence or a line of prose; anything that isn't
     * plausibly one object yields null.
     */
    internal fun jsonObjectText(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val s = stripCodeFences(raw.trim())
        if (s.startsWith("{")) return s
        val start = s.indexOf('{')
        val end = s.lastIndexOf('}')
        return if (start >= 0 && end > start) s.substring(start, end + 1) else null
    }

    private fun stripCodeFences(s: String): String {
        if (!s.startsWith("```")) return s
        val firstNewline = s.indexOf('\n')
        if (firstNewline < 0) return s
        val withoutOpen = s.substring(firstNewline + 1)
        val closeIdx = withoutOpen.lastIndexOf("```")
        return if (closeIdx >= 0) withoutOpen.substring(0, closeIdx).trim() else withoutOpen
    }

    /**
     * org.json's optString turns a JSON null into the text "null", which
     * then showed up in the UI. Models do send null for unknown fields.
     */
    private fun JSONObject.str(key: String): String = if (isNull(key)) "" else optString(key)
}
