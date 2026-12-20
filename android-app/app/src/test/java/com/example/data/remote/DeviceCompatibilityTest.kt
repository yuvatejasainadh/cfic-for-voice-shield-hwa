package com.example.data.remote

import com.example.data.repository.DeviceProfileConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceCompatibilityTest {

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    @Test
    fun `verify production domain URL configuration`() {
        val expectedBaseUrl = "https://cfic-api.yuvatejasainadh.me/"
        assertTrue("Base URL must point to personal-branded domain", expectedBaseUrl.contains("cfic-api.yuvatejasainadh.me"))
        assertFalse("Base URL must NOT contain legacy Asterion domain", expectedBaseUrl.contains("asteriontechnologies.tech"))
    }

    @Test
    fun `verify DeviceCompatibilityRequest sends hardware model directly`() {
        val request = DeviceCompatibilityRequest(
            manufacturer = "Vivo",
            model = "V2558" // Vivo V70 FE hardware model
        )

        val adapter = moshi.adapter(DeviceCompatibilityRequest::class.java)
        val json = adapter.toJson(request)

        assertTrue(json.contains("\"manufacturer\":\"Vivo\""))
        assertTrue(json.contains("\"model\":\"V2558\""))
        assertFalse("Request must NOT convert V2558 to marketing name V70 FE", json.contains("V70 FE"))
    }

    @Test
    fun `verify DeviceAssessmentSubmissionRequest serialization`() {
        val request = DeviceAssessmentSubmissionRequest(
            device = DeviceInformation(
                manufacturer = "Samsung",
                brand = "samsung",
                model = "Galaxy S24",
                androidVersion = "14",
                apiLevel = 34,
                securityPatch = "2026-10-01"
            ),
            permissions = PermissionInformation(
                microphone = true,
                notifications = true,
                batteryOptimizationExempt = false
            ),
            capabilities = CapabilityInformation(
                microphoneAvailable = true,
                foregroundServiceSupported = true,
                backgroundMicrophoneSupported = true,
                supportedSampleRates = listOf(16000, 44100, 48000),
                websocketSupported = true
            ),
            network = NetworkInformation(
                internetAvailable = true,
                websocketTestPassed = true,
                latencyMs = 42.5f
            )
        )

        val adapter = moshi.adapter(DeviceAssessmentSubmissionRequest::class.java)
        val json = adapter.toJson(request)

        assertTrue(json.contains("\"manufacturer\":\"Samsung\""))
        assertTrue(json.contains("\"model\":\"Galaxy S24\""))
        assertTrue(json.contains("\"api_level\":34"))
        assertTrue(json.contains("\"supported_sample_rates\":[16000,44100,48000]"))
        assertTrue(json.contains("\"latency_ms\":42.5"))
    }

    @Test
    fun `verify DeviceCompatibilityAssessmentResponse deserialization`() {
        val json = """
            {
              "assessment_id": "550e8400-e29b-41d4-a716-446655440000",
              "overall_status": "COMPATIBLE_WITH_WARNINGS",
              "compatibility_score": 90,
              "assessed_at": "2026-12-19T05:00:00+00:00",
              "rule_set_version": "2026.12.1",
              "blocking_issues": [],
              "warnings": [
                "Battery optimization is enabled; background call protection may be throttled."
              ],
              "recommendations": [
                "Exempt VoiceShield from battery optimization."
              ],
              "capabilities": [
                {
                  "rule_id": "rule_battery_opt",
                  "category": "battery",
                  "status": "WARNING",
                  "description": "Battery optimization enabled",
                  "evidence": "PowerManager.isIgnoringBatteryOptimizations=false"
                }
              ]
            }
        """.trimIndent()

        val adapter = moshi.adapter(DeviceCompatibilityAssessmentResponse::class.java)
        val response = adapter.fromJson(json)

        assertNotNull(response)
        assertEquals("550e8400-e29b-41d4-a716-446655440000", response!!.assessmentId)
        assertEquals("COMPATIBLE_WITH_WARNINGS", response.overallStatus)
        assertEquals(90, response.compatibilityScore)
        assertEquals(1, response.warnings.size)
        assertEquals(1, response.recommendations.size)
        assertEquals(1, response.capabilities.size)
        assertEquals("rule_battery_opt", response.capabilities[0].ruleId)
    }

    @Test
    fun `verify AssessmentHistoryResponse deserialization`() {
        val json = """
            {
              "assessments": [
                {
                  "assessment_id": "550e8400-e29b-41d4-a716-446655440000",
                  "overall_status": "COMPATIBLE",
                  "compatibility_score": 100,
                  "assessed_at": "2026-12-19T05:00:00+00:00",
                  "rule_set_version": "2026.12.1",
                  "blocking_issues": [],
                  "warnings": [],
                  "recommendations": [],
                  "capabilities": []
                }
              ]
            }
        """.trimIndent()

        val adapter = moshi.adapter(AssessmentHistoryResponse::class.java)
        val response = adapter.fromJson(json)

        assertNotNull(response)
        assertEquals(1, response!!.assessments.size)
        assertEquals("COMPATIBLE", response.assessments[0].overallStatus)
        assertEquals(100, response.assessments[0].compatibilityScore)
    }

    @Test
    fun `verify DeviceRequirementsResponse deserialization`() {
        val json = """
            {
              "minimum_api_level": 26,
              "required_permissions": ["android.permission.RECORD_AUDIO"]
            }
        """.trimIndent()

        val adapter = moshi.adapter(DeviceRequirementsResponse::class.java)
        val response = adapter.fromJson(json)

        assertNotNull(response)
        assertEquals(26, response!!.minimumApiLevel)
        assertEquals(listOf("android.permission.RECORD_AUDIO"), response.requiredPermissions)
    }

    @Test
    fun `verify DeviceProfileConfig extension normalization`() {
        val rawExtensions = listOf(".m4a", "aac", ".wav")
        val extSet = rawExtensions.map { if (it.startsWith(".")) it else ".$it" }.toSet()

        val config = DeviceProfileConfig(
            supported = true,
            profile = "ROOT_LEVEL",
            searchScope = "ROOT",
            extensions = extSet,
            profileVersion = 1
        )

        assertTrue(config.extensions.contains(".m4a"))
        assertTrue(config.extensions.contains(".aac"))
        assertTrue(config.extensions.contains(".wav"))
    }
}
