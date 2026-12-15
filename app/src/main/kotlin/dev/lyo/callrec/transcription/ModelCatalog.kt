// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A model the configured server offers that can take audio input. */
data class ModelInfo(
    val id: String,
    val name: String,
    /** USD per million input audio tokens; null when the server doesn't say. */
    val pricePerMillion: Double?,
    val created: Long,
) {
    val isGoogle: Boolean get() = id.contains("gemini") || id.startsWith("google/") || id.startsWith("~google/")
}

/**
 * Lists audio-capable models from the user's own server (`GET {base}/models`).
 * Same host and key as transcription itself, so no new network destination.
 *
 * OpenRouter-style lists carry `architecture.input_modalities`; plain
 * OpenAI-compatible lists (for example Gemini's) don't, so there we keep the
 * Gemini models, which all accept audio.
 */
object ModelCatalog {

    suspend fun fetch(baseUrl: String, apiKey: String): List<ModelInfo> = withContext(Dispatchers.IO) {
        val conn = (URL("${baseUrl.trimEnd('/')}/models").openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            val code = conn.responseCode
            check(code in 200..299) { "HTTP $code" }
            parse(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    internal fun parse(json: String): List<ModelInfo> {
        val data = Json.parseToJsonElement(json).jsonObject["data"] as? JsonArray ?: return emptyList()
        val out = ArrayList<ModelInfo>(data.size)
        for (el in data) {
            val m = el as? JsonObject ?: continue
            val id = m.str("id").orEmpty().removePrefix("models/")
            // Batch variants only work through the batch API, not chat completions.
            if (id.isBlank() || id.endsWith(":batch")) continue
            val modalities = (m["architecture"] as? JsonObject)?.get("input_modalities") as? JsonArray
            val audio = if (modalities != null) {
                modalities.any { it.jsonPrimitive.contentOrNull == "audio" }
            } else {
                id.contains("gemini") && !id.contains("embedding") && !id.contains("image")
            }
            if (!audio) continue
            val pricing = m["pricing"] as? JsonObject
            val perToken = pricing?.str("audio")?.toDoubleOrNull() ?: pricing?.str("prompt")?.toDoubleOrNull()
            out += ModelInfo(
                id = id,
                name = m.str("name") ?: m.str("display_name") ?: id,
                pricePerMillion = perToken?.let { it * 1_000_000 },
                created = (m["created"])?.jsonPrimitive?.longOrNull ?: 0L,
            )
        }
        return out.sortedWith(compareByDescending<ModelInfo> { it.isGoogle }.thenByDescending { it.created })
    }

    private fun JsonObject.str(key: String): String? = (this[key] as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull?.ifBlank { null }
}
