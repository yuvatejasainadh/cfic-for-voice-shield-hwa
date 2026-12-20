package com.example

import android.content.Context
import android.net.Uri
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.VoiceShieldDatabase
import com.example.data.local.entities.AnalysisEntity
import com.example.data.local.entities.CallSessionEntity
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import com.example.services.call.CallDirection
import com.example.services.call.CallLifecycleManager
import com.example.services.call.CallSession
import com.example.services.call.CandidateRecording
import com.example.services.call.RecordingMatcher
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read app name from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("VoiceShield", appName)
  }

  @Test
  fun `verify risk level scoring logic`() {
    assertEquals(RiskLevel.LOW, RiskLevel.fromScore(20))
    assertEquals(RiskLevel.MEDIUM, RiskLevel.fromScore(55))
    assertEquals(RiskLevel.HIGH, RiskLevel.fromScore(75))
    assertEquals(RiskLevel.CRITICAL, RiskLevel.fromScore(95))
  }

  @Test
  fun `verify filename timestamp parsing for OEM call recordings`() {
    val filename1 = "20260828_160042.aac"
    val timestamp1 = RecordingMatcher.extractTimestampFromFilename(filename1)
    assertNotNull(timestamp1)

    val cal = Calendar.getInstance().apply { timeInMillis = timestamp1!! }
    assertEquals(2026, cal.get(Calendar.YEAR))
    assertEquals(Calendar.AUGUST, cal.get(Calendar.MONTH))
    assertEquals(28, cal.get(Calendar.DAY_OF_MONTH))
    assertEquals(16, cal.get(Calendar.HOUR_OF_DAY))
    assertEquals(0, cal.get(Calendar.MINUTE))
    assertEquals(42, cal.get(Calendar.SECOND))

    val filename2 = "20260830-143217.aac"
    val timestamp2 = RecordingMatcher.extractTimestampFromFilename(filename2)
    assertNotNull(timestamp2)

    val cal2 = Calendar.getInstance().apply { timeInMillis = timestamp2!! }
    assertEquals(2026, cal2.get(Calendar.YEAR))
    assertEquals(Calendar.AUGUST, cal2.get(Calendar.MONTH))
    assertEquals(30, cal2.get(Calendar.DAY_OF_MONTH))
    assertEquals(14, cal2.get(Calendar.HOUR_OF_DAY))
    assertEquals(32, cal2.get(Calendar.MINUTE))
    assertEquals(17, cal2.get(Calendar.SECOND))
  }

  @Test
  fun `verify recording matcher heuristic scoring`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val now = System.currentTimeMillis()
    val session = CallSession(
      sessionId = "test-session-1",
      startTimestamp = now - 30_000,
      endTimestamp = now,
      durationSeconds = 30,
      direction = CallDirection.INCOMING
    )

    val candidate = CandidateRecording(
      uri = Uri.parse("content://media/external/audio/media/1234"),
      displayName = "Call_Recording_2026.m4a",
      filePath = "/storage/emulated/0/Recordings/Call/Call_Recording_2026.m4a",
      size = 100_000L,
      dateModifiedMs = now + 1_000,
      durationMs = 30_000L
    )

    val bestMatch = RecordingMatcher.findBestMatch(
      context = context,
      session = session,
      candidates = listOf(candidate)
    )

    assertNotNull(bestMatch)
    assertEquals("Call_Recording_2026.m4a", bestMatch?.candidate?.displayName)
    assertTrue(bestMatch!!.score >= 50)
  }

  @Test
  fun `verify recording matcher prioritizes matching duration and nested timestamp among multiple candidates`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val cal = Calendar.getInstance().apply {
      set(2026, Calendar.AUGUST, 28, 16, 0, 40)
      set(Calendar.MILLISECOND, 0)
    }
    val callStart = cal.timeInMillis
    val callEnd = callStart + 45_000L

    val session = CallSession(
      sessionId = "test-session-2",
      startTimestamp = callStart,
      endTimestamp = callEnd,
      durationSeconds = 45,
      direction = CallDirection.OUTGOING
    )

    val candidateOld = CandidateRecording(
      uri = Uri.parse("content://media/external/audio/media/1001"),
      displayName = "Voice_Note_2025.m4a",
      filePath = "/storage/emulated/0/Recordings/Voice_Note_2025.m4a",
      size = 50_000L,
      dateModifiedMs = callStart - 3_600_000, // 1 hour ago
      durationMs = 120_000L
    )

    val candidateMatching = CandidateRecording(
      uri = Uri.parse("content://media/external/audio/media/1002"),
      displayName = "20260828_160042.aac",
      filePath = "/storage/emulated/0/Music/PhoneRecord/9063301177/20260828_160042.aac",
      size = 80_000L,
      dateModifiedMs = callEnd + 1_500,
      durationMs = 45_000L,
      parentFolder = "9063301177"
    )

    val bestMatch = RecordingMatcher.findBestMatch(
      context = context,
      session = session,
      candidates = listOf(candidateOld, candidateMatching)
    )

    assertNotNull(bestMatch)
    assertEquals("20260828_160042.aac", bestMatch?.candidate?.displayName)
    assertTrue(bestMatch!!.isHighConfidence)
    assertTrue(bestMatch.score >= 70)
  }

  @Test
  fun `verify recording matcher rejects empty candidate list`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val session = CallSession(
      sessionId = "test-session-3",
      startTimestamp = System.currentTimeMillis() - 20_000,
      endTimestamp = System.currentTimeMillis(),
      durationSeconds = 20
    )

    val bestMatch = RecordingMatcher.findBestMatch(
      context = context,
      session = session,
      candidates = emptyList()
    )

    assertNull(bestMatch)
  }

  @Test
  fun `verify Room CallSession persistence and update`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = VoiceShieldDatabase.getInstance(context)
    val dao = db.callSessionDao()

    val now = System.currentTimeMillis()
    val sessionEntity = CallSessionEntity(
      sessionId = "session-room-test-1",
      startTimestamp = now,
      direction = "INCOMING",
      state = "ACTIVE"
    )

    dao.insertSession(sessionEntity)

    val retrieved = dao.getSessionById("session-room-test-1")
    assertNotNull(retrieved)
    assertEquals("session-room-test-1", retrieved?.sessionId)
    assertEquals("ACTIVE", retrieved?.state)

    val updated = retrieved!!.copy(
      endTimestamp = now + 25_000,
      durationSeconds = 25,
      state = "COMPLETED",
      matchedRecordingDisplayName = "20260828_160042.aac",
      recordingMatchScore = 88,
      processed = true
    )
    dao.updateSession(updated)

    val finalCheck = dao.getSessionById("session-room-test-1")
    assertNotNull(finalCheck)
    assertEquals("COMPLETED", finalCheck?.state)
    assertEquals(true, finalCheck?.processed)
    assertEquals(88, finalCheck?.recordingMatchScore)
  }

  @Test
  fun `verify Room AnalysisEntity persistence and retrieval`() = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = VoiceShieldDatabase.getInstance(context)
    val dao = db.callAnalysisDao()

    val domainReport = com.example.domain.model.AnalysisReport(
      id = "analysis-report-1",
      title = "Phone Call Recording",
      source = AnalysisSource.PHONE_CALL,
      timestamp = System.currentTimeMillis(),
      durationSeconds = 35,
      riskScore = 18,
      riskLevel = RiskLevel.LOW,
      syntheticProbability = 0.035f,
      speakerConsistency = 0.96f,
      conversationRisk = 0.12f,
      prosodicAnomaly = 0.05f,
      acousticAnomaly = 0.04f,
      summaryText = "Natural acoustic jitter and biological breath cadence verified.",
      suspiciousIndicators = emptyList(),
      transcriptSegments = emptyList(),
      safetyRecommendations = listOf("No action required"),
      recommendedAction = "Verify caller identity if requesting sensitive information.",
      classification = "Human Voice",
      confidence = 96.5f
    )

    val entity = AnalysisEntity.fromDomain(domainReport)
    dao.insertAnalysis(entity)

    val fetched = dao.getAnalysisById("analysis-report-1")
    assertNotNull(fetched)
  }

  @Test
  fun `verify CallLifecycleManager transitions`() {
    val context = ApplicationProvider.getApplicationContext<Context>()

    // Simulate incoming ringing -> answered -> ended
    CallLifecycleManager.handlePhoneStateChange(context, TelephonyManager.CALL_STATE_RINGING)
    assertEquals(TelephonyManager.CALL_STATE_RINGING, CallLifecycleManager.getLastState())

    CallLifecycleManager.handlePhoneStateChange(context, TelephonyManager.CALL_STATE_OFFHOOK)
    assertEquals(TelephonyManager.CALL_STATE_OFFHOOK, CallLifecycleManager.getLastState())

    // Wait for stale event protection (500ms)
    Thread.sleep(600)

    CallLifecycleManager.handlePhoneStateChange(context, TelephonyManager.CALL_STATE_IDLE)
    assertEquals(TelephonyManager.CALL_STATE_IDLE, CallLifecycleManager.getLastState())
  }
}
