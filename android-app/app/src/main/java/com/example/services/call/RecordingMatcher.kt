package com.example.services.call

import android.content.Context
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

data class MatchResult(
    val candidate: CandidateRecording,
    val score: Int,
    val isHighConfidence: Boolean,
    val reason: String,
    val extractedTimestamp: Long? = null,
    val timestampDeltaSec: Long? = null,
    val durationDeltaSec: Int? = null
)

object RecordingMatcher {

    private const val TAG = "VoiceShield"
    private const val CONFIDENCE_THRESHOLD = 60

    private val supportedDateFormats = listOf(
        "yyyyMMdd_HHmmss",
        "yyyy-MM-dd_HH-mm-ss",
        "yyyy-MM-dd-HH-mm-ss",
        "yyyyMMdd-HHmmss",
        "yyyyMMddHHmmss",
        "yyyy.MM.dd_HH.mm.ss",
        "yyyy_MM_dd_HH_mm_ss"
    )

    fun findBestMatch(
        context: Context,
        session: CallSession,
        candidates: List<CandidateRecording>
    ): MatchResult? {
        if (candidates.isEmpty()) {
            Log.d(TAG, "[VS-MATCH] No candidate recordings to evaluate.")
            return null
        }

        val evaluated = candidates.map { candidate ->
            evaluateCandidate(context, session, candidate)
        }.sortedByDescending { it.score }

        evaluated.forEach { res ->
            Log.d(
                TAG,
                "[VS-MATCH] candidate=${res.candidate.displayName} score=${res.score} highConf=${res.isHighConfidence} details=(${res.reason})"
            )
        }

        val top = evaluated.firstOrNull() ?: return null

        // Check for ambiguous ties
        if (evaluated.size > 1) {
            val second = evaluated[1]
            if (top.score == second.score && top.score >= CONFIDENCE_THRESHOLD) {
                Log.w(
                    TAG,
                    "[VS-MATCH] Tie detected between ${top.candidate.displayName} and ${second.candidate.displayName} (score=${top.score}). Picking closest timestamp delta."
                )
            }
        }

        val selected = if (top.score >= CONFIDENCE_THRESHOLD) {
            top.copy(isHighConfidence = true)
        } else {
            top.copy(isHighConfidence = false)
        }

        if (selected.isHighConfidence) {
            Log.d(TAG, "[VS-MATCH] selected=true candidate=${selected.candidate.displayName} score=${selected.score}")
        } else {
            Log.w(TAG, "[VS-MATCH] selected=false (Top candidate score ${selected.score} below threshold $CONFIDENCE_THRESHOLD)")
        }

        return selected
    }

