import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.CallAnalysisDao
import com.example.data.local.VoiceShieldDatabase
import com.example.data.remote.CficAnalysisMode
import com.example.data.remote.CficDeepfakeResult
import com.example.data.remote.CficRiskResult
import com.example.data.remote.CficServerResponse
import com.example.data.repository.CficAudioAnalysisRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class CficAudioAnalysisRepositoryTest {

    private lateinit var db: VoiceShieldDatabase
    private lateinit var dao: CallAnalysisDao
    private lateinit var repository: CficAudioAnalysisRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, VoiceShieldDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.callAnalysisDao()
        val settingsRepo = SettingsRepository(context)

        repository = CficAudioAnalysisRepository(
            context = context,
            dao = dao,
            settingsRepository = settingsRepo
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `verify domain report mapping for deepfake detection mode`() {
        val serverResponse = CficServerResponse(
            type = "analysis_result",
            status = "completed",
            sessionId = "test-session-001",
            mode = "deepfake_detection",
            deepfakeDetection = CficDeepfakeResult(
                label = "FAKE",
                confidence = 0.98f,
                isDeepfake = true,
                score = 0.95f,
                reasons = listOf("Synthetic pitch variation anomaly", "Unnatural phase coherence")
            )
        )

        val report = repository.mapResponseToDomainReport(
            response = serverResponse,
            mode = CficAnalysisMode.DEEPFAKE_DETECTION,
            sessionId = "test-session-001",
            isPartial = false
        )

        assertEquals("test-session-001", report.id)
        assertEquals("Deepfake Audio Analysis", report.title)
        assertEquals(AnalysisSource.LIVE_STREAM, report.source)
        assertEquals("FAKE", report.classification)
        assertEquals(0.98f, report.confidence, 0.001f)
        assertEquals(RiskLevel.CRITICAL, report.riskLevel)
        assertEquals(2, report.suspiciousIndicators.size)
        assertTrue(report.suspiciousIndicators.any { it.title.contains("Synthetic pitch") })
    }

    @Test
    fun `verify domain report mapping for risk assessment mode`() {
        val serverResponse = CficServerResponse(
            type = "analysis_result",
            status = "completed",
            sessionId = "test-session-002",
            mode = "risk_assessment",
            riskAssessment = CficRiskResult(
                riskScore = 82,
                riskLevel = "HIGH",
                indicators = listOf("Urgent OTP disclosure request"),
                reasons = listOf("Caller requested immediate fund transfer"),
                language = "en",
                transcript = "Please share your bank OTP immediately."
            )
        )

        val report = repository.mapResponseToDomainReport(
            response = serverResponse,
            mode = CficAnalysisMode.RISK_ASSESSMENT,
            sessionId = "test-session-002",
            isPartial = false
        )

        assertEquals("test-session-002", report.id)
        assertEquals("Voice Risk & Fraud Assessment", report.title)
        assertEquals(82, report.riskScore)
        assertEquals(RiskLevel.HIGH, report.riskLevel)
        assertEquals("en", report.detectedLanguage)
        assertEquals("Please share your bank OTP immediately.", report.fullTranscript)
        assertEquals(2, report.suspiciousIndicators.size)
    }

    @Test
    fun `verify domain report mapping for combined mode`() {
        val serverResponse = CficServerResponse(
            type = "analysis_result",
            status = "completed",
            sessionId = "test-session-003",
            mode = "combined",
            deepfakeDetection = CficDeepfakeResult(
                label = "GENUINE",
                confidence = 0.94f,
                isDeepfake = false,
                score = 0.06f,
                reasons = listOf("Authentic vocal tract resonance")
            ),
            riskAssessment = CficRiskResult(
                riskScore = 15,
                riskLevel = "LOW",
                indicators = emptyList(),
                reasons = emptyList(),
                language = "en",
                transcript = "Hello, checking in for our weekly meeting."
            )
        )

        val report = repository.mapResponseToDomainReport(
            response = serverResponse,
            mode = CficAnalysisMode.COMBINED,
            sessionId = "test-session-003",
            isPartial = false
        )

        assertEquals("test-session-003", report.id)
        assertEquals("Combined Deepfake & Risk Analysis", report.title)
        assertEquals("GENUINE", report.classification)
        assertEquals(15, report.riskScore)
        assertEquals(RiskLevel.LOW, report.riskLevel)
        assertTrue(report.summaryText.contains("Deepfake: GENUINE"))
        assertTrue(report.summaryText.contains("Risk Level: LOW RISK"))
    }

    @Test
    fun `verify partial success handling preserves successful pipeline when deepfake fails`() {
        val serverResponse = CficServerResponse(
            type = "analysis_result",
            status = "partial_success",
            sessionId = "test-session-004",
            mode = "combined",
            deepfakeDetection = CficDeepfakeResult(
                label = "UNKNOWN",
                error = "Deepfake feature extraction timeout"
            ),
            riskAssessment = CficRiskResult(
                riskScore = 90,
                riskLevel = "CRITICAL",
                indicators = listOf("High urgency financial fraud trigger"),
                language = "en",
                transcript = "Send money now or account will be frozen"
            )
        )

        val report = repository.mapResponseToDomainReport(
            response = serverResponse,
            mode = CficAnalysisMode.COMBINED,
            sessionId = "test-session-004",
            isPartial = true
        )

        assertEquals("test-session-004", report.id)
        assertTrue(report.summaryText.startsWith("[PARTIAL SUCCESS]"))
        assertEquals(90, report.riskScore)
        assertEquals(RiskLevel.CRITICAL, report.riskLevel)
        
        // Verify pipeline error is recorded in suspicious indicators without discarding successful risk result
        assertTrue(report.suspiciousIndicators.any { it.title == "Deepfake Pipeline Failed" })
        assertTrue(report.suspiciousIndicators.any { it.title == "High urgency financial fraud trigger" })
    }

    @Test
    fun `verify partial success handling preserves successful pipeline when risk assessment fails`() {
        val serverResponse = CficServerResponse(
            type = "analysis_result",
            status = "partial_success",
            sessionId = "test-session-005",
            mode = "combined",
            deepfakeDetection = CficDeepfakeResult(
                label = "SPOOFED",
                confidence = 0.99f,
                isDeepfake = true,
                score = 0.99f,
                reasons = listOf("AI speech synthesis model signature matched")
            ),
            riskAssessment = CficRiskResult(
                error = "Risk analysis engine unavailable"
            )
        )

        val report = repository.mapResponseToDomainReport(
            response = serverResponse,
            mode = CficAnalysisMode.COMBINED,
            sessionId = "test-session-005",
            isPartial = true
        )

        assertEquals("test-session-005", report.id)
        assertTrue(report.summaryText.startsWith("[PARTIAL SUCCESS]"))
        assertEquals("SPOOFED", report.classification)
        assertEquals(RiskLevel.CRITICAL, report.riskLevel)

        // Verify successful deepfake result is preserved and risk pipeline error recorded
        assertTrue(report.suspiciousIndicators.any { it.title == "AI speech synthesis model signature matched" })
        assertTrue(report.suspiciousIndicators.any { it.title == "Risk Assessment Pipeline Failed" })
    }
}
