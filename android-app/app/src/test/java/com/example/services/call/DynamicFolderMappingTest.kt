package com.example.services.call

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.DeviceCompatibilityResponse
import com.example.data.repository.DeviceProfileConfig
import com.example.data.repository.SettingsRepository
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class DynamicFolderMappingTest {

    private lateinit var context: Context
    private lateinit var settingsRepository: SettingsRepository
    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        settingsRepository = SettingsRepository(context)
    }

    @Test
    fun `Test 1 - Parse backend compatibility response containing recording_folder`() {
        val json = """
            {
              "supported": true,
              "profile": "SUB_FOLDER",
              "configuration": {
                "search_scope": "SUB_FOLDER",
                "recording_folder": "Music/PhoneRecord",
                "extensions": [".aac"]
              },
              "profile_version": 1
            }
        """.trimIndent()

        val adapter = moshi.adapter(DeviceCompatibilityResponse::class.java)
        val response = adapter.fromJson(json)

        assertNotNull(response)
        assertTrue(response!!.supported)
        assertEquals("SUB_FOLDER", response.profile)
        assertEquals("SUB_FOLDER", response.configuration?.searchScope)
        assertEquals("Music/PhoneRecord", response.configuration?.recordingFolder)
        assertEquals(listOf(".aac"), response.configuration?.extensions)
    }

    @Test
    fun `Test 2 - Persist and reload recording_folder in SettingsRepository`() {
        kotlinx.coroutines.runBlocking {
            settingsRepository.saveCompatibilityProfile(
                supported = true,
                profile = "SUB_FOLDER",
                searchScope = "SUB_FOLDER",
                recordingFolder = "Music/PhoneRecord",
                extensions = listOf(".aac"),
                profileVersion = 1
            )
        }

        val retrievedProfile = settingsRepository.getDeviceProfileSync()
        assertEquals("SUB_FOLDER", retrievedProfile.profile)
        assertEquals("SUB_FOLDER", retrievedProfile.searchScope)
        assertEquals("Music/PhoneRecord", retrievedProfile.recordingFolder)
        assertTrue(retrievedProfile.extensions.contains(".aac"))
    }

    @Test
    fun `Test 3 - Root SAF resolution for parent tree URI`() {
        val discovery = SystemRecordingDiscovery(context)
        val (resolvedDocId, status) = discovery.resolveRecordingDocId("primary:", "Music/PhoneRecord")

        assertEquals("RESOLVED", status)
        assertEquals("primary:Music/PhoneRecord", resolvedDocId)
    }

    @Test
    fun `Test 4 - Exact folder SAF URI no double append`() {
        val discovery = SystemRecordingDiscovery(context)
        val (resolvedDocId, status) = discovery.resolveRecordingDocId("primary:Music/PhoneRecord", "Music/PhoneRecord")

        assertEquals("RESOLVED", status)
        assertEquals("primary:Music/PhoneRecord", resolvedDocId)
    }

    @Test
    fun `Test 5 - Unrelated folder selection produces MAPPING_MISMATCH`() {
        val discovery = SystemRecordingDiscovery(context)
        val (resolvedDocId, status) = discovery.resolveRecordingDocId("primary:Download", "Music/PhoneRecord")

        assertEquals("MISMATCH", status)
        assertNull(resolvedDocId)
    }

    @Test
    fun `Test 6 - Missing configured folder handling with unconfigured recordingFolder`() {
        val discovery = SystemRecordingDiscovery(context)
        val (resolvedDocId, status) = discovery.resolveRecordingDocId("primary:Music", null)

        assertEquals("UNCONFIGURED", status)
        assertEquals("primary:Music", resolvedDocId)
    }

    @Test
    fun `Test 7 - Backward compatibility when recording_folder is null in json`() {
        val json = """
            {
              "supported": true,
              "profile": "ROOT_LEVEL",
              "configuration": {
                "search_scope": "ROOT",
                "extensions": [".m4a"]
              },
              "profile_version": 1
            }
        """.trimIndent()

        val adapter = moshi.adapter(DeviceCompatibilityResponse::class.java)
        val response = adapter.fromJson(json)

        assertNotNull(response)
        assertNull(response!!.configuration?.recordingFolder)
        assertEquals("ROOT", response.configuration?.searchScope)
    }

    @Test
    fun `Test 8 - Real recording candidate evaluation`() {
        val now = System.currentTimeMillis()
        val candidate = CandidateRecording(
            uri = Uri.parse("content://media/external/audio/media/1001"),
            displayName = "Call_20260929_142500.aac",
            filePath = "/storage/emulated/0/Music/PhoneRecord/Call_20260929_142500.aac",
            size = 124000L,
            dateModifiedMs = now,
            durationMs = 30000L
        )

        val session = CallSession(
            sessionId = "session-test-8",
            startTimestamp = now - 5000,
            direction = CallDirection.OUTGOING
        )

        val result = RecordingMatcher.evaluateCandidate(context, session, candidate)
        assertNotNull(result)
        assertTrue(result.score > 0)
    }
}
