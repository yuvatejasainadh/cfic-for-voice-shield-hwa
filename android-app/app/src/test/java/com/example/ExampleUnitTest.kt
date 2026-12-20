package com.example

import com.example.data.remote.AnalysisResponse
import com.example.domain.model.RiskLevel
import org.junit.Assert.*
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun addition_isCorrect() {
    assertEquals(4, 2 + 2)
  }

  @Test
  fun `verify AnalysisResponse toDomain mapping for AI voice clone`() {
    val dto = AnalysisResponse(
      analysisId = "rec_01JTEST12345",
      status = "completed",
      classification = "LIKELY_AI_GENERATED",
      riskScore = 88,
      confidence = 0.94f,
      aiProbability = 0.88f,
      durationSeconds = 12.4,
      segmentsAnalyzed = 3,
      processingTimeMs = 340L,
      detectorVersion = "1.0.0",
      reasons = listOf("Synthetic prosody patterns detected", "Acoustic compression artifact mismatch"),
      createdAt = "2026-08-27T10:00:00Z"
    )

    val domain = dto.toDomain(customTitle = "Test Incoming Audio")
    assertEquals("rec_01JTEST12345", domain.id)
    assertEquals("Test Incoming Audio", domain.title)
    assertEquals(RiskLevel.HIGH, domain.riskLevel)
    assertEquals(88, domain.riskScore)
    assertEquals(0.94f, domain.confidence, 0.001f)
    assertEquals(0.88f, domain.aiProbability ?: 0f, 0.001f)
    assertEquals(2, domain.reasons.size)
    assertEquals("Synthetic prosody patterns detected", domain.reasons[0])
    assertEquals("1.0.0", domain.detectorVersion)
  }

  @Test
  fun `verify AnalysisResponse toDomain mapping for genuine audio`() {
    val dto = AnalysisResponse(
      analysisId = "rec_01JTESTGENUINE",
      status = "completed",
      classification = "LIKELY_GENUINE",
      riskScore = 12,
      confidence = 0.91f,
      aiProbability = 0.12f,
      durationSeconds = 8.0,
      segmentsAnalyzed = 2,
      processingTimeMs = 210L,
      detectorVersion = "1.0.0",
      reasons = listOf("Natural vocal cord resonance confirmed"),
      createdAt = "2026-08-27T10:05:00Z"
    )

    val domain = dto.toDomain()
    assertEquals("rec_01JTESTGENUINE", domain.id)
    assertEquals(RiskLevel.LOW, domain.riskLevel)
    assertEquals(12, domain.riskScore)
    assertEquals(0.91f, domain.confidence, 0.001f)
    assertEquals(1, domain.reasons.size)
  }
}
