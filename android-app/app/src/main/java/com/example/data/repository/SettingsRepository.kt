package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AutoAnalyzeStatus {
    DISABLED,
    ENABLED,
    PERMISSION_REQUIRED,
    RECORDING_ACCESS_REQUIRED,
    UNSUPPORTED,
    ERROR
}

enum class SetupState {
    NOT_CONFIGURED,
    CHECKING_COMPATIBILITY,
    SUPPORTED,
    WAITING_FOR_FOLDER_PERMISSION,
    VALIDATING_FOLDER,
    READY,
    UNSUPPORTED_DEVICE,
    NETWORK_ERROR
}

data class DeviceProfileConfig(
    val supported: Boolean = false,
    val profile: String? = null, // ROOT_LEVEL, SUB_FOLDER
    val searchScope: String? = "ROOT", // ROOT, SUB_FOLDER
    val recordingFolder: String? = null, // e.g. "Music/PhoneRecord"
    val extensions: Set<String> = setOf(".m4a"),
    val profileVersion: Int = 0
)

class SettingsRepository(context: Context) {

    private val appContext = context.applicationContext

    private val prefs: SharedPreferences =
        context.getSharedPreferences("voiceshield_settings", Context.MODE_PRIVATE)

    private val _autoAnalyzeCalls = MutableStateFlow(prefs.getBoolean(KEY_AUTO_ANALYZE_CALLS, false))
    val autoAnalyzeCalls: Flow<Boolean> = _autoAnalyzeCalls.asStateFlow()
    val autoRecordCalls: Flow<Boolean> = _autoAnalyzeCalls.asStateFlow() // Backwards-compatible alias

    private val _callRecordingsUri = MutableStateFlow(prefs.getString(KEY_CALL_RECORDINGS_URI, null))
    val callRecordingsUri: Flow<String?> = _callRecordingsUri.asStateFlow()

    private val rawSavedUrl = prefs.getString(KEY_BASE_URL, null)
    private val effectiveBaseUrl = if (rawSavedUrl.isNullOrEmpty() || rawSavedUrl.contains("asteriontechnologies.tech") || rawSavedUrl.contains("voice-api.yuvatejasainadh.me")) {
        com.example.BuildConfig.BASE_URL.also {
            prefs.edit().putString(KEY_BASE_URL, it).apply()
            Log.d("VOICE_REALTIME", "[DOMAIN_MIGRATION] Migrated legacy saved URL '$rawSavedUrl' -> '$it'")
        }
    } else {
        rawSavedUrl
    }

    private val _baseUrl = MutableStateFlow(effectiveBaseUrl)
    val baseUrl: Flow<String> = _baseUrl.asStateFlow()

    private val savedCficUrl = prefs.getString(KEY_CFIC_WEBSOCKET_URL, null)
    private val defaultCficUrl = "wss://vacations-daughters-lanes-deposit.trycloudflare.com/ws/analyze"
    private val effectiveCficUrl = if (savedCficUrl.isNullOrEmpty() || savedCficUrl.contains("trycloudflare.com") || savedCficUrl.contains("10.104") || savedCficUrl.contains("yuvatejasainadh.me")) {
        defaultCficUrl.also {
            prefs.edit().putString(KEY_CFIC_WEBSOCKET_URL, it).apply()
            Log.d("VOICE_REALTIME", "[URL_MIGRATION] Migrated saved WSS URL '$savedCficUrl' -> '$it'")
        }
    } else {
        savedCficUrl
    }
    private val _cficWebSocketUrl = MutableStateFlow(effectiveCficUrl)
    val cficWebSocketUrl: Flow<String> = _cficWebSocketUrl.asStateFlow()

    private val savedCficApiKey = prefs.getString(KEY_CFIC_API_KEY, null)
    private val defaultCficApiKey = "cfic-for-voice-shield-hack-with-aditya-2026"
    private val effectiveCficApiKey = savedCficApiKey ?: defaultCficApiKey
    private val _cficApiKey = MutableStateFlow(effectiveCficApiKey)
    val cficApiKey: Flow<String> = _cficApiKey.asStateFlow()

    private val savedAnalysisModeStr = prefs.getString(KEY_ANALYSIS_MODE, null)
    private val initialAnalysisMode = com.example.data.remote.CficAnalysisMode.fromValue(savedAnalysisModeStr)
    private val _analysisMode = MutableStateFlow(initialAnalysisMode)
    val analysisMode: Flow<com.example.data.remote.CficAnalysisMode> = _analysisMode.asStateFlow()

