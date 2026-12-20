package com.example.domain.model

import androidx.compose.ui.graphics.Color

enum class RiskLevel(
    val label: String,
    val scoreRangeText: String,
    val shortDescription: String
) {
    LOW(
        label = "LOW RISK",
        scoreRangeText = "0 - 30",
        shortDescription = "No significant synthetic voice or scam signals detected."
    ),
    MEDIUM(
        label = "MEDIUM RISK",
        scoreRangeText = "31 - 60",
        shortDescription = "Moderate acoustic anomalies or conversational caution flags."
    ),
    HIGH(
        label = "HIGH RISK",
        scoreRangeText = "61 - 80",
        shortDescription = "High likelihood of synthetic speech and social engineering markers."
    ),
    CRITICAL(
        label = "CRITICAL RISK",
        scoreRangeText = "81 - 100",
        shortDescription = "Strong multi-vector indicators of AI impersonation & scam attempt."
    );

    companion object {
        fun fromScore(score: Int): RiskLevel {
            return when {
                score <= 30 -> LOW
                score <= 60 -> MEDIUM
                score <= 80 -> HIGH
                else -> CRITICAL
            }
        }
    }
}

enum class AnalysisSource(val displayName: String) {
    LIVE_STREAM("Live Conversation"),
    AUDIO_FILE("Voice Recording"),
    VOICE_MESSAGE("Voice Message"),
    PHONE_CALL("Phone Call")
}
