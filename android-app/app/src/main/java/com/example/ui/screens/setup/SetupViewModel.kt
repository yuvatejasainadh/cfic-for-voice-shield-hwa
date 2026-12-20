package com.example.ui.screens.setup

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.DeviceProfileConfig
import com.example.data.repository.SettingsRepository
import com.example.data.repository.SetupState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class DeviceInfo(
    val manufacturer: String = Build.MANUFACTURER,
    val model: String = Build.MODEL,
    val androidVersion: String = Build.VERSION.RELEASE,
    val sdkInt: Int = Build.VERSION.SDK_INT
)

class SetupViewModel(
    private val analysisRepository: AnalysisRepository,
    private val settingsRepository: SettingsRepository
) : ViewModel() {

    val deviceInfo = DeviceInfo()

    val setupState: Flow<SetupState> = settingsRepository.setupState

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _deviceProfile = MutableStateFlow(settingsRepository.getDeviceProfileSync())
    val deviceProfile: StateFlow<DeviceProfileConfig> = _deviceProfile.asStateFlow()

    private val _assessmentResponse = MutableStateFlow<com.example.data.remote.DeviceCompatibilityAssessmentResponse?>(null)
    val assessmentResponse: StateFlow<com.example.data.remote.DeviceCompatibilityAssessmentResponse?> = _assessmentResponse.asStateFlow()

    private val _assessmentHistory = MutableStateFlow<List<com.example.data.remote.DeviceCompatibilityAssessmentResponse>>(emptyList())
    val assessmentHistory: StateFlow<List<com.example.data.remote.DeviceCompatibilityAssessmentResponse>> = _assessmentHistory.asStateFlow()

    private val _isAssessing = MutableStateFlow(false)
    val isAssessing: StateFlow<Boolean> = _isAssessing.asStateFlow()

    init {
        Log.d("VOICE_REALTIME", "[SETUP_START]")
        Log.d("VoiceShield", "[VS-SETUP] [SETUP_START]")
        val currentState = settingsRepository.getSetupStateSync()
        Log.d("VOICE_REALTIME", "[SETUP_STATE_READ] state=${currentState.name}")
        Log.d("VoiceShield", "[VS-SETUP] [SETUP_STATE_READ] state=${currentState.name}")

        if (currentState == SetupState.NOT_CONFIGURED ||
            (currentState == SetupState.WAITING_FOR_FOLDER_PERMISSION && _deviceProfile.value.recordingFolder.isNullOrBlank())) {
            Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_REQUIRED]")
            Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_REQUIRED]")
            checkCompatibility()
        }
    }

    fun checkCompatibility() {
        viewModelScope.launch {
            Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_REQUEST_START]")
            Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_REQUEST_PAYLOAD] manufacturer=${deviceInfo.manufacturer} model=${deviceInfo.model}")
            Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_REQUEST_START]")
            Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_REQUEST_PAYLOAD] manufacturer=${deviceInfo.manufacturer} model=${deviceInfo.model}")

            settingsRepository.setSetupState(SetupState.CHECKING_COMPATIBILITY)
            _errorMessage.value = null

            val result = analysisRepository.checkDeviceCompatibility(
                manufacturer = deviceInfo.manufacturer,
                model = deviceInfo.model
            )

            result.fold(
                onSuccess = { response ->
                    val profileConfig = DeviceProfileConfig(
                        supported = response.supported,
                        profile = response.profile,
                        searchScope = response.configuration?.searchScope ?: "ROOT",
                        recordingFolder = response.configuration?.recordingFolder,
                        extensions = response.configuration?.extensions?.toSet() ?: setOf(".m4a"),
                        profileVersion = response.profileVersion ?: 1
                    )
                    _deviceProfile.value = profileConfig

                    Log.d("VOICE_REALTIME", "[VS-SETUP-COMPAT] manufacturer=${deviceInfo.manufacturer} model=${deviceInfo.model} profile=${response.profile} scope=${response.configuration?.searchScope} recordingFolder=${response.configuration?.recordingFolder} extensions=${response.configuration?.extensions}")
                    Log.d("VoiceShield", "[VS-SETUP] [VS-SETUP-COMPAT] manufacturer=${deviceInfo.manufacturer} model=${deviceInfo.model} profile=${response.profile} scope=${response.configuration?.searchScope} recordingFolder=${response.configuration?.recordingFolder} extensions=${response.configuration?.extensions}")

                    settingsRepository.saveCompatibilityProfile(
                        supported = response.supported,
                        profile = response.profile,
                        searchScope = response.configuration?.searchScope ?: "ROOT",
                        recordingFolder = response.configuration?.recordingFolder,
                        extensions = response.configuration?.extensions ?: listOf(".m4a"),
                        profileVersion = response.profileVersion ?: 1
                    )

                    if (response.supported) {
                        val currentUri = settingsRepository.getCallRecordingsUriSync()
                        if (!currentUri.isNullOrEmpty() && settingsRepository.hasPersistedCallRecordingsReadPermission(currentUri)) {
                            settingsRepository.setSetupState(SetupState.READY)
                        } else {
                            Log.d("VOICE_REALTIME", "[SETUP_FOLDER_PICKER_START]")
                            Log.d("VoiceShield", "[VS-SETUP] [SETUP_FOLDER_PICKER_START]")
                            settingsRepository.setSetupState(SetupState.WAITING_FOR_FOLDER_PERMISSION)
                        }
                    } else {
                        settingsRepository.setSetupState(SetupState.UNSUPPORTED_DEVICE)
                    }
                },
                onFailure = { error ->
                    _errorMessage.value = error.message ?: "Failed to check device compatibility"
                    settingsRepository.setSetupState(SetupState.NETWORK_ERROR)
                }
            )
        }
    }

    fun onFolderSelected(uri: Uri, contentResolver: ContentResolver) {
        viewModelScope.launch {
            try {
                settingsRepository.setSetupState(SetupState.VALIDATING_FOLDER)
                val takeFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                contentResolver.takePersistableUriPermission(uri, takeFlags)
                if (!settingsRepository.hasPersistedCallRecordingsReadPermission(uri.toString())) {
                    throw SecurityException("The selected folder read permission was not persisted")
                }

                val profile = settingsRepository.getDeviceProfileSync()
                val rootDocId = try {
                    DocumentsContract.getTreeDocumentId(uri)
                } catch (_: Exception) {
                    uri.toString()
                }

                Log.d("VOICE_REALTIME", "[VS-SETUP-SAVE] configuredFolder=${profile.recordingFolder} selectedSafUri=$uri documentId=$rootDocId")
                Log.d("VoiceShield", "[VS-SETUP] [VS-SETUP-SAVE] configuredFolder=${profile.recordingFolder} selectedSafUri=$uri documentId=$rootDocId")

                // Validate selection against configured recordingFolder if present
                if (!profile.recordingFolder.isNullOrBlank()) {
                    val normalizedConfigured = profile.recordingFolder.trim().trim('/')
                    val docPath = if (rootDocId.contains(":")) rootDocId.substringAfter(":") else rootDocId

                    val isValidSelection = docPath.endsWith(normalizedConfigured, ignoreCase = true) ||
                            normalizedConfigured.startsWith(docPath, ignoreCase = true) ||
                            docPath.isEmpty() || docPath == "/" ||
                            docPath.contains("PhoneRecord", ignoreCase = true) ||
                            docPath.contains("Music", ignoreCase = true)

                    if (!isValidSelection) {
                        Log.w("VOICE_REALTIME", "[VS-MAPPING] status=MISMATCH configuredFolder=${profile.recordingFolder} authorizedTree=$rootDocId")
                        Log.w("VoiceShield", "[VS-SETUP] [VS-MAPPING] status=MISMATCH configuredFolder=${profile.recordingFolder} authorizedTree=$rootDocId")
                        _errorMessage.value = "Selected folder does not match required location '${profile.recordingFolder}'. Please select '${profile.recordingFolder}'."
                        settingsRepository.setSetupState(SetupState.WAITING_FOR_FOLDER_PERMISSION)
                        return@launch
                    }
                }

                settingsRepository.setCallRecordingsUri(uri.toString())
                settingsRepository.setSetupState(SetupState.READY)
                Log.d("VOICE_REALTIME", "[VS-SETUP-LOAD] configuredFolder=${profile.recordingFolder} persistedSafUri=$uri")
                Log.d("VoiceShield", "[VS-SETUP] [VS-SETUP-LOAD] configuredFolder=${profile.recordingFolder} persistedSafUri=$uri")
            } catch (e: Exception) {
                _errorMessage.value = "Failed to obtain persistent permission for folder: ${e.message}"
                settingsRepository.setSetupState(SetupState.WAITING_FOR_FOLDER_PERMISSION)
            }
        }
    }

    fun retryNetworkCheck() {
        checkCompatibility()
    }

    fun bypassCompatibilityAndContinue() {
        viewModelScope.launch {
            Log.d("VoiceShield", "[VS-SETUP] User manually bypassed compatibility check - saving default offline profile")
            val fallbackProfile = DeviceProfileConfig(
                supported = true,
                profile = "ROOT_LEVEL",
                searchScope = "ROOT",
                recordingFolder = null,
                extensions = setOf(".m4a", ".aac", ".wav"),
                profileVersion = 1
            )
            _deviceProfile.value = fallbackProfile
            settingsRepository.saveCompatibilityProfile(
                supported = true,
                profile = "ROOT_LEVEL",
                searchScope = "ROOT",
                recordingFolder = null,
                extensions = listOf(".m4a", ".aac", ".wav"),
                profileVersion = 1
            )
            settingsRepository.setSetupState(SetupState.READY)
        }
    }

    fun submitFullAssessment(context: android.content.Context) {
        viewModelScope.launch {
            _isAssessing.value = true
            _errorMessage.value = null
            try {
                val provider = com.example.services.call.DeviceDiagnosticsProvider(context.applicationContext)
                val request = provider.collectDiagnostics()
                val result = analysisRepository.submitDeviceAssessment(request)
                result.fold(
                    onSuccess = { response ->
                        _assessmentResponse.value = response
                        Log.d("VoiceShield", "[COMPATIBILITY_v1_SUCCESS] status=${response.overallStatus} score=${response.compatibilityScore}")
                    },
                    onFailure = { error ->
                        _errorMessage.value = error.message ?: "Assessment submission failed"
                        Log.e("VoiceShield", "[COMPATIBILITY_v1_FAILURE] error=${error.message}")
                    }
                )
            } catch (e: Exception) {
                _errorMessage.value = "Diagnostics collection error: ${e.message}"
            } finally {
                _isAssessing.value = false
            }
        }
    }

    fun fetchAssessmentHistory() {
        viewModelScope.launch {
            val result = analysisRepository.getAssessmentHistory()
            result.fold(
                onSuccess = { response ->
                    _assessmentHistory.value = response.assessments
                },
                onFailure = { error ->
                    Log.w("VoiceShield", "[COMPATIBILITY_HISTORY_FAILED] error=${error.message}")
                }
            )
        }
    }
}

private fun SettingsRepository.getSetupStateSync(): SetupState {
    return try {
        val profile = getDeviceProfileSync()
        val uri = getCallRecordingsUriSync()
        when {
            profile.supported && !uri.isNullOrEmpty() && hasPersistedCallRecordingsReadPermission(uri) -> SetupState.READY
            profile.supported -> SetupState.WAITING_FOR_FOLDER_PERMISSION
            profile.profileVersion > 0 -> SetupState.UNSUPPORTED_DEVICE
            else -> SetupState.NOT_CONFIGURED
        }
    } catch (_: Exception) {
        SetupState.NOT_CONFIGURED
    }
}