    private val _sensitivity = MutableStateFlow(prefs.getString(KEY_SENSITIVITY, "Normal") ?: "Normal")
    val sensitivity: Flow<String> = _sensitivity.asStateFlow()

    private val _notificationsEnabled = MutableStateFlow(prefs.getBoolean(KEY_NOTIFICATIONS, true))
    val notificationsEnabled: Flow<Boolean> = _notificationsEnabled.asStateFlow()

    private val _vibrationEnabled = MutableStateFlow(prefs.getBoolean(KEY_VIBRATION, true))
    val vibrationEnabled: Flow<Boolean> = _vibrationEnabled.asStateFlow()

    private val _ttsAlertsEnabled = MutableStateFlow(prefs.getBoolean(KEY_TTS_ALERTS_ENABLED, true))
    val ttsAlertsEnabled: Flow<Boolean> = _ttsAlertsEnabled.asStateFlow()

    private val _ttsLanguage = MutableStateFlow(prefs.getString(KEY_TTS_LANGUAGE, "auto") ?: "auto")
    val ttsLanguage: Flow<String> = _ttsLanguage.asStateFlow()

    private val savedAppLang = prefs.getString(KEY_APP_LANGUAGE, "en")
    private val _appLanguage = MutableStateFlow(com.example.ui.theme.AppLanguage.fromCode(savedAppLang))
    val appLanguage: Flow<com.example.ui.theme.AppLanguage> = _appLanguage.asStateFlow()

    private val initialSetupState = try {
        val saved = prefs.getString(KEY_SETUP_STATE, null)
        if (saved != null) {
            SetupState.valueOf(saved)
        } else if (prefs.getBoolean(KEY_SETUP_COMPLETED, false)) {
            SetupState.READY
        } else {
            SetupState.NOT_CONFIGURED
        }
    } catch (_: Exception) {
        SetupState.NOT_CONFIGURED
    }

    private val _setupState = MutableStateFlow(initialSetupState)
    val setupState: Flow<SetupState> = _setupState.asStateFlow()

    init {
        Log.d("VOICE_REALTIME", "[SETUP_STATE_READ] state=${initialSetupState.name}")
        Log.d("VoiceShield", "[VS-SETUP] [SETUP_STATE_READ] state=${initialSetupState.name}")
    }

