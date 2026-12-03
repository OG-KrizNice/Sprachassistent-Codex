package de.kriz.sprachassistent

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Resamples mono PCM16 across decoder buffers, averaging samples over each output interval. */
internal class PcmResampler(private val sourceRate: Int, private val targetRate: Int) {
    private var accumulated = 0L
    private var filled = 0
    private val antiAlias = if (sourceRate > targetRate && targetRate > 0) {
        val cutoff = targetRate * 0.43
        listOf(LowPass(sourceRate, cutoff, 0.5411961), LowPass(sourceRate, cutoff, 1.306563))
    } else emptyList()

    init {
        require(sourceRate > 0 && targetRate > 0)
    }

    fun convert(pcm: ByteArray): ByteArray {
        require(pcm.size % Short.SIZE_BYTES == 0)
        if (sourceRate == targetRate) return pcm

        val input = ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN)
        val outputSize = (filled + (pcm.size / Short.SIZE_BYTES).toLong() * targetRate) / sourceRate
        val output = ByteBuffer.allocate(Math.toIntExact(outputSize * Short.SIZE_BYTES))
            .order(ByteOrder.LITTLE_ENDIAN)
        while (input.hasRemaining()) {
            var filtered = input.short.toDouble()
            for (section in antiAlias) filtered = section.process(filtered)
            val sample = filtered.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            var remaining = targetRate
            while (remaining > 0) {
                val weight = minOf(remaining, sourceRate - filled)
                accumulated += sample.toLong() * weight
                filled += weight
                remaining -= weight
                if (filled == sourceRate) {
                    output.putShort((accumulated / sourceRate).toShort())
                    accumulated = 0
                    filled = 0
                }
            }
        }
        return output.array()
    }
}

/** One section of the Butterworth low-pass before decimation. Filter state spans decoder buffers. */
private class LowPass(sampleRate: Int, cutoff: Double, quality: Double) {
    private val angle = 2 * PI * cutoff / sampleRate
    private val alpha = sin(angle) / (2 * quality)
    private val cosine = cos(angle)
    private val a0 = 1 + alpha
    private val b0 = (1 - cosine) / (2 * a0)
    private val b1 = 2 * b0
    private val a1 = -2 * cosine / a0
    private val a2 = (1 - alpha) / a0
    private var delay1 = 0.0
    private var delay2 = 0.0

    fun process(input: Double): Double {
        val output = b0 * input + delay1
        delay1 = b1 * input - a1 * output + delay2
        delay2 = b0 * input - a2 * output
        return output
    }
}
