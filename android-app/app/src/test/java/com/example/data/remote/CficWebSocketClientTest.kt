package com.example.data.remote

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CficWebSocketClientTest {

    private lateinit var client: CficWebSocketClient
    private lateinit var moshi: Moshi

    @Before
    fun setUp() {
        client = CficWebSocketClient()
        moshi = Moshi.Builder()
            .add(KotlinJsonAdapterFactory())
            .build()
    }

    @Test
    fun `verify buildWebSocketUrl converts https to wss for production`() {
        val input = "https://cfic-api.yuvatejasainadh.me"
        val expected = "wss://cfic-api.yuvatejasainadh.me/ws/analyze"
        val actual = client.buildWebSocketUrl(input)
        assertEquals(expected, actual)
    }

    @Test
    fun `verify buildWebSocketUrl preserves full wss production path`() {
        val input = "wss://cfic-api.yuvatejasainadh.me/ws/analyze"
        val actual = client.buildWebSocketUrl(input)
        assertEquals(input, actual)
    }

    @Test
    fun `verify buildWebSocketUrl converts http to ws for local development`() {
        val input = "http://localhost:8000"
        val expected = "ws://localhost:8000/ws/analyze"
        val actual = client.buildWebSocketUrl(input)
        assertEquals(expected, actual)
    }

    @Test
    fun `verify Start message JSON encoding for deepfake_detection mode`() {
        val startMessage = CficStartMessage(
            type = "start",
            mode = "deepfake_detection",
            sessionId = "session-test-101",
            config = CficAudioConfig(
                language = "auto",
                sampleRate = 16000,
                chunkDurationMs = 1000,
                audioFormat = "pcm_s16le",
                channels = 1
            )
        )

        val adapter = moshi.adapter(CficStartMessage::class.java)
        val json = adapter.toJson(startMessage)

        assertTrue(json.contains("\"type\":\"start\""))
        assertTrue(json.contains("\"mode\":\"deepfake_detection\""))
        assertTrue(json.contains("\"session_id\":\"session-test-101\""))
        assertTrue(json.contains("\"audio_format\":\"pcm_s16le\""))
        assertTrue(json.contains("\"sample_rate\":16000"))
    }

    @Test
    fun `verify Start message JSON encoding for risk_assessment mode`() {
        val startMessage = CficStartMessage(
            type = "start",
            mode = "risk_assessment",
            sessionId = "session-test-102"
        )

        val adapter = moshi.adapter(CficStartMessage::class.java)
        val json = adapter.toJson(startMessage)

        assertTrue(json.contains("\"mode\":\"risk_assessment\""))
    }

    @Test
    fun `verify Start message JSON encoding for combined mode`() {
        val startMessage = CficStartMessage(
            type = "start",
            mode = "combined",
            sessionId = "session-test-103"
        )

        val adapter = moshi.adapter(CficStartMessage::class.java)
        val json = adapter.toJson(startMessage)

        assertTrue(json.contains("\"mode\":\"combined\""))
    }

    @Test
    fun `verify End message JSON encoding`() {
        val endMessage = CficEndMessage(
            type = "end",
            sessionId = "session-test-101"
        )

        val adapter = moshi.adapter(CficEndMessage::class.java)
        val json = adapter.toJson(endMessage)

        assertTrue(json.contains("\"type\":\"end\""))
        assertTrue(json.contains("\"session_id\":\"session-test-101\""))
    }

    @Test
    fun `verify parsing server response for combined mode`() {
        val responseJson = """
            {
                "type": "analysis_result",
                "status": "completed",
                "session_id": "android-session-001",
                "mode": "combined",
                "deepfake_detection": {
                    "label": "GENUINE",
                    "confidence": 0.96,
                    "is_deepfake": false,
                    "score": 0.04,
                    "reasons": ["Natural vocal cord resonance confirmed"]
                },
                "risk_assessment": {
                    "risk_score": 12,
                    "risk_level": "LOW",
                    "indicators": [],
                    "language": "en",
                    "transcript": "Hello, I am calling regarding your account security."
                }
            }
        """.trimIndent()

        val adapter = moshi.adapter(CficServerResponse::class.java)
        val response = adapter.fromJson(responseJson)

        assertNotNull(response)
        assertEquals("completed", response?.status)
        assertEquals("android-session-001", response?.sessionId)
        assertEquals("combined", response?.mode)

        assertNotNull(response?.deepfakeDetection)
        assertEquals("GENUINE", response?.deepfakeDetection?.label)
        assertEquals(false, response?.deepfakeDetection?.isDeepfake)

        assertNotNull(response?.riskAssessment)
        assertEquals(12, response?.riskAssessment?.riskScore)
        assertEquals("LOW", response?.riskAssessment?.riskLevel)
        assertEquals("en", response?.riskAssessment?.language)
    }

    @Test
    fun `verify parsing partial success response when deepfake pipeline fails`() {
        val responseJson = """
            {
                "type": "analysis_result",
                "status": "partial_success",
                "session_id": "android-session-002",
                "mode": "combined",
                "deepfake_detection": {
                    "label": "UNKNOWN",
                    "error": "Acoustic feature extraction timeout"
                },
                "risk_assessment": {
                    "risk_score": 88,
                    "risk_level": "HIGH",
                    "indicators": ["Urgent money transfer request detected"],
                    "language": "en",
                    "transcript": "Transfer funds immediately to account 12345"
                }
            }
        """.trimIndent()

        val adapter = moshi.adapter(CficServerResponse::class.java)
        val response = adapter.fromJson(responseJson)

        assertNotNull(response)
        assertEquals("partial_success", response?.status)
        assertEquals("Acoustic feature extraction timeout", response?.deepfakeDetection?.error)

        assertNotNull(response?.riskAssessment)
        assertEquals(88, response?.riskAssessment?.riskScore)
        assertEquals("HIGH", response?.riskAssessment?.riskLevel)
        assertEquals(1, response?.riskAssessment?.indicators?.size)
    }
}
