package fr.nekotv

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tanh

/**
 * "Égaliseur de volume": brings quiet dialogue up and loud scenes (explosions, heavy bass,
 * music) down to one comfortable, loud level, without clipping.
 *
 * 1. Leveller: slow RMS detector → gain towards [TARGET_DB], from -[MAX_CUT_DB] to +[MAX_BOOST_DB].
 *    Cuts quickly (150 ms) when a scene gets loud, raises slowly (1,5 s) so nothing pumps.
 *    Below the gate (silence, room noise) the boost relaxes instead of amplifying hiss.
 * 2. Peak limiter: block-wise, instant attack, 120 ms release, ceiling -1 dBFS.
 * 3. Soft clip above 0.9 as a last safety: output never exceeds full scale.
 *
 * Pure arithmetic on interleaved float samples; computes its gain once per 32-frame block and
 * interpolates, so it costs little on a projector's CPU.
 */
internal class AudioLeveler(private val sampleRate: Int, private val channels: Int) {
    private var meanSquare = dbToPower(TARGET_DB)
    private var levelGain = 1f
    private var limiterGain = 1f

    private val detectorCoeff = timeCoeff(0.4f, BLOCK)
    private val cutCoeff = timeCoeff(0.15f, BLOCK)
    private val raiseCoeff = timeCoeff(1.5f, BLOCK)
    private val gateCoeff = timeCoeff(0.8f, BLOCK)
    private val limiterRelease = timeCoeff(0.12f, BLOCK)

    private fun timeCoeff(seconds: Float, frames: Int) = exp(-frames / (seconds * sampleRate)).toFloat()

    /** Processes [frames] interleaved frames of [samples] in place. */
    fun process(samples: FloatArray, frames: Int) {
        var start = 0
        while (start < frames) {
            val count = min(BLOCK, frames - start)
            val from = start * channels
            val to = (start + count) * channels
            var sum = 0.0
            var peak = 0f
            for (i in from until to) { val s = samples[i]; sum += s * s; peak = max(peak, abs(s)) }
            val blockPower = (sum / (to - from)).toFloat()
            meanSquare = detectorCoeff * meanSquare + (1 - detectorCoeff) * blockPower

            val levelDb = powerToDb(meanSquare)
            val wanted = if (levelDb < GATE_DB) min(levelGain, dbToGain(GATE_BOOST_DB))
                else dbToGain((TARGET_DB - levelDb).coerceIn(-MAX_CUT_DB, MAX_BOOST_DB))
            val previousGain = levelGain * limiterGain
            val coeff = when { levelDb < GATE_DB -> gateCoeff; wanted < levelGain -> cutCoeff; else -> raiseCoeff }
            levelGain = coeff * levelGain + (1 - coeff) * wanted

            val projected = peak * levelGain
            limiterGain = if (projected * limiterGain > CEILING) CEILING / projected
                else min(1f, limiterRelease * limiterGain + (1 - limiterRelease))
            val nextGain = levelGain * limiterGain

            // Ramp across the block, but never above the limiter's need at the block's end.
            val startGain = min(previousGain, if (projected > 0f) CEILING / peak else previousGain).coerceAtLeast(0f)
            for (frame in 0 until count) {
                val g = startGain + (nextGain - startGain) * (frame + 1) / count
                val base = (start + frame) * channels
                for (c in 0 until channels) samples[base + c] = softClip(samples[base + c] * g)
            }
            start += count
        }
    }

    companion object {
        const val BLOCK = 32
        const val TARGET_DB = -16f
        const val MAX_BOOST_DB = 20f
        const val MAX_CUT_DB = 14f
        const val GATE_DB = -55f
        const val GATE_BOOST_DB = 6f
        const val CEILING = 0.89f // -1 dBFS

        fun dbToGain(db: Float) = 10f.pow(db / 20f)
        fun dbToPower(db: Float) = 10f.pow(db / 10f)
        fun powerToDb(power: Float) = 10f * log10(max(power, 1e-10f))
        fun rmsDb(samples: FloatArray) = powerToDb((samples.fold(0.0) { a, s -> a + s * s } / samples.size.coerceAtLeast(1)).toFloat())

        /** Transparent below 0.9, smoothly approaches 1.0 above it. */
        fun softClip(x: Float): Float {
            val a = abs(x)
            if (a <= 0.9f) return x
            val shaped = 0.9f + 0.1f * tanh((a - 0.9f) / 0.1f)
            return if (x < 0) -shaped else shaped
        }
    }
}

/** Media3 wrapper: 16-bit and float PCM; inactive for encoded passthrough or when disabled. */
@UnstableApi
internal class AudioLevelerProcessor(private val enabled: Boolean) : BaseAudioProcessor() {
    private var leveler: AudioLeveler? = null
    private var scratch = FloatArray(0)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (!enabled || inputAudioFormat.channelCount <= 0 ||
            inputAudioFormat.encoding != C.ENCODING_PCM_16BIT && inputAudioFormat.encoding != C.ENCODING_PCM_FLOAT)
            return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun onFlush() {
        // New format or seek: restart from a neutral gain rather than a stale one.
        leveler = if (inputAudioFormat.sampleRate > 0) AudioLeveler(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) else null
    }

    override fun onReset() { leveler = null }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val format = inputAudioFormat
        val level = leveler ?: AudioLeveler(format.sampleRate, format.channelCount).also { leveler = it }
        val input = inputBuffer.order(ByteOrder.nativeOrder())
        val float = format.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (float) 4 else 2
        val samples = input.remaining() / bytesPerSample
        val frames = samples / format.channelCount
        val used = frames * format.channelCount
        if (scratch.size < used) scratch = FloatArray(used)
        for (i in 0 until used) scratch[i] = if (float) input.getFloat() else input.getShort() / 32768f
        input.position(input.limit())
        level.process(scratch, frames)
        val out = replaceOutputBuffer(used * bytesPerSample)
        for (i in 0 until used) {
            if (float) out.putFloat(scratch[i])
            else out.putShort((scratch[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort())
        }
        out.flip()
    }
}