    fun isAutoAnalyzeEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_ANALYZE_CALLS, true)
    
    fun isLegacyPostCallEnabled(): Boolean = prefs.getBoolean(KEY_DEBUG_LEGACY_POST_CALL, false)

    fun getCallRecordingsUriSync(): String? = prefs.getString(KEY_CALL_RECORDINGS_URI, null)

    fun hasPersistedCallRecordingsReadPermission(uriString: String? = getCallRecordingsUriSync()): Boolean {
        if (uriString.isNullOrBlank()) return false
        return try {
            val expected = android.net.Uri.parse(uriString).normalizeScheme()
            appContext.contentResolver.persistedUriPermissions.any { permission ->
                permission.isReadPermission && permission.uri.normalizeScheme() == expected
            }
        } catch (_: Exception) {
            false
        }
    }

    fun getRecordingFolderSync(): String? = prefs.getString(KEY_DEVICE_RECORDING_FOLDER, null)

    fun isSetupCompleted(): Boolean {
        return prefs.getBoolean(KEY_SETUP_COMPLETED, false) || _setupState.value == SetupState.READY
    }

    fun getDeviceProfileSync(): DeviceProfileConfig {
        return DeviceProfileConfig(
            supported = prefs.getBoolean(KEY_DEVICE_SUPPORTED, false),
            profile = prefs.getString(KEY_DEVICE_PROFILE, null),
            searchScope = prefs.getString(KEY_DEVICE_SEARCH_SCOPE, "ROOT"),
            recordingFolder = prefs.getString(KEY_DEVICE_RECORDING_FOLDER, null),
            extensions = prefs.getStringSet(KEY_DEVICE_EXTENSIONS, setOf(".m4a")) ?: setOf(".m4a"),
            profileVersion = prefs.getInt(KEY_PROFILE_VERSION, 0)
        )
    }

    suspend fun setSetupState(state: SetupState) {
        Log.d("VOICE_REALTIME", "[SETUP_STATE_TRANSITION] state=${state.name}")
        Log.d("VoiceShield", "[VS-SETUP] [SETUP_STATE_TRANSITION] state=${state.name}")
        prefs.edit().putString(KEY_SETUP_STATE, state.name).apply()
        if (state == SetupState.READY) {
            prefs.edit().putBoolean(KEY_SETUP_COMPLETED, true).apply()
            setAutoAnalyzeCalls(true)
            Log.d("VOICE_REALTIME", "[SETUP_COMPLETE] Auto Analyze Calls enabled")
            Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPLETE] Auto Analyze Calls enabled")
        } else if (state == SetupState.NOT_CONFIGURED || state == SetupState.UNSUPPORTED_DEVICE) {
            prefs.edit().putBoolean(KEY_SETUP_COMPLETED, false).apply()
        }
        _setupState.value = state
    }

    suspend fun saveCompatibilityProfile(
        supported: Boolean,
        profile: String?,
        searchScope: String?,
        recordingFolder: String? = null,
        extensions: List<String>,
        profileVersion: Int
    ) {
        val extSet = extensions.map { if (it.startsWith(".")) it else ".$it" }.toSet()
        val editor = prefs.edit()
            .putBoolean(KEY_DEVICE_SUPPORTED, supported)
            .putString(KEY_DEVICE_PROFILE, profile)
            .putString(KEY_DEVICE_SEARCH_SCOPE, searchScope)
            .putStringSet(KEY_DEVICE_EXTENSIONS, extSet)
            .putInt(KEY_PROFILE_VERSION, profileVersion)

        if (recordingFolder != null) {
            editor.putString(KEY_DEVICE_RECORDING_FOLDER, recordingFolder)
        } else {
            editor.remove(KEY_DEVICE_RECORDING_FOLDER)
        }
        editor.apply()

        Log.d("VOICE_REALTIME", "[SETUP_COMPATIBILITY_PERSISTED] supported=$supported profile=$profile scope=$searchScope folder=$recordingFolder exts=$extSet version=$profileVersion")
        Log.d("VoiceShield", "[VS-SETUP] [SETUP_COMPATIBILITY_PERSISTED] supported=$supported profile=$profile scope=$searchScope folder=$recordingFolder exts=$extSet version=$profileVersion")
    }

    suspend fun resetSetup() {
        prefs.edit()
            .remove(KEY_SETUP_STATE)
            .remove(KEY_SETUP_COMPLETED)
            .remove(KEY_DEVICE_SUPPORTED)
            .remove(KEY_DEVICE_PROFILE)
            .remove(KEY_DEVICE_SEARCH_SCOPE)
            .remove(KEY_DEVICE_RECORDING_FOLDER)
            .remove(KEY_DEVICE_EXTENSIONS)
            .remove(KEY_PROFILE_VERSION)
            .apply()
        _setupState.value = SetupState.NOT_CONFIGURED
    }

    suspend fun setAutoAnalyzeCalls(value: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_ANALYZE_CALLS, value).apply()
        _autoAnalyzeCalls.value = value
    }

    suspend fun setLegacyPostCall(value: Boolean) {
        prefs.edit().putBoolean(KEY_DEBUG_LEGACY_POST_CALL, value).apply()
    }

    suspend fun setAutoRecordCalls(value: Boolean) {
        setAutoAnalyzeCalls(value)
    }

    suspend fun setCallRecordingsUri(uriString: String?) {
        prefs.edit().putString(KEY_CALL_RECORDINGS_URI, uriString).apply()
        _callRecordingsUri.value = uriString
    }

    fun isRecordingProcessed(recordingId: String): Boolean {
        val processedSet = prefs.getStringSet(KEY_PROCESSED_RECORDINGS, emptySet()) ?: emptySet()
        return processedSet.contains(recordingId)
    }

    fun markRecordingProcessed(recordingId: String) {
        val processedSet = (prefs.getStringSet(KEY_PROCESSED_RECORDINGS, emptySet()) ?: emptySet()).toMutableSet()
        processedSet.add(recordingId)
        prefs.edit().putStringSet(KEY_PROCESSED_RECORDINGS, processedSet).apply()
    }

    suspend fun setBaseUrl(value: String) {
        prefs.edit().putString(KEY_BASE_URL, value).apply()
        _baseUrl.value = value
    }

    suspend fun setCficWebSocketUrl(value: String) {
        prefs.edit().putString(KEY_CFIC_WEBSOCKET_URL, value).apply()
        _cficWebSocketUrl.value = value
    }

    suspend fun setCficApiKey(value: String) {
        prefs.edit().putString(KEY_CFIC_API_KEY, value).apply()
        _cficApiKey.value = value
    }

    fun getCficWebSocketUrlSync(): String {
        val saved = prefs.getString(KEY_CFIC_WEBSOCKET_URL, null)
        if (saved.isNullOrEmpty() || saved.contains("trycloudflare.com") || saved.contains("10.104") || saved.contains("yuvatejasainadh.me")) {
            prefs.edit().putString(KEY_CFIC_WEBSOCKET_URL, "wss://vacations-daughters-lanes-deposit.trycloudflare.com/ws/analyze").apply()
            return "wss://vacations-daughters-lanes-deposit.trycloudflare.com/ws/analyze"
        }
        return saved
    }

    fun getCficApiKeySync(): String {
        return prefs.getString(KEY_CFIC_API_KEY, null) ?: "cfic-for-voice-shield-hack-with-aditya-2026"
    }

    fun getAnalysisModeSync(): com.example.data.remote.CficAnalysisMode {
        val str = prefs.getString(KEY_ANALYSIS_MODE, null)
        return com.example.data.remote.CficAnalysisMode.fromValue(str)
    }

    suspend fun setAnalysisMode(mode: com.example.data.remote.CficAnalysisMode) {
        prefs.edit().putString(KEY_ANALYSIS_MODE, mode.value).apply()
        _analysisMode.value = mode
        Log.d("VOICE_REALTIME", "[SETTINGS] Updated analysis mode to '${mode.value}'")
    }

    suspend fun setSensitivity(value: String) {
        prefs.edit().putString(KEY_SENSITIVITY, value).apply()
        _sensitivity.value = value
    }

    suspend fun setNotificationsEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_NOTIFICATIONS, value).apply()
        _notificationsEnabled.value = value
    }

    suspend fun setVibrationEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_VIBRATION, value).apply()
        _vibrationEnabled.value = value
    }

    suspend fun setTtsAlertsEnabled(value: Boolean) {
        prefs.edit().putBoolean(KEY_TTS_ALERTS_ENABLED, value).apply()
        _ttsAlertsEnabled.value = value
    }

    suspend fun setTtsLanguage(language: String) {
        prefs.edit().putString(KEY_TTS_LANGUAGE, language).apply()
        _ttsLanguage.value = language
    }

    fun isTtsAlertsEnabledSync(): Boolean = prefs.getBoolean(KEY_TTS_ALERTS_ENABLED, true)

    fun getTtsLanguageSync(): String = prefs.getString(KEY_TTS_LANGUAGE, "auto") ?: "auto"

    suspend fun setAppLanguage(language: com.example.ui.theme.AppLanguage) {
        prefs.edit().putString(KEY_APP_LANGUAGE, language.code).apply()
        _appLanguage.value = language
    }

    fun getAppLanguageSync(): com.example.ui.theme.AppLanguage {
        val code = prefs.getString(KEY_APP_LANGUAGE, "en")
        return com.example.ui.theme.AppLanguage.fromCode(code)
    }

    companion object {
        private const val KEY_AUTO_ANALYZE_CALLS = "key_auto_analyze_calls"
        private const val KEY_DEBUG_LEGACY_POST_CALL = "key_debug_legacy_post_call"
        private const val KEY_CALL_RECORDINGS_URI = "key_call_recordings_uri"
        private const val KEY_PROCESSED_RECORDINGS = "key_processed_recordings"
        private const val KEY_BASE_URL = "key_base_url"
        private const val KEY_CFIC_WEBSOCKET_URL = "key_cfic_websocket_url"
        private const val KEY_CFIC_API_KEY = "key_cfic_api_key"
        private const val KEY_ANALYSIS_MODE = "key_analysis_mode"
        private const val KEY_SENSITIVITY = "key_sensitivity"
        private const val KEY_NOTIFICATIONS = "key_notifications"
        private const val KEY_VIBRATION = "key_vibration"
        private const val KEY_TTS_ALERTS_ENABLED = "key_tts_alerts_enabled"
        private const val KEY_TTS_LANGUAGE = "key_tts_language"
        private const val KEY_APP_LANGUAGE = "key_app_language"

        private const val KEY_SETUP_STATE = "key_setup_state"
        private const val KEY_SETUP_COMPLETED = "key_setup_completed"
        private const val KEY_DEVICE_SUPPORTED = "key_device_supported"
        private const val KEY_DEVICE_PROFILE = "key_device_profile"
        private const val KEY_DEVICE_SEARCH_SCOPE = "key_device_search_scope"
        private const val KEY_DEVICE_RECORDING_FOLDER = "key_device_recording_folder"
        private const val KEY_DEVICE_EXTENSIONS = "key_device_extensions"
        private const val KEY_PROFILE_VERSION = "key_profile_version"
    }
}
