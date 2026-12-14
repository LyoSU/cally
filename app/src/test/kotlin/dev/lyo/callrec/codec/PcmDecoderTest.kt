// SPDX-License-Identifier: GPL-3.0-or-later
package dev.lyo.callrec.codec

import com.google.common.truth.Truth.assertThat
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PcmDecoderTest {

    @get:Rule val tmp = TemporaryFolder()

    private fun wav(name: String, sampleRate: Int, channels: Int, samples: ShortArray): File {
        val pcm = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { pcm.putShort(it) }
        return File(tmp.root, "$name.wav").apply {
            writeBytes(AudioMixer.wavHeader(sampleRate, channels, samples.size * 2) + pcm.array())
        }
    }

    private fun decodeAll(f: File): ShortArray {
        val out = ArrayList<Short>()
        PcmDecoder.streamMono(f) { s, n -> for (i in 0 until n) out += s[i] }
        return out.toShortArray()
    }

    @Test fun `probe reads sample rate and mono count from wav header`() {
        val f = wav("p", 8_000, 2, ShortArray(200))
        assertThat(PcmDecoder.probe(f)).isEqualTo(PcmDecoder.Info(8_000, 100))
    }

    @Test fun `mono wav streams verbatim across buffer boundaries`() {
        val src = ShortArray(20_000) { (it - 10_000).toShort() }
        val f = wav("m", 16_000, 1, src)
        assertThat(PcmDecoder.streamMono(f) { _, _ -> }).isEqualTo(src.size)
        assertThat(decodeAll(f)).isEqualTo(src)
    }

    @Test fun `stereo wav is averaged to mono`() {
        val frames = 9_000
        val src = ShortArray(frames * 2) { if (it % 2 == 0) 1000 else -3000 }
        val out = decodeAll(wav("s", 16_000, 2, src))
        assertThat(out.size).isEqualTo(frames)
        assertThat(out.all { it == (-1000).toShort() }).isTrue()
    }

    @Test fun `non wav garbage returns null instead of throwing`() {
        val f = File(tmp.root, "junk.wav").apply { writeBytes(ByteArray(64)) }
        assertThat(PcmDecoder.streamMono(f) { _, _ -> }).isNull()
        assertThat(PcmDecoder.probe(f)).isNull()
    }

    @Test fun `stereo mix pans and truncates to the shorter side`() {
        val up = wav("up", 8_000, 1, ShortArray(12_000) { 4000 })
        val dn = wav("dn", 8_000, 1, ShortArray(10_000) { -800 })
        val out = File(tmp.root, "export/mix.wav")

        assertThat(AudioMixer.mixToStereoWav(up, dn, out)).isEqualTo(out)
        val bytes = out.readBytes()
        val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        assertThat(bb.getShort(22).toInt()).isEqualTo(2)
        assertThat(bb.getInt(24)).isEqualTo(8_000)
        assertThat(bb.getInt(40)).isEqualTo(10_000 * 4)
        assertThat(bytes.size).isEqualTo(44 + 10_000 * 4)
        // L = .75 up + .25 dn, R = .25 up + .75 dn
        assertThat(bb.getShort(44).toInt()).isEqualTo(2800)
        assertThat(bb.getShort(46).toInt()).isEqualTo(400)
        assertThat(File(out.path + ".part").exists()).isFalse()
        assertThat(File(out.path + ".up.pcm").exists()).isFalse()
    }

    @Test fun `stt mix levels each side before summing`() {
        val up = wav("u3", 16_000, 1, ShortArray(5_000) { 4000 })
        val dn = wav("d3", 16_000, 1, ShortArray(5_000) { 400 })
        val out = File(tmp.root, "stt.wav")

        assertThat(AudioMixer.mixNormalizedMonoForStt(up, dn, out)).isEqualTo(out)
        val bb = ByteBuffer.wrap(out.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertThat(bb.getShort(22).toInt()).isEqualTo(1)
        assertThat(bb.getInt(40)).isEqualTo(5_000 * 2)
        // up: gain 4128/4000 → 4128; dn: gain capped at 8 → 3200
        assertThat(bb.getShort(44).toInt()).isIn(7327..7328)
    }

    @Test fun `failed mix leaves no output behind`() {
        val up = wav("up2", 16_000, 1, ShortArray(100))
        val missing = File(tmp.root, "missing.wav")
        val out = File(tmp.root, "mix2.wav")
        assertThat(AudioMixer.mixToStereoWav(up, missing, out)).isNull()
        assertThat(tmp.root.list()!!.toList()).containsExactly("up2.wav")
    }

    @Test fun `waveform peaks land in the matching bins`() = runTest {
        val src = ShortArray(1_000).also {
            it[0] = 16_384
            it[999] = -32_768
        }
        val bins = Waveform.buildBins(wav("w", 16_000, 1, src), binCount = 10)!!
        assertThat(bins[0]).isEqualTo(0.5f)
        assertThat(bins[9]).isEqualTo(1f)
        assertThat(bins.slice(1..8).all { it == 0f }).isTrue()
    }
}
