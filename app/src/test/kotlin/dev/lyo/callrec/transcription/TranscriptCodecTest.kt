// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.transcription

import com.google.common.truth.Truth.assertThat
import org.junit.Test

// org.json is an Android stub in JVM tests, so only the text extraction is covered here.
class TranscriptCodecTest {

    @Test fun `bare object passes through`() {
        assertThat(TranscriptCodec.jsonObjectText("  {\"a\":1}\n")).isEqualTo("{\"a\":1}")
    }

    @Test fun `code fence is stripped`() {
        assertThat(TranscriptCodec.jsonObjectText("```json\n{\"a\":1}\n```")).isEqualTo("{\"a\":1}")
    }

    @Test fun `object wrapped in prose is extracted`() {
        assertThat(TranscriptCodec.jsonObjectText("Here you go:\n{\"a\":{\"b\":2}}\nThanks"))
            .isEqualTo("{\"a\":{\"b\":2}}")
    }

    @Test fun `plain text and blanks yield null`() {
        assertThat(TranscriptCodec.jsonObjectText("just words")).isNull()
        assertThat(TranscriptCodec.jsonObjectText("} backwards {")).isNull()
        assertThat(TranscriptCodec.jsonObjectText("   ")).isNull()
        assertThat(TranscriptCodec.jsonObjectText(null)).isNull()
    }
}
