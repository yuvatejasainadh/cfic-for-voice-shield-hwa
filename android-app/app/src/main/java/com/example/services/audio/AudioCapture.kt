package com.example.services.audio

import kotlinx.coroutines.flow.StateFlow

interface AudioCapture {
    val isRecording: StateFlow<Boolean>
    val amplitudeLevel: StateFlow<Float>

    fun start()
    fun stop()
    fun pause()
    fun resume()
}
