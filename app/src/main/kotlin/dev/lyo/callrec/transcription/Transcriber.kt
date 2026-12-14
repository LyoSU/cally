// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import android.content.Context
import android.util.Base64
import dev.lyo.callrec.R
import dev.lyo.callrec.core.L
import dev.lyo.callrec.di.AppContainer
import dev.lyo.callrec.settings.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Cloud-based speech-to-text using any OpenAI-compatible chat-completions
 * endpoint that accepts `input_audio` content parts (Gemini, OpenAI gpt-4o-
 * audio, Groq, OpenRouter that proxies any of those, etc.).
 *
 * Default config points at OpenRouter with `gemini-3.1-flash-lite-preview` —
 * the user can override base URL / model / API key in Settings. We never
 * proxy; the request goes straight from the device to whichever endpoint the
 * user configured.
 *
 * Whisper.cpp local was tried first but `tiny` model's Ukrainian accuracy
 * was too low to be useful, and shipping `medium` (~1.4 GB) on every
 * install was a non-starter.
 */
interface Transcriber {
    suspend fun transcribe(audioFile: File): String
}

object TranscriberFactory {
    fun create(container: AppContainer): Transcriber =
        CloudTranscriber(container.appContext, container.settings)
}

private class CloudTranscriber(
    private val appContext: Context,
    private val settings: AppSettings,
) : Transcriber {

    /**
     * English name of the UI language (e.g. "Ukrainian"), used to steer the
     * generated title. Read from the resources configuration rather than
     * [Locale.getDefault] so a per-app language override is honoured.
     */
    private fun titleLanguage(): String {
        val locale = appContext.resources.configuration.locales[0] ?: Locale.getDefault()
        return locale.getDisplayLanguage(Locale.ENGLISH).ifBlank { "English" }
    }

    override suspend fun transcribe(audioFile: File): String = withContext(Dispatchers.IO) {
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
        L.i("STT", "POST host=${url.host} model=$model audio=${audioFile.length()/1024}KB")

        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 30_000
            readTimeout = 180_000
            // Stream the request body — earlier code did
            // `Base64.encode(file.readBytes(), …)` which doubles a multi-MB
            // file in memory before the JSON write. With chunked streaming
            // peak heap stays around ~64 KB regardless of audio length.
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

    /**
     * Build and stream the chat-completions JSON envelope around a base64
     * audio payload. The audio is read in 24 KB chunks, base64-encoded into
     * 32 KB output blocks, and written through the connection without ever
     * holding the full file in memory.
     */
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
            .put("input_audio", JSONObject()
                .put("data", placeholder)
                .put("format", format))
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

    /**
     * Read [audioFile] in 3-byte-aligned chunks and write base64-encoded
     * output to [out]. The 3-byte alignment is required for incremental
     * base64: a chunk that isn't a multiple of 3 produces padding that, when
     * concatenated with the next chunk, no longer decodes correctly. We use
     * `NO_WRAP | NO_PADDING` and only allow the FINAL chunk to introduce
     * padding bytes.
     */
    private fun streamBase64(audioFile: File, out: OutputStream) {
        val chunk = ByteArray(CHUNK_BYTES) // 24 KB → 32 KB base64
        BufferedInputStream(audioFile.inputStream(), CHUNK_BYTES).use { input ->
            var pending: ByteArray? = null
            while (true) {
                val n = input.read(chunk)
                if (n <= 0) break
                if (pending != null) {
                    // Previous read wasn't 3-aligned — emit it now (no padding)
                    // because we have more data following.
                    out.write(Base64.encode(pending, Base64.NO_WRAP or Base64.NO_PADDING))
                    pending = null
                }
                val rem = n % 3
                val aligned = n - rem
                if (aligned > 0) {
                    out.write(Base64.encode(chunk, 0, aligned, Base64.NO_WRAP or Base64.NO_PADDING))
                }
                if (rem > 0) {
                    // Defer the trailing 1-2 bytes; if it turns out to be the
                    // last read, we'll emit them with padding below.
                    pending = chunk.copyOfRange(aligned, n)
                }
            }
            // EOF — flush any tail with proper padding so the decoder closes.
            if (pending != null) {
                out.write(Base64.encode(pending, Base64.NO_WRAP))
            }
        }
    }

    companion object {
        private const val CHUNK_BYTES = 24 * 1024
        // Per-utterance schema. We DON'T pass a JSON schema spec — providers
        // implement it inconsistently — but we describe it precisely in the
        // prompt and let response_format=json_object enforce well-formedness.
        //
        // Multi-speaker diarization: model emits a `speakers` list once and
        // segments reference it by `speaker_id`. We feed a mono mix (Gemini
        // auto-downmixes anything else per their docs) with per-side levels
        // already balanced by the recorder — so diarization rests on voice
        // characteristics alone (tone / pitch / timbre / cadence). For voice
        // memos with several people present the model can lift names from
        // the conversation itself ("Hi Olia!" → speaker B label "Olia").
        // Unnamed speakers come back with an empty label and the UI fills in
        // a localized "Me" / "Other party" / "Speaker N".
        // Title/summary follows the UI locale so it reads naturally next to
        // the rest of the app; the transcript text itself stays verbatim in
        // whatever language was spoken.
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

            Return ONLY a JSON object of the following shape (no markdown
            fences):
            {
              "title": "Short description",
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
        val root = JSONObject(body)
        val choices = root.optJSONArray("choices") ?: error("Response has no choices")
        if (choices.length() == 0) error("Response has empty choices")
        val msg = choices.getJSONObject(0).optJSONObject("message") ?: error("No message in choices[0]")
        // Some providers return content as string, others as list of parts.
        return when (val c = msg.opt("content")) {
            is String -> c.trim()
            is JSONArray -> {
                val sb = StringBuilder()
                for (i in 0 until c.length()) {
                    val part = c.getJSONObject(i)
                    if (part.optString("type") == "text") sb.append(part.optString("text"))
                }
                sb.toString().trim()
            }
            else -> error("Unrecognised content format")
        }
    }
}
