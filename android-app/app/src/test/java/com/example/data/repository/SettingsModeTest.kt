package com.example.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.remote.CficAnalysisMode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SettingsModeTest {

    private lateinit var settingsRepository: SettingsRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        settingsRepository = SettingsRepository(context)
    }

    @Test
    fun `verify default analysis mode is deepfake_detection on fresh install`() {
        val defaultMode = settingsRepository.getAnalysisModeSync()
        assertEquals(CficAnalysisMode.DEEPFAKE_DETECTION, defaultMode)
    }

    @Test
    fun `verify analysis mode preference persists across settings changes`() = runBlocking {
        settingsRepository.setAnalysisMode(CficAnalysisMode.RISK_ASSESSMENT)
        assertEquals(CficAnalysisMode.RISK_ASSESSMENT, settingsRepository.getAnalysisModeSync())

        settingsRepository.setAnalysisMode(CficAnalysisMode.COMBINED)
        assertEquals(CficAnalysisMode.COMBINED, settingsRepository.getAnalysisModeSync())

        settingsRepository.setAnalysisMode(CficAnalysisMode.DEEPFAKE_DETECTION)
        assertEquals(CficAnalysisMode.DEEPFAKE_DETECTION, settingsRepository.getAnalysisModeSync())
    }

    @Test
    fun `verify invalid mode string falls back safely to deepfake_detection`() {
        val parsedMode = CficAnalysisMode.fromValue("invalid_mode_string")
        assertEquals(CficAnalysisMode.DEEPFAKE_DETECTION, parsedMode)

        val nullParsedMode = CficAnalysisMode.fromValue(null)
        assertEquals(CficAnalysisMode.DEEPFAKE_DETECTION, nullParsedMode)
    }
}
