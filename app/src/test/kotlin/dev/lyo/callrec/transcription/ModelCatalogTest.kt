// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ModelCatalogTest {
    private val openRouter = """
        {"data":[
          {"id":"openai/gpt-x","name":"OpenAI: GPT X","created":30,
           "architecture":{"input_modalities":["text","audio"]},"pricing":{"prompt":"0.000008"}},
          {"id":"google/gemini-a","name":"Google: Gemini A","created":10,
           "architecture":{"input_modalities":["text","audio"]},"pricing":{"prompt":"0.0000003","audio":"0.0000005"}},
          {"id":"google/gemini-a:batch","name":"batch","created":10,
           "architecture":{"input_modalities":["audio"]}},
          {"id":"google/gemini-b","name":"Google: Gemini B","created":20,
           "architecture":{"input_modalities":["text","audio"]},"pricing":{"prompt":"0"}},
          {"id":"x/text-only","name":"Text","created":99,
           "architecture":{"input_modalities":["text"]}}
        ]}
    """.trimIndent()

    @Test fun `keeps audio models, Google first then newest, drops batch`() {
        val ids = ModelCatalog.parse(openRouter).map { it.id }
        assertThat(ids).containsExactly("google/gemini-b", "google/gemini-a", "openai/gpt-x").inOrder()
    }

    @Test fun `audio price wins over prompt price, per million`() {
        val a = ModelCatalog.parse(openRouter).first { it.id == "google/gemini-a" }
        assertThat(a.pricePerMillion).isWithin(1e-9).of(0.5)
    }

    @Test fun `plain OpenAI-compatible list keeps Gemini chat models`() {
        val json = """{"data":[{"id":"models/gemini-2.5-flash"},{"id":"models/text-embedding-004"},
            {"id":"models/gemini-embedding-001"},{"id":"models/gemini-2.5-flash-image"}]}"""
        assertThat(ModelCatalog.parse(json).map { it.id }).containsExactly("gemini-2.5-flash")
    }
}
