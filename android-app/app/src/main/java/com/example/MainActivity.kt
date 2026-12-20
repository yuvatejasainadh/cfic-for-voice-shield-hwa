package com.example

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.VoiceShieldDatabase
import com.example.data.repository.AnalysisRepository
import com.example.data.repository.SettingsRepository
import com.example.data.repository.SetupState
import com.example.services.audio.CallReceiver
import com.example.services.call.CallLifecycleManager
import com.example.services.notification.NotificationHelper
import com.example.ui.navigation.AppNavHost
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {

    private lateinit var database: VoiceShieldDatabase
    private lateinit var settingsRepository: SettingsRepository
    private lateinit var authRepository: com.example.data.repository.AuthRepository
    private lateinit var analysisRepository: AnalysisRepository
    private lateinit var notificationHelper: NotificationHelper

    private var activeReportId by mutableStateOf<String?>(null)
    private var telephonyCallback: Any? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        try {
            database = VoiceShieldDatabase.getInstance(applicationContext)
            settingsRepository = SettingsRepository(applicationContext)
            authRepository = com.example.data.repository.AuthRepository(applicationContext)
            analysisRepository = AnalysisRepository(
                dao = database.callAnalysisDao(),
                settingsRepository = settingsRepository,
                context = applicationContext,
                authRepository = authRepository
            )
            notificationHelper = NotificationHelper(applicationContext)
        } catch (e: Exception) {
            Log.e("VoiceShield", "CRITICAL: Initialization failure: ${e.message}", e)
        }

        activeReportId = intent?.getStringExtra("EXTRA_REPORT_ID")

        registerTelephonyListenerIfPermitted()

        setContent {
            MyApplicationTheme {
                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions()
                ) { permissions ->
                    val phoneStateGranted = permissions[Manifest.permission.READ_PHONE_STATE] == true ||
                            ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                    
                    val statusStr = if (phoneStateGranted) "GRANTED" else "DENIED"
                    Log.d("VOICE_REALTIME", "[PERMISSION] result READ_PHONE_STATE=$statusStr")
                    Log.d("VoiceShield", "[VS-PERM] [PERMISSION] result READ_PHONE_STATE=$statusStr")

                    if (phoneStateGranted) {
                        registerTelephonyListenerIfPermitted()
                    }
                }

                val currentSetupState by settingsRepository.setupState.collectAsStateWithLifecycle(initialValue = SetupState.NOT_CONFIGURED)

                // Request runtime telephony/notification permissions AFTER setup transitions to READY
                LaunchedEffect(currentSetupState) {
                    Log.d("VOICE_REALTIME", "[SETUP] setup_state=${currentSetupState.name}")
                    Log.d("VoiceShield", "[VS-SETUP] [SETUP] setup_state=${currentSetupState.name}")

                    if (currentSetupState == SetupState.READY || settingsRepository.isSetupCompleted()) {
                        val hasPhoneState = ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
                        val phoneStatusStr = if (hasPhoneState) "GRANTED" else "DENIED"
                        Log.d("VOICE_REALTIME", "[PERMISSION] READ_PHONE_STATE status=$phoneStatusStr")
                        Log.d("VoiceShield", "[VS-PERM] [PERMISSION] READ_PHONE_STATE status=$phoneStatusStr")

                        if (hasPhoneState) {
                            registerTelephonyListenerIfPermitted()
                        }

                        val permissionsToRequest = mutableListOf<String>()
                        if (!hasPhoneState) {
                            permissionsToRequest.add(Manifest.permission.READ_PHONE_STATE)
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
                            }
                            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                permissionsToRequest.add(Manifest.permission.READ_MEDIA_AUDIO)
                            }
                        } else {
                            if (ContextCompat.checkSelfPermission(this@MainActivity, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                                permissionsToRequest.add(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                        }

                        if (permissionsToRequest.isNotEmpty()) {
                            Log.d("VOICE_REALTIME", "[PERMISSION] requesting READ_PHONE_STATE list=$permissionsToRequest")
                            Log.d("VoiceShield", "[VS-PERM] [PERMISSION] requesting READ_PHONE_STATE list=$permissionsToRequest")
                            permissionLauncher.launch(permissionsToRequest.toTypedArray())
                        }
                    }
                }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    AppNavHost(
                        analysisRepository = analysisRepository,
                        settingsRepository = settingsRepository,
                        notificationHelper = notificationHelper,
                        authRepository = authRepository,
                        initialReportId = activeReportId
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val newReportId = intent.getStringExtra("EXTRA_REPORT_ID")
        if (!newReportId.isNullOrEmpty()) {
            activeReportId = newReportId
        }
    }

    private fun registerTelephonyListenerIfPermitted() {
        Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] telephony_listener_registration_requested")
        Log.d("VoiceShield", "[VS-CALL] [CALL-LIFECYCLE] telephony_listener_registration_requested")

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            Log.w("VOICE_REALTIME", "[PERMISSION] Cannot register telephony listener: READ_PHONE_STATE DENIED")
            return
        }

        CallLifecycleManager.registerTelephonyListener(applicationContext)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (telephonyCallback == null) {
                val telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                val callback = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        CallLifecycleManager.handlePhoneStateChange(applicationContext, state)
                    }
                }
                telephonyManager?.registerTelephonyCallback(mainExecutor, callback)
                telephonyCallback = callback
                Log.d("VOICE_REALTIME", "[CALL-LIFECYCLE] callback_registered")
                Log.d("VoiceShield", "[VS-CALL] [CALL-LIFECYCLE] callback_registered")
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && telephonyCallback != null) {
            val telephonyManager = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            (telephonyCallback as? TelephonyCallback)?.let {
                telephonyManager?.unregisterTelephonyCallback(it)
            }
            telephonyCallback = null
        }
    }
}
