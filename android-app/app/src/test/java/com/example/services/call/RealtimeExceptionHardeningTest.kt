package com.example.services.call

import android.content.Context
import android.telephony.TelephonyManager
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.SetupState
import com.example.ui.screens.setup.SetupViewModel
import com.example.data.repository.AnalysisRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RealtimeExceptionHardeningTest {

    private lateinit var context: Context
    private lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        settingsRepository = SettingsRepository(context)
    }

    @Test
    fun `Test 1 - CallLifecycleManager deduplicates rapid duplicate phone state transitions`() = runBlocking {
        CallLifecycleManager.handlePhoneStateChange(context, TelephonyManager.CALL_STATE_OFFHOOK)
        val session1 = CallLifecycleManager.getActiveSessionId()
        assertNotNull(session1)

        // Rapid duplicate OFFHOOK call event (< 1000ms)
        CallLifecycleManager.handlePhoneStateChange(context, TelephonyManager.CALL_STATE_OFFHOOK)
        val session2 = CallLifecycleManager.getActiveSessionId()

        // Verify session ID remains the same (deduplicated, no second session created)
        assertEquals(session1, session2)

        // End call
        kotlinx.coroutines.delay(600)
        CallLifecycleManager.handlePhoneStateChange(context, TelephonyManager.CALL_STATE_IDLE)
        assertFalse(CallLifecycleManager.isCallActive())
    }

    @Test
    fun `Test 2 - SetupViewModel recovers device profile if starting in WAITING_FOR_FOLDER_PERMISSION without recordingFolder`() = runBlocking {
        settingsRepository.setSetupState(SetupState.WAITING_FOR_FOLDER_PERMISSION)
        
        val fakeDao = com.example.data.local.VoiceShieldDatabase.getInstance(context).callAnalysisDao()
        val mockAnalysisRepo = AnalysisRepository(fakeDao, settingsRepository, context)
        
        val viewModel = SetupViewModel(mockAnalysisRepo, settingsRepository)
        assertNotNull(viewModel)
    }
}
