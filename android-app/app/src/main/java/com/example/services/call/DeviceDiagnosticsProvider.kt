package com.example.services.call

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.data.remote.CapabilityInformation
import com.example.data.remote.DeviceAssessmentSubmissionRequest
import com.example.data.remote.DeviceInformation
import com.example.data.remote.NetworkInformation
import com.example.data.remote.PermissionInformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

class DeviceDiagnosticsProvider(private val context: Context) {

    companion object {
        private const val TAG = "DeviceDiagnostics"
    }

    suspend fun collectDiagnostics(latencyMs: Float? = null): DeviceAssessmentSubmissionRequest = withContext(Dispatchers.IO) {
        val device = collectDeviceInformation()
        val permissions = collectPermissionInformation()
        val capabilities = collectCapabilityInformation()
        val network = collectNetworkInformation(latencyMs)

        Log.d(
            TAG,
            "[DIAGNOSTICS] Collected metadata: mfg=${device.manufacturer} model=${device.model} api=${device.apiLevel} mic=${permissions.microphone} batteryExempt=${permissions.batteryOptimizationExempt} rates=${capabilities.supportedSampleRates}"
        )

        DeviceAssessmentSubmissionRequest(
            device = device,
            permissions = permissions,
            capabilities = capabilities,
            network = network
        )
    }

    fun collectDeviceInformation(): DeviceInformation {
        val rawMfg = Build.MANUFACTURER ?: "Unknown"
        val rawBrand = Build.BRAND ?: ""
        val rawModel = Build.MODEL ?: "Unknown"
        val rawAndroid = Build.VERSION.RELEASE ?: "Unknown"
        val apiLevel = Build.VERSION.SDK_INT.coerceIn(1, 100)

        val securityPatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                Build.VERSION.SECURITY_PATCH
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }

        return DeviceInformation(
            manufacturer = rawMfg.take(64),
            brand = rawBrand.take(64),
            model = rawModel.take(128),
            androidVersion = rawAndroid,
            apiLevel = apiLevel,
            securityPatch = securityPatch
        )
    }

    fun collectPermissionInformation(): PermissionInformation {
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            null
        }

        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val batteryOptimizationExempt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && powerManager != null) {
            try {
                powerManager.isIgnoringBatteryOptimizations(context.packageName)
            } catch (e: Exception) {
                Log.w(TAG, "isIgnoringBatteryOptimizations failed: ${e.message}")
                false
            }
        } else {
            null
        }

        return PermissionInformation(
            microphone = micGranted,
            notifications = notifGranted,
            batteryOptimizationExempt = batteryOptimizationExempt
        )
    }

    @SuppressLint("MissingPermission")
    fun collectCapabilityInformation(): CapabilityInformation {
        val micGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        val candidateSampleRates = listOf(16000, 44100, 48000)
        val supportedRates = mutableListOf<Int>()
        var micAvailable = false

        for (rate in candidateSampleRates) {
            try {
                val minBufferSize = AudioRecord.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                )

                if (minBufferSize > 0 && minBufferSize != AudioRecord.ERROR_BAD_VALUE) {
                    if (micGranted) {
                        var testRecord: AudioRecord? = null
                        try {
                            testRecord = AudioRecord(
                                MediaRecorder.AudioSource.MIC,
                                rate,
                                AudioFormat.CHANNEL_IN_MONO,
                                AudioFormat.ENCODING_PCM_16BIT,
                                minBufferSize
                            )
                            if (testRecord.state == AudioRecord.STATE_INITIALIZED) {
                                supportedRates.add(rate)
                                micAvailable = true
                            }
                        } catch (e: Exception) {
                            Log.w(TAG, "AudioRecord init test failed for rate $rate: ${e.message}")
                        } finally {
                            try {
                                testRecord?.release()
                            } catch (_: Exception) {}
                        }
                    } else {
                        // Without mic permission, report hardware support based on buffer size
                        supportedRates.add(rate)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Error checking sample rate $rate: ${e.message}")
            }
        }

        val fgServiceSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

        return CapabilityInformation(
            microphoneAvailable = if (micGranted) micAvailable else null,
            foregroundServiceSupported = fgServiceSupported,
            backgroundMicrophoneSupported = fgServiceSupported && micGranted,
            supportedSampleRates = supportedRates,
            websocketSupported = true
        )
    }

    fun collectNetworkInformation(measuredLatencyMs: Float? = null): NetworkInformation {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        var internetAvailable = false

        if (cm != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val activeNetwork = cm.activeNetwork
                val caps = cm.getNetworkCapabilities(activeNetwork)
                internetAvailable = caps != null && (
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                ) && caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            } else {
                @Suppress("DEPRECATION")
                val activeInfo = cm.activeNetworkInfo
                @Suppress("DEPRECATION")
                internetAvailable = activeInfo != null && activeInfo.isConnected
            }
        }

        val latency = measuredLatencyMs ?: measurePingLatency()

        return NetworkInformation(
            internetAvailable = internetAvailable,
            websocketTestPassed = internetAvailable,
            latencyMs = latency
        )
    }

    private fun measurePingLatency(): Float? {
        return try {
            val startMs = System.currentTimeMillis()
            val url = URL("https://cfic-api.yuvatejasainadh.me/health")
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 3000
            connection.readTimeout = 3000
            connection.requestMethod = "GET"
            val responseCode = connection.responseCode
            val endMs = System.currentTimeMillis()
            connection.disconnect()

            if (responseCode == 200) {
                (endMs - startMs).toFloat()
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w(TAG, "Latency test connection failed: ${e.message}")
            null
        }
    }
}