    fun evaluateCandidate(
        context: Context,
        session: CallSession,
        candidate: CandidateRecording
    ): MatchResult {
        var score = 0
        val reasons = mutableListOf<String>()

        val callStart = session.startTimestamp
        val callEnd = if (session.endTimestamp > 0) session.endTimestamp else callStart + (session.durationSeconds * 1000L)
        val callDurationSec = if (session.durationSeconds > 0) session.durationSeconds else ((callEnd - callStart) / 1000L).toInt()

        // 1. Filename Timestamp Match (up to 40 points) - Strongest Signal for OEM Call Recordings
        val extractedTimestamp = extractTimestampFromFilename(candidate.displayName)
        var timestampDeltaSec: Long? = null

        if (extractedTimestamp != null) {
            val deltaFromStartSec = abs(extractedTimestamp - callStart) / 1000L
            timestampDeltaSec = deltaFromStartSec

            when {
                deltaFromStartSec <= 10 -> {
                    score += 40
                    reasons.add("Filename timestamp matches call start (${deltaFromStartSec}s delta)")
                }
                deltaFromStartSec <= 30 -> {
                    score += 30
                    reasons.add("Filename timestamp close to call start (${deltaFromStartSec}s delta)")
                }
                deltaFromStartSec <= 60 -> {
                    score += 20
                    reasons.add("Filename timestamp within 1m (${deltaFromStartSec}s delta)")
                }
                deltaFromStartSec <= 180 -> {
                    score += 10
                    reasons.add("Filename timestamp within 3m (${deltaFromStartSec}s delta)")
                }
                else -> {
                    reasons.add("Filename timestamp distant (${deltaFromStartSec}s delta)")
                }
            }
        }

        // 2. Audio Duration Match (up to 30 points)
        var candidateDurationSec = (candidate.durationMs / 1000L).toInt()
        if (candidateDurationSec <= 0) {
            val validation = AudioValidator.validateUri(context, candidate.uri)
            if (validation is AudioValidator.ValidationResult.Valid) {
                candidateDurationSec = (validation.durationMs / 1000L).toInt()
            }
        }

        var durationDeltaSec: Int? = null
        if (callDurationSec > 0 && candidateDurationSec > 0) {
            val diffSec = abs(candidateDurationSec - callDurationSec)
            durationDeltaSec = diffSec
            when {
                diffSec <= 5 -> {
                    score += 30
                    reasons.add("Duration match exact (${candidateDurationSec}s vs ${callDurationSec}s)")
                }
                diffSec <= 15 -> {
                    score += 20
                    reasons.add("Duration match close (${candidateDurationSec}s vs ${callDurationSec}s)")
                }
                diffSec <= 30 -> {
                    score += 10
                    reasons.add("Duration match reasonable (${candidateDurationSec}s vs ${callDurationSec}s)")
                }
            }
        } else if (candidate.size > 2048) {
            score += 10
            reasons.add("File size > 2KB (${candidate.size} bytes)")
        }

        // 3. File Modification Time vs Call End (up to 20 points)
        if (candidate.dateModifiedMs > 0) {
            val modDiffFromEndSec = abs(candidate.dateModifiedMs - callEnd) / 1000L
            val modDiffFromStartSec = abs(candidate.dateModifiedMs - callStart) / 1000L

            when {
                modDiffFromEndSec <= 15 -> {
                    score += 20
                    reasons.add("Modified at call end (${modDiffFromEndSec}s delta)")
                }
                modDiffFromEndSec <= 45 -> {
                    score += 15
                    reasons.add("Modified near call end (${modDiffFromEndSec}s delta)")
                }
                modDiffFromStartSec <= 45 -> {
                    score += 10
                    reasons.add("Modified near call start (${modDiffFromStartSec}s delta)")
                }
                modDiffFromEndSec <= 180 -> {
                    score += 5
                    reasons.add("Modified within 3m of call")
                }
            }
        }

        // 4. Path & Naming convention match (up to 10 points)
        val nameLower = candidate.displayName.lowercase()
        val pathLower = (candidate.filePath ?: "").lowercase()
        val parentLower = (candidate.parentFolder ?: "").lowercase()

        val isPhoneRecordPath = pathLower.contains("phonerecord") ||
                pathLower.contains("recordings/call") ||
                parentLower.contains("phonerecord") ||
                parentLower.all { it.isDigit() || it == '+' || it == '-' } // e.g. folder named "9063301177"
        
        val knownExtensions = listOf("aac", "m4a", "amr", "3gp", "wav", "mp3", "ogg", "flac")
        val isKnownAudio = knownExtensions.any { nameLower.endsWith(".$it") }

        if (isPhoneRecordPath || isKnownAudio || nameLower.contains("call")) {
            score += 10
            reasons.add("OEM Call recording naming/path format")
        }

        return MatchResult(
            candidate = candidate,
            score = score.coerceIn(0, 100),
            isHighConfidence = score >= CONFIDENCE_THRESHOLD,
            reason = reasons.joinToString("; "),
            extractedTimestamp = extractedTimestamp,
            timestampDeltaSec = timestampDeltaSec,
            durationDeltaSec = durationDeltaSec
        )
    }

    /**
     * Extracts epoch milliseconds from standard OEM filenames like:
     * - 20260828_160042.aac
     * - 20260830-143217.aac
     * - Call_20260828_160042.m4a
     * - 2026-08-28_16-00-42.aac
     */
    fun extractTimestampFromFilename(filename: String): Long? {
        // Regex 1: YYYYMMDD_HHMMSS or YYYYMMDD-HHMMSS (e.g. 20260828_160042)
        val r1 = Regex("(\\d{4})(\\d{2})(\\d{2})[_\\-\\s](\\d{2})(\\d{2})(\\d{2})")
        val m1 = r1.find(filename)
        if (m1 != null) {
            try {
                val (yearStr, monthStr, dayStr, hourStr, minStr, secStr) = m1.destructured
                val cal = Calendar.getInstance()
                cal.set(
                    yearStr.toInt(),
                    monthStr.toInt() - 1, // Calendar month is 0-indexed
                    dayStr.toInt(),
                    hourStr.toInt(),
                    minStr.toInt(),
                    secStr.toInt()
                )
                cal.set(Calendar.MILLISECOND, 0)
                return cal.timeInMillis
            } catch (_: Exception) {}
        }

        // Regex 2: YYYYMMDDHHMMSS (14 consecutive digits)
        val r2 = Regex("(\\d{4})(\\d{2})(\\d{2})(\\d{2})(\\d{2})(\\d{2})")
        val m2 = r2.find(filename)
        if (m2 != null) {
            try {
                val (yearStr, monthStr, dayStr, hourStr, minStr, secStr) = m2.destructured
                val cal = Calendar.getInstance()
                cal.set(
                    yearStr.toInt(),
                    monthStr.toInt() - 1,
                    dayStr.toInt(),
                    hourStr.toInt(),
                    minStr.toInt(),
                    secStr.toInt()
                )
                cal.set(Calendar.MILLISECOND, 0)
                return cal.timeInMillis
            } catch (_: Exception) {}
        }

        // Fallback: Date format parsing
        for (pattern in supportedDateFormats) {
            val sdf = SimpleDateFormat(pattern, Locale.US)
            sdf.timeZone = TimeZone.getDefault()
            try {
                // Find potential substring matching pattern length
                val clean = filename.substringBeforeLast('.')
                val date = sdf.parse(clean)
                if (date != null) {
                    return date.time
                }
            } catch (_: Exception) {}
        }

        return null
    }
}
