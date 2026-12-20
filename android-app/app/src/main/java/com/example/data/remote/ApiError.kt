package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

object ApiErrorParser {

    private val moshi = Moshi.Builder()
        .add(KotlinJsonAdapterFactory())
        .build()

    fun parseError(errorBody: String?, statusCode: Int): String {
        if (errorBody.isNullOrBlank()) {
            return getDefaultMessageForStatusCode(statusCode)
        }

        try {
            val json = JSONObject(errorBody)
            if (json.has("detail")) {
                val detailObj = json.get("detail")
                when (detailObj) {
                    is JSONObject -> {
                        val message = detailObj.optString("message")
                        val code = detailObj.optString("code")
                        if (message.isNotBlank()) {
                            return message
                        } else if (code.isNotBlank()) {
                            return "Error ($code)"
                        }
                    }
                    is String -> {
                        if (detailObj.isNotBlank()) {
                            return detailObj
                        }
                    }
                    is org.json.JSONArray -> {
                        val errors = mutableListOf<String>()
                        for (i in 0 until detailObj.length()) {
                            val item = detailObj.optJSONObject(i)
                            if (item != null) {
                                val msg = item.optString("msg")
                                if (msg.isNotBlank()) errors.add(msg)
                            }
                        }
                        if (errors.isNotEmpty()) {
                            return errors.joinToString("; ")
                        }
                    }
                }
            }

            if (json.has("message")) {
                val msg = json.getString("message")
                if (msg.isNotBlank()) return msg
            }
        } catch (_: Exception) {
            // Not valid JSON, fallback to status code message
        }

        return getDefaultMessageForStatusCode(statusCode)
    }

    fun parseException(throwable: Throwable): String {
        return when (throwable) {
            is SocketTimeoutException -> "Analysis timed out. Voice processing takes extra time for longer audio recordings."
            is UnknownHostException -> "Unable to reach the security analysis service. Please check your internet connection."
            is IOException -> throwable.message ?: "Network communication error. Please try again."
            else -> throwable.message ?: "An unexpected error occurred during voice analysis."
        }
    }

    private fun getDefaultMessageForStatusCode(statusCode: Int): String {
        return when (statusCode) {
            400 -> "Invalid audio file format or corrupted audio stream."
            413 -> "Audio file exceeds maximum upload size limit."
            415 -> "Unsupported audio format. Please upload WAV, MP3, M4A, AAC, OGG, or FLAC."
            422 -> "Audio could not be processed by the engine. Please check file validity."
            500 -> "Voice analysis engine encountered an internal server error. Please try again."
            502, 503 -> "Voice analysis service is temporarily unavailable. Please try again shortly."
            else -> "Analysis request failed (HTTP $statusCode)."
        }
    }
}
