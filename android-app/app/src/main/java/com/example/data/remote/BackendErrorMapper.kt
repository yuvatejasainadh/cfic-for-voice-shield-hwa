package com.example.data.remote

internal object BackendErrorMapper {
    fun parse(type: String, status: String, error: String?, message: String?, errorCode: String?, detail: String?): WebSocketEvent.Error? {
        if (type != "error" && status != "error" && status != "failed") return null
        val code = errorCode?.takeIf { it.isNotBlank() }
        val usefulDetail = detail?.takeIf { it.isNotBlank() }
        val userMessage = error?.takeIf { it.isNotBlank() }
            ?: message?.takeIf { it.isNotBlank() }
            ?: usefulDetail
            ?: "Unified WSS analysis error"
        return WebSocketEvent.Error(userMessage, code, usefulDetail)
    }
}
