package com.example.services.audio

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

object AudioFileUtils {

    /**
     * Converts raw 16-bit PCM bytes into a standard RIFF/WAVE byte array with header.
     */
    fun createWavBytes(pcmData: ByteArray, sampleRate: Int = 16000, numChannels: Int = 1): ByteArray {
        val bitsPerSample = 16
        val byteRate = sampleRate * numChannels * (bitsPerSample / 8)
        val blockAlign = numChannels * (bitsPerSample / 8)
        val totalDataLen = pcmData.size
        val totalAudioLen = totalDataLen + 36

        val header = ByteBuffer.allocate(44).apply {
            order(ByteOrder.LITTLE_ENDIAN)
            // RIFF chunk
            put('R'.code.toByte())
            put('I'.code.toByte())
            put('F'.code.toByte())
            put('F'.code.toByte())
            putInt(totalAudioLen)
            put('W'.code.toByte())
            put('A'.code.toByte())
            put('V'.code.toByte())
            put('E'.code.toByte())

            // fmt subchunk
            put('f'.code.toByte())
            put('m'.code.toByte())
            put('t'.code.toByte())
            put(' '.code.toByte())
            putInt(16) // SubChunk1Size for PCM
            putShort(1.toShort()) // AudioFormat = 1 (PCM)
            putShort(numChannels.toShort())
            putInt(sampleRate)
            putInt(byteRate)
            putShort(blockAlign.toShort())
            putShort(bitsPerSample.toShort())

            // data subchunk
            put('d'.code.toByte())
            put('a'.code.toByte())
            put('t'.code.toByte())
            put('a'.code.toByte())
            putInt(totalDataLen)
        }.array()

        val output = ByteArrayOutputStream(44 + pcmData.size)
        output.write(header)
        output.write(pcmData)
        return output.toByteArray()
    }

    /**
     * Writes raw 16-bit PCM bytes to a WAV file in the cache directory.
     */
    fun writePcmToWavFile(context: Context, pcmData: ByteArray, filename: String = "analysis_audio.wav", sampleRate: Int = 16000): File {
        val wavBytes = createWavBytes(pcmData, sampleRate = sampleRate)
        val file = File(context.cacheDir, filename)
        FileOutputStream(file).use { fos ->
            fos.write(wavBytes)
            fos.flush()
        }
        return file
    }

    /**
     * Generates a realistic synthetic voice audio file for testing or when mic is unavailable.
     * Contains speech-like formant harmonics (150Hz fundamental, 300Hz, 800Hz formants) with modulation.
     */
    fun createSampleWavFile(
        context: Context,
        filename: String = "sample_recording.wav",
        durationSeconds: Double = 3.5,
        sampleRate: Int = 16000
    ): File {
        val numSamples = (sampleRate * durationSeconds).toInt()
        val byteBuffer = ByteBuffer.allocate(numSamples * 2).apply {
            order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until numSamples) {
                val t = i.toDouble() / sampleRate
                // Speech-like formant frequency combination
                val f0 = 160.0 // Fundamental voice pitch
                val f1 = 700.0 // First formant (vowel resonance)
                val f2 = 1800.0 // Second formant
                // Syllabic amplitude modulation (approx 4Hz syllables)
                val env = 0.5 + 0.4 * sin(2.0 * PI * 4.0 * t)
                val signal = (0.5 * sin(2.0 * PI * f0 * t) +
                        0.3 * sin(2.0 * PI * f1 * t) +
                        0.2 * sin(2.0 * PI * f2 * t)) * env

                val sampleValue = (signal * 16000.0).toInt().coerceIn(-32767, 32767).toShort()
                putShort(sampleValue)
            }
        }

        return writePcmToWavFile(context, byteBuffer.array(), filename = filename, sampleRate = sampleRate)
    }
}
