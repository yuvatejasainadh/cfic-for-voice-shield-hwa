package com.example.services.call

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.SettingsRepository
import com.example.data.repository.SetupState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SetupAutoAnalyzeUXTest {

    private lateinit var context: Context
    private lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        settingsRepository = SettingsRepository(context)
    }

    @Test
    fun `Test 1 - Completing setup automatically enables Auto Analyze Calls`() = runBlocking {
        // Initially incomplete setup
        settingsRepository.resetSetup()
        settingsRepository.setAutoAnalyzeCalls(false)
        assertFalse(settingsRepository.autoAnalyzeCalls.first())

        // Transition to READY
        settingsRepository.setSetupState(SetupState.READY)

        // Assert Auto Analyze Calls is automatically enabled
        assertTrue(settingsRepository.isAutoAnalyzeEnabled())
        assertTrue(settingsRepository.autoAnalyzeCalls.first())
    }

    @Test
    fun `Test 2 - Incomplete setup does not automatically enable Auto Analyze Calls`() = runBlocking {
        settingsRepository.resetSetup()
        settingsRepository.setAutoAnalyzeCalls(false)

        settingsRepository.setSetupState(SetupState.CHECKING_COMPATIBILITY)
        assertFalse(settingsRepository.autoAnalyzeCalls.first())

        settingsRepository.setSetupState(SetupState.WAITING_FOR_FOLDER_PERMISSION)
        assertFalse(settingsRepository.autoAnalyzeCalls.first())
    }

    @Test
    fun `Test 3 - User can manually disable Auto Analyze Calls after setup without force override`() = runBlocking {
        settingsRepository.setSetupState(SetupState.READY)
        assertTrue(settingsRepository.isAutoAnalyzeEnabled())

        // User manually toggles OFF
        settingsRepository.setAutoAnalyzeCalls(false)
        assertFalse(settingsRepository.isAutoAnalyzeEnabled())
        assertFalse(settingsRepository.autoAnalyzeCalls.first())

        // Re-instantiating repository (app restart simulation) preserves OFF
        val newRepo = SettingsRepository(context)
        assertFalse(newRepo.isAutoAnalyzeEnabled())
    }

    @Test
    fun `Test 4 - Auto Analyze Calls enabled state persists across app restart`() = runBlocking {
        settingsRepository.setSetupState(SetupState.READY)
        assertTrue(settingsRepository.isAutoAnalyzeEnabled())

        // App restart simulation
        val restartedRepo = SettingsRepository(context)
        assertTrue(restartedRepo.isAutoAnalyzeEnabled())
        assertTrue(restartedRepo.autoAnalyzeCalls.first())
    }

    @Test
    fun `Test 5 - Idempotent setup READY transitions do not cause side effects`() = runBlocking {
        settingsRepository.setSetupState(SetupState.READY)
        assertTrue(settingsRepository.isAutoAnalyzeEnabled())

        // Duplicate READY calls
        settingsRepository.setSetupState(SetupState.READY)
        settingsRepository.setSetupState(SetupState.READY)

        assertTrue(settingsRepository.isAutoAnalyzeEnabled())
        assertTrue(settingsRepository.isSetupCompleted())
    }
}
