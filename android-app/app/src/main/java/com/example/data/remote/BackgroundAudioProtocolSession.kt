package com.example.data.remote

/** State guard for the single background /ws/analyze socket's audio lifecycle. */
class BackgroundAudioProtocolSession {
    enum class State { DISCONNECTED, CONNECTED, START_SENT, READY, END_SENT, FINAL_RESULT, FAILED }
    companion object { const val MAX_AUDIO_FRAME_BYTES = 160_000 }

    @Volatile var state: State = State.DISCONNECTED
        private set

    @Synchronized fun onSocketOpen() { if (state == State.DISCONNECTED) state = State.CONNECTED }

    @Synchronized
    fun sendStart(sendControl: () -> Boolean): Boolean {
        if (state != State.CONNECTED) return false
        if (!sendControl()) return false
        state = State.START_SENT
        return true
    }

    @Synchronized fun onSessionStarted() { if (state == State.START_SENT) state = State.READY }

    @Synchronized
    fun sendAudio(payload: ByteArray, sendBinary: (ByteArray) -> Boolean): Boolean =
        state == State.READY && payload.isNotEmpty() && payload.size <= MAX_AUDIO_FRAME_BYTES && sendBinary(payload)

    @Synchronized
    fun sendEnd(sendControl: () -> Boolean): Boolean {
        if (state != State.READY || !sendControl()) return false
        state = State.END_SENT
        return true
    }

    @Synchronized fun onFinalResult(): Boolean {
        if (state != State.END_SENT) return false
        state = State.FINAL_RESULT
        return true
    }
    @Synchronized fun onFailure() { state = State.FAILED }
}
