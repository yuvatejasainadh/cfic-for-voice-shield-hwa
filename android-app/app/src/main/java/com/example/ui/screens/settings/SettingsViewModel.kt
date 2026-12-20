package com.example.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AuthRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.UserProfile
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val authRepository: AuthRepository? = null
) : ViewModel() {

    val userProfile: StateFlow<UserProfile?> = authRepository?.userProfile
        ?: kotlinx.coroutines.flow.MutableStateFlow(null)

    val autoRecordCalls: StateFlow<Boolean> = settingsRepository.autoAnalyzeCalls
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    val callRecordingsUri: StateFlow<String?> = settingsRepository.callRecordingsUri
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )
        
    val notificationsEnabled: StateFlow<Boolean> = settingsRepository.notificationsEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    val ttsAlertsEnabled: StateFlow<Boolean> = settingsRepository.ttsAlertsEnabled
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = true
        )

    val ttsLanguage: StateFlow<String> = settingsRepository.ttsLanguage
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = "auto"
        )

    val appLanguage: StateFlow<com.example.ui.theme.AppLanguage> = settingsRepository.appLanguage
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = com.example.ui.theme.AppLanguage.ENGLISH
        )

    val cficWebSocketUrl: StateFlow<String> = settingsRepository.cficWebSocketUrl
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = "wss://cfic-api.yuvatejasainadh.me/ws/analyze"
        )

    val cficApiKey: StateFlow<String> = settingsRepository.cficApiKey
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = ""
        )

    val analysisMode: StateFlow<com.example.data.remote.CficAnalysisMode> = settingsRepository.analysisMode
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = com.example.data.remote.CficAnalysisMode.DEEPFAKE_DETECTION
        )

    fun setAnalysisMode(mode: com.example.data.remote.CficAnalysisMode) {
        viewModelScope.launch {
            settingsRepository.setAnalysisMode(mode)
        }
    }

    fun setCficWebSocketUrl(url: String) {
        viewModelScope.launch {
            settingsRepository.setCficWebSocketUrl(url)
        }
    }

    fun setCficApiKey(apiKey: String) {
        viewModelScope.launch {
            settingsRepository.setCficApiKey(apiKey)
        }
    }

    fun setAutoRecordCalls(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoAnalyzeCalls(enabled)
        }
    }

    fun setCallRecordingsUri(uriString: String?) {
        viewModelScope.launch {
            settingsRepository.setCallRecordingsUri(uriString)
        }
    }
    
    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setNotificationsEnabled(enabled)
        }
    }

    fun setTtsAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setTtsAlertsEnabled(enabled)
        }
    }

    fun setTtsLanguage(language: String) {
        viewModelScope.launch {
            settingsRepository.setTtsLanguage(language)
        }
    }

    fun setAppLanguage(language: com.example.ui.theme.AppLanguage) {
        viewModelScope.launch {
            settingsRepository.setAppLanguage(language)
        }
    }

    fun logout() {
        authRepository?.logout()
        viewModelScope.launch {
            settingsRepository.resetSetup()
        }
    }
}
