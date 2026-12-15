// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import android.content.Context
import android.util.Base64
import android.util.Base64OutputStream
import dev.lyo.callrec.R
import dev.lyo.callrec.core.L
import dev.lyo.callrec.settings.AppSettings
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Cloud speech-to-text through any OpenAI-compatible chat-completions
 * endpoint that accepts `input_audio` parts (Gemini, gpt-4o-audio, Groq,
 * OpenRouter, ...). Base URL, model and key are user-configured; the request
 * goes straight from the device to that endpoint.
 *
 * Not on-device: small local models were too inaccurate for Ukrainian, and
 * shipping a large one with every install was not an option.
 */
class CloudTranscriber(
    private val appContext: Context,
    private val settings: AppSettings,
) {

    /**
     * English name of the UI language (e.g. "Ukrainian"), used to steer the
     * generated title. Read from the resources configuration rather than
     * [Locale.getDefault] so a per-app language override is honoured.
     */
    private fun titleLanguage(): String {
        val locale = appContext.resources.configuration.locales[0] ?: Locale.getDefault()
        return locale.getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }
    }

    suspend fun transcribe(audioFile: File): String = withContext(Dispatchers.IO) {
        val baseUrl = settings.sttBaseUrl.first().trimEnd('/')
        val key = settings.sttApiKey.first()
        val model = settings.sttModel.first()
        require(key.isNotBlank()) {
            appContext.getString(R.string.transcribe_error_no_api_key)
        }

        // Send the actual container name. Gemini's OpenAI-compat layer
        // accepts wav/mp3/m4a/aac directly; OpenAI's official Realtime API
        // is stricter (wav/pcm16 only) — users hitting that should toggle
        // RecordingFormat=WAV in Settings.
        val format = when (audioFile.extension.lowercase()) {
            "m4a", "mp4" -> "m4a"
            "aac" -> "aac"
            "wav" -> "wav"
            else -> audioFile.extension.lowercase().ifEmpty { "wav" }
        }
        val url = URL("$baseUrl/chat/completions")
        L.i("STT", "POST host=${url.host} model=$model audio=${audioFile.length() / 1024}KB")

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 180_000
            // Streamed so heap use doesn't scale with recording length.
            setChunkedStreamingMode(0)
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { out -> writeStreamingPayload(out, model, audioFile, format) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            // Don't log response bodies at INFO — provider errors sometimes
            // echo a fragment of the bearer token. DEBUG only.
            L.d("STT", "code=$code body.len=${body.length}")
            if (code !in 200..299) {
                L.w("STT", "HTTP $code (body length=${body.length})")
                error("HTTP $code from ${url.host}")
            }
            parseTranscript(body)
        } finally {
            conn.disconnect()
        }
    }

    /** The server answered with 401 or 403: the address works, the key doesn't. */
    class KeyRejected : Exception()

    /**
     * Sends a real request the way [transcribe] does (same endpoint, model
     * and `input_audio` part), with half a second of silence instead of a
     * recording. Proves address, key, model and audio support in one go.
     * Returns the round trip in milliseconds; throws with a short reason.
     */
    suspend fun probe(): Long = withContext(Dispatchers.IO) {
        val baseUrl = settings.sttBaseUrl.first().trimEnd('/')
        val key = settings.sttApiKey.first()
        val model = settings.sttModel.first()
        require(key.isNotBlank()) { appContext.getString(R.string.transcribe_error_no_api_key) }

        val audio = JSONObject()
            .put("type", "input_audio")
            .put("input_audio", JSONObject().put("data", silentWavBase64()).put("format", "wav"))
        val text = JSONObject().put("type", "text").put("text", "This is a connection test. Reply with: OK")
        val root = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", JSONArray().put(audio).put(text))))

        val url = URL("$baseUrl/chat/completions")
        val started = System.nanoTime()
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 60_000
            setRequestProperty("Authorization", "Bearer $key")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            conn.outputStream.use { it.write(root.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() } ?: ""
            L.i("STT", "probe host=${url.host} model=$model code=$code")
            if (code == 401 || code == 403) throw KeyRejected()
            if (code !in 200..299) {
                val reason = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }
                    .getOrNull()?.take(120)?.ifBlank { null }
                error(reason?.let { "HTTP $code: $it" } ?: "HTTP $code")
            }
            // A 200 with choices is enough: thinking models may spend the
            // whole answer on reasoning and return no text for a test.
            val root = runCatching { JSONObject(body) }.getOrNull() ?: error("Response is not JSON")
            root.optJSONObject("error")?.let { err ->
                error(err.optString("message").take(120).ifBlank { "Provider returned an error" })
            }
            if (root.optJSONArray("choices")?.length() ?: 0 == 0) error("Response has no choices")
            (System.nanoTime() - started) / 1_000_000
        } finally {
            conn.disconnect()
        }
    }

    /** 0.5 s of 16 kHz mono 16-bit silence as a base64 WAV (about 21 KB). */
    private fun silentWavBase64(): String {
        val samples = 8_000
        val dataLen = samples * 2
        val buf = java.nio.ByteBuffer.allocate(44 + dataLen).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + dataLen).put("WAVE".toByteArray())
        buf.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(16_000).putInt(32_000)
            .putShort(2).putShort(16)
        buf.put("data".toByteArray()).putInt(dataLen)
        return Base64.encodeToString(buf.array(), Base64.NO_WRAP)
    }

    /** Writes the chat-completions JSON with the audio base64-streamed into it. */
    private fun writeStreamingPayload(
        out: OutputStream,
        model: String,
        audioFile: File,
        format: String,
    ) {
        // Build the JSON skeleton with a placeholder where audio bytes go,
        // then split the serialised string and stream the audio between the
        // halves. Lets us reuse JSONObject's escaping for the prompt without
        // hand-rolling encoder logic.
        val placeholder = "__AUDIO_PLACEHOLDER__"
        val audioPart = JSONObject()
            .put("type", "input_audio")
            .put(
                "input_audio",
                JSONObject()
                    .put("data", placeholder)
                    .put("format", format),
            )
        val textPart = JSONObject()
            .put("type", "text")
            .put("text", buildPrompt(titleLanguage()))
        val message = JSONObject()
            .put("role", "user")
            .put("content", JSONArray().put(audioPart).put(textPart))
        val root = JSONObject()
            .put("model", model)
            .put("messages", JSONArray().put(message))
            .put("response_format", JSONObject().put("type", "json_object"))

        val full = root.toString()
        val splitAt = full.indexOf(placeholder)
        check(splitAt > 0) { "JSON serialisation lost the audio placeholder" }
        val prefix = full.substring(0, splitAt).toByteArray(Charsets.UTF_8)
        val suffix = full.substring(splitAt + placeholder.length).toByteArray(Charsets.UTF_8)

        out.write(prefix)
        streamBase64(audioFile, out)
        out.write(suffix)
        out.flush()
    }

    private fun streamBase64(audioFile: File, out: OutputStream) {
        // NO_CLOSE: closing the encoder flushes the final padded group but
        // must leave the connection stream open for the JSON suffix.
        Base64OutputStream(out, Base64.NO_WRAP or Base64.NO_CLOSE).use { b64 ->
            audioFile.inputStream().use { it.copyTo(b64, CHUNK_BYTES) }
        }
    }

    companion object {
        private const val CHUNK_BYTES = 24 * 1024

        // No JSON-schema spec: providers implement it inconsistently, so the
        // shape is described in the prompt and json_object only enforces
        // well-formedness. The input is a mono mix with both sides levelled,
        // so diarization must rely on voice characteristics alone. Unnamed
        // speakers come back with an empty label; the UI localises those.
        private fun buildPrompt(titleLanguage: String): String = """
            Transcribe this audio recording. Detect the spoken language
            automatically (it may be Ukrainian, Russian, English, or a mix)
            and keep every utterance in the language it was spoken in. Do
            not translate.

            The audio is mono with the levels of both sides EQUALISED. There
            are no channel hints in the file, so tell speakers apart ONLY by
            the acoustic features of their voices (pitch / timbre / pace /
            manner).

            Identify EACH speaker separately:
            • If this is a phone call (typical phone-line sound, a dialogue
              between two people): exactly TWO speakers. id "ME" is the one
              who sounds closer and cleaner (the microphone side); id "THEM"
              is the other voice. Set label to the person's name if it is
              mentioned in the conversation, otherwise leave label empty.
            • If this is a regular recording with several voices: create a
              separate entry in speakers for EVERY distinct voice. ids are
              short tags "A", "B", "C"… Set label to the person's name if it
              is audible in the conversation, otherwise leave label empty.
            • Tone, pitch, pace and manner of speech are the main cues for
              telling voices apart. Do not mistake a change in volume or
              emotion of the same speaker for different people. A female and
              a male voice are almost always different ids.
            • Do NOT collapse the whole dialogue onto one speaker just because
              one voice is slightly clearer than the other. If you hear two
              distinct voice signatures, those are two people.

            The "title" field is a short description of what the recording is
            about (up to 60 characters), written in $titleLanguage, with no
            quotes and no emoji. Think of it as the name of a note. Examples
            (shown in English): "Talking with Olia about dinner", "Shopping
            list and plans", "Algorithms lecture, end of term". If the
            recording contains no speech, use the $titleLanguage equivalent
            of "No speech".

            The "summary" field is what the conversation was about, in
            $titleLanguage: one to three short plain sentences with the
            facts that matter later (who, what was decided, numbers, dates,
            places). Start with the substance, never with "The speakers
            discuss" or similar; e.g. "Meeting moved to Thursday 15:00 at
            the cafe on Podil; Olena brings the contract". Empty string if
            there is no speech or nothing worth summarising.

            The "action_items" field lists promises, tasks and agreed next
            steps, in $titleLanguage, each a short phrase that says who does
            what and when, if that was said (e.g. "Olia sends the contract
            by Friday"). Empty array if there are none; do not invent any.

            Return ONLY a JSON object of the following shape (no markdown
            fences):
            {
              "title": "Short description",
              "summary": "One to three sentences.",
              "action_items": ["Who does what and when"],
              "language": "uk",
              "duration_sec": 142.5,
              "speakers": [
                {"id": "A", "label": ""},
                {"id": "B", "label": "Olia"}
              ],
              "segments": [
                {
                  "start": 0.0,
                  "end": 3.2,
                  "speaker_id": "A",
                  "text": "<utterance verbatim, in the spoken language>",
                  "tone": "friendly",
                  "non_speech": ["laugh"]
                }
              ]
            }

            Rules:
            • title is required and must not be empty.
            • speakers and segments must agree: every speaker_id must exist in
              speakers.
            • "language" is the ISO 639-1 code of the dominant spoken language.
            • Split into utterances. Merge short consecutive utterances of the
              same speaker if they are on the same topic.
            • non_speech: only noticeable sounds (laugh, sigh, cough, pause,
              background_music, background_voice).
            • tone: friendly|tense|neutral|excited|sad|angry|questioning or
              null.
            • Do not invent text. If a passage is unintelligible, write
              "[inaudible]".
            • No comments or headings outside the JSON — only the object
              itself.
        """.trimIndent()
    }

    private fun parseTranscript(body: String): String {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: error("Response is not JSON")
        // OpenRouter and some proxies report upstream failures as HTTP 200
        // with an `error` object instead of choices.
        root.optJSONObject("error")?.let { err ->
            error(err.optString("message").take(200).ifBlank { "Provider returned an error" })
        }
        val msg = root.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")
            ?: error("Response has no choices")
        // Some providers return content as a string, others as a list of parts.
        val text = when (val c = msg.opt("content")) {
            is String -> c

            is JSONArray -> buildString {
                for (i in 0 until c.length()) {
                    val part = c.optJSONObject(i) ?: continue
                    if (part.optString("type") == "text") append(part.optString("text"))
                }
            }

            else -> error("Unrecognised content format")
        }.trim()
        if (text.isEmpty()) error("Empty transcript in response")
        return text
    }
}
