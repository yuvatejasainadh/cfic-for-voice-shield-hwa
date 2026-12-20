package com.example.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.SettingsRepository
import com.example.domain.model.AnalysisReport
import com.example.services.call.RealtimeDiagnosticInfo
import com.example.services.call.RealtimeMonitor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class HomeViewModel(
    private val analysisRepository: AnalysisRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val realtimeState: StateFlow<RealtimeDiagnosticInfo> = RealtimeMonitor.state
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = RealtimeDiagnosticInfo()
        )

    val recentAnalyses: StateFlow<List<AnalysisReport>> = analysisRepository.recentHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val autoRecordCalls: StateFlow<Boolean> = settingsRepository.autoRecordCalls
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = false
        )

    private val _backendStatus = MutableStateFlow("CHECKING")
    val backendStatus: StateFlow<String> = _backendStatus.asStateFlow()

    private val _detectorVersion = MutableStateFlow("v1.0.0")
    val detectorVersion: StateFlow<String> = _detectorVersion.asStateFlow()

    private var healthJob: Job? = null

    init {
        startForegroundHealthMonitoring()
    }

    fun startForegroundHealthMonitoring() {
        healthJob?.cancel()
        healthJob = viewModelScope.launch {
            while (isActive) {
                performHealthCheck()
                delay(60_000L)
            }
        }
    }

    fun pauseForegroundHealthMonitoring() {
        healthJob?.cancel()
        healthJob = null
    }

    fun checkBackendHealth() {
        performHealthCheck()
    }

    fun performHealthCheck() {
        viewModelScope.launch {
            _backendStatus.value = "CHECKING"
            val directResult = analysisRepository.checkDirectHealth()
            if (directResult.isSuccess) {
                _backendStatus.value = "READY"
                _detectorVersion.value = "v2.0"
            } else {
                val ex = directResult.exceptionOrNull()
                if (ex is java.net.UnknownHostException || ex is java.net.ConnectException) {
                    _backendStatus.value = "NO_INTERNET"
                } else {
                    val readyResult = analysisRepository.checkBackendReadiness()
                    if (readyResult.isSuccess) {
                        val ready = readyResult.getOrNull()
                        _backendStatus.value = if (ready?.status == "ready") "READY" else "CONNECTED"
                        val ver = ready?.modelVersion
                        if (!ver.isNullOrEmpty()) {
                            _detectorVersion.value = "v$ver"
                        }
                    } else {
                        _backendStatus.value = "OFFLINE"
                    }
                }
            }
        }
    }

    fun toggleAutoRecord(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoRecordCalls(enabled)
        }
    }
}
