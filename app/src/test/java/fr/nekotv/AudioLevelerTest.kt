package fr.nekotv

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioLevelerTest {
    private val rate = 48_000
    private fun tone(seconds: Float, amplitude: Float, hz: Float = 440f): FloatArray {
        val frames = (seconds * rate).toInt()
        return FloatArray(frames * 2) { i -> amplitude * sin(2 * PI * hz * (i / 2) / rate).toFloat() }
    }
    private fun run(leveler: AudioLeveler, samples: FloatArray) = samples.also { leveler.process(it, it.size / 2) }
    private fun tail(samples: FloatArray, seconds: Float) = samples.copyOfRange(samples.size - (seconds * rate * 2).toInt(), samples.size)

    @Test fun quietDialogueIsRaisedClearly() {
        val leveler = AudioLeveler(rate, 2)
        val input = tone(6f, 0.012f) // ≈ -41 dBFS RMS
        val before = AudioLeveler.rmsDb(tail(input.copyOf(), 1f))
        val after = AudioLeveler.rmsDb(tail(run(leveler, input), 1f))
        assertTrue("$before → $after", after - before >= 18f)
    }

    @Test fun loudBassIsBroughtDownWithoutClipping() {
        val leveler = AudioLeveler(rate, 2)
        val out = run(leveler, tone(4f, 0.98f, 50f)) // ≈ -3 dBFS RMS, heavy bass
        assertTrue(out.all { abs(it) <= 1f })
        assertTrue(AudioLeveler.rmsDb(tail(out, 1f)) <= AudioLeveler.TARGET_DB + 2f)
    }

    @Test fun explosionAfterQuietSceneNeverSaturates() {
        val leveler = AudioLeveler(rate, 2)
        run(leveler, tone(5f, 0.01f))
        val boom = run(leveler, tone(1f, 1f, 80f))
        val peak = boom.maxOf { abs(it) }
        assertTrue("peak $peak", peak <= 1f)
        // Almost every sample stays under the -1 dBFS ceiling (soft clip only on the rare edge).
        assertTrue(boom.count { abs(it) > AudioLeveler.CEILING + 0.01f } < boom.size / 1000)
    }

    @Test fun silenceIsNotPumpedIntoHiss() {
        val leveler = AudioLeveler(rate, 2)
        val out = run(leveler, tone(6f, 0.0005f)) // ≈ -69 dBFS noise floor
        assertTrue(AudioLeveler.rmsDb(tail(out, 1f)) < -55f)
    }
}
