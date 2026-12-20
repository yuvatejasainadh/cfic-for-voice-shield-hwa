package com.example.services.audio

import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

object AudioPcmNormalizer {
    private const val TAG = "VoiceShield"
    private const val TARGET_SAMPLE_RATE = 16000

    /**
     * Normalizes PCM data to 16000 Hz, 1 channel, 16-bit signed.
     */
    fun normalize(
        inputPcm: ByteArray,
        sourceSampleRate: Int,
        sourceChannels: Int
    ): ByteArray {
        if (inputPcm.isEmpty()) return inputPcm

        // 1. Convert ByteArray to ShortArray (16-bit PCM)
        val inputShorts = ShortArray(inputPcm.size / 2)
        ByteBuffer.wrap(inputPcm).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(inputShorts)

        // 2. Downmix to Mono if necessary
        val monoShorts = if (sourceChannels > 1) {
            downmixToMono(inputShorts, sourceChannels)
        } else {
            inputShorts
        }

        // 3. Resample to 16000 Hz if necessary
        val resampledShorts = if (sourceSampleRate != TARGET_SAMPLE_RATE) {
            resample(monoShorts, sourceSampleRate, TARGET_SAMPLE_RATE)
        } else {
            monoShorts
        }

        // 4. Convert back to ByteArray
        val outputBytes = ByteBuffer.allocate(resampledShorts.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        for (s in resampledShorts) {
            outputBytes.putShort(s)
        }
        return outputBytes.array()
    }

    private fun downmixToMono(input: ShortArray, channels: Int): ShortArray {
        val outputSize = input.size / channels
        val output = ShortArray(outputSize)
        for (i in 0 until outputSize) {
            var sum = 0
            for (c in 0 until channels) {
                sum += input[i * channels + c]
            }
            output[i] = (sum / channels).toShort()
        }
        return output
    }

    private fun resample(input: ShortArray, sourceRate: Int, targetRate: Int): ShortArray {
        if (sourceRate == targetRate) return input
        
        val ratio = targetRate.toDouble() / sourceRate.toDouble()
        val outputSize = (input.size * ratio).roundToInt()
        val output = ShortArray(outputSize)
        
        for (i in 0 until outputSize) {
            val sourceIdx = i / ratio
            val index = sourceIdx.toInt()
            val fraction = sourceIdx - index
            
            if (index >= input.size - 1) {
                output[i] = input[input.size - 1]
            } else {
                // Linear interpolation
                val s1 = input[index].toInt()
                val s2 = input[index + 1].toInt()
                output[i] = (s1 + fraction * (s2 - s1)).toInt().toShort()
            }
        }
        return output
    }
}
