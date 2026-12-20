package com.example.ui.screens.live

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.remote.CficAnalysisMode
import com.example.data.remote.CficServerResponse
import com.example.data.repository.CficAudioAnalysisRepository
import com.example.data.repository.CficSessionState
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AnalysisReport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class LiveAnalysisViewModel(
    private val cficRepository: CficAudioAnalysisRepository,
    private val settingsRepository: SettingsRepository? = null
) : ViewModel() {

    private val initialMode = settingsRepository?.getAnalysisModeSync() ?: CficAnalysisMode.DEEPFAKE_DETECTION
    private val _selectedMode = MutableStateFlow(initialMode)
    val selectedMode: StateFlow<CficAnalysisMode> = _selectedMode.asStateFlow()

    val sessionState: StateFlow<CficSessionState> = cficRepository.sessionState
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = CficSessionState.IDLE
        )

    val latestReport: StateFlow<AnalysisReport?> = cficRepository.latestReport
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val latestServerResponse: StateFlow<CficServerResponse?> = cficRepository.latestServerResponse
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val errorMessage: StateFlow<String?> = cficRepository.errorMessage
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val partialSuccessWarning: StateFlow<String?> = cficRepository.partialSuccessWarning
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val amplitudeLevel: StateFlow<Float> = cficRepository.amplitudeLevel
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0f
        )

    val isRecording: StateFlow<Boolean> = cficRepository.isRecording
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    fun selectMode(mode: CficAnalysisMode) {
        if (sessionState.value == CficSessionState.IDLE || sessionState.value == CficSessionState.COMPLETED || sessionState.value == CficSessionState.ERROR) {
            _selectedMode.value = mode
            settingsRepository?.let { repo ->
                viewModelScope.launch {
                    repo.setAnalysisMode(mode)
                }
            }
        }
    }

    fun hasMicPermission(): Boolean {
        return cficRepository.hasMicPermission()
    }

    fun startAnalysis(customUrl: String? = null, customApiKey: String? = null) {
        cficRepository.startAnalysisSession(
            mode = _selectedMode.value,
            customUrl = customUrl,
            customApiKey = customApiKey
        )
    }

    fun stopAnalysis() {
        cficRepository.stopAnalysisSession()
    }

    fun resetSession() {
        cficRepository.resetSession()
    }
}
