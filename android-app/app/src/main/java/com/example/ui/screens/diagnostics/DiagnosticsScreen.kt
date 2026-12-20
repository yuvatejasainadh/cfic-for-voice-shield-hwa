package com.example.ui.screens.diagnostics

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.local.VoiceShieldDatabase
import com.example.data.local.entities.CallSessionEntity
import com.example.data.repository.SettingsRepository
import com.example.services.call.CandidateRecording
import com.example.services.call.CallLifecycleManager
import com.example.services.call.RecordingMatcher
import com.example.services.call.SystemRecordingDiscovery
import com.example.services.call.RealtimeMonitor
import com.example.services.call.RealtimeDiagnosticInfo
import com.example.ui.components.VoiceShieldTopBar
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(
    settingsRepository: SettingsRepository,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val db = remember { VoiceShieldDatabase.getInstance(context) }
    val isAutoAnalyzeOn by settingsRepository.autoAnalyzeCalls.collectAsStateWithLifecycle(initialValue = false)
    val callRecordingsUri by settingsRepository.callRecordingsUri.collectAsStateWithLifecycle(initialValue = null)
    
    val rtState by RealtimeMonitor.state.collectAsStateWithLifecycle()

    val sessionsFlow = remember { db.callSessionDao().getRecentSessions(limit = 10) }
    val recentSessions by sessionsFlow.collectAsStateWithLifecycle(initialValue = emptyList())

    var discoveredCandidates by remember { mutableStateOf<List<CandidateRecording>>(emptyList()) }
    var scanDetailsMessage by remember { mutableStateOf<String?>(null) }
    var isScanning by remember { mutableStateOf(false) }

    val dateFormat = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(
                title = "Live Forensic Diagnostics",
                subtitle = "Realtime Cellular-Call Analysis Pipeline",
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = GovBlue
                        )
                    }
                }
            )
        },
        containerColor = GovBgLight,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .testTag("diagnostics_screen")
        ) {
            // ==========================================
            // SECTION 24: TOP VISUAL PRIORITY SUMMARY
            // ==========================================
            item {
                Text(
                    text = "VISUAL PRIORITY SUMMARY",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(bottom = 4.dp)
                )

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PriorityRow("1. Call State", rtState.callState, rtState.callState != "IDLE")
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("2. Service State", if (rtState.serviceRunning) "RUNNING" else "STOPPED", rtState.serviceRunning)
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("3. WebSocket State", rtState.webSocketState, rtState.webSocketState == "CONNECTED")
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("4. Audio File State", rtState.recordingStatus, rtState.recordingStatus != "NOT_FOUND")
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("5. Decoder State", rtState.decoderState, rtState.decoderState == "RUNNING" || rtState.decoderState == "IDLE")
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("6. PCM State", if (rtState.pcmBufferSizeBytes > 0) "${rtState.pcmBufferSizeBytes} bytes" else "N/A", rtState.pcmBufferSizeBytes > 0)
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("7. Windows Created", rtState.windowsCreatedCount.toString(), rtState.windowsCreatedCount > 0)
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("8. Windows Sent", rtState.totalWsSendsSuccessful.toString(), rtState.totalWsSendsSuccessful > 0)
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("9. Results Received", rtState.resultsReceivedCount.toString(), rtState.resultsReceivedCount > 0)
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("10. Last Classification", rtState.userLabel ?: rtState.lastClassification, true)
                        HorizontalDivider(color = GovBorder)
                        PriorityRow("11. Notification State", if (rtState.notificationActive) "ACTIVE" else "NOT ACTIVE", rtState.notificationActive)
                    }
                }
            }

            // ==========================================
            // SECTION 16: PIPELINE HEALTH SUMMARY
            // ==========================================
            item {
                Text(
                    text = "REALTIME PIPELINE HEALTH",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        HealthSummaryRow("CALL", rtState.callState, rtState.callState != "IDLE")
                        HealthSummaryRow("SERVICE", if (rtState.serviceRunning) "RUNNING" else "STOPPED", rtState.serviceRunning)
                        HealthSummaryRow("AUDIO", rtState.recordingStatus, rtState.recordingStatus != "NOT_FOUND")
                        HealthSummaryRow("FILE", if (rtState.isGrowing) "GROWING" else rtState.recordingStatus, rtState.isGrowing || rtState.recordingStatus == "FOUND")
                        HealthSummaryRow("DECODER", rtState.decoderState, rtState.decoderState != "ERROR" && rtState.decoderState != "STOPPED")
                        HealthSummaryRow("PCM", if (rtState.pcmBufferSizeBytes > 0) "GROWING / ACTIVE" else "EMPTY", rtState.pcmBufferSizeBytes > 0)
                        HealthSummaryRow("WINDOWS", "COUNT: ${rtState.windowsCreatedCount}", rtState.windowsCreatedCount > 0)
                        HealthSummaryRow("WEBSOCKET", rtState.webSocketState, rtState.webSocketState == "CONNECTED")
                        HealthSummaryRow("UPLOAD", if (rtState.totalWsSendsSuccessful > 0) "ACTIVE" else "IDLE", rtState.totalWsSendsSuccessful > 0 || rtState.windowsCreatedCount == 0)
                        HealthSummaryRow("DETECTION", if (rtState.resultsReceivedCount > 0) "RECEIVING" else "WAITING", rtState.resultsReceivedCount > 0 || rtState.callState == "IDLE")
                        HealthSummaryRow("UI", rtState.uiState, true)
                        HealthSummaryRow("NOTIFY", if (rtState.notificationActive) "ACTIVE (${rtState.riskLevel})" else "INACTIVE", true)
                    }
                }
            }

            // ==========================================
            // SECTION 17: PIPELINE CHECKPOINTS
            // ==========================================
            item {
                Text(
                    text = "PIPELINE CHECKPOINTS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CheckpointRow("Call active", rtState.callState != "IDLE")
                        CheckpointRow("Service running", rtState.serviceRunning)
                        CheckpointRow("WebSocket connected", rtState.webSocketState == "CONNECTED")
                        CheckpointRow("Recording file detected", rtState.recordingStatus != "NOT_FOUND")
                        CheckpointRow("Recording file growing", rtState.isGrowing)
                        CheckpointRow("Decoder running", rtState.decoderState == "RUNNING" || rtState.decoderState == "DECODING")
                        CheckpointRow("PCM being produced", rtState.totalPcmBytesProducedCount > 0 || rtState.pcmBufferSizeBytes > 0)
                        CheckpointRow("Window generated", rtState.windowsCreatedCount > 0)
                        CheckpointRow("Request created", rtState.requestsCreatedCount > 0)
                        CheckpointRow("Request sent", rtState.requestsSentCount > 0 || rtState.totalWsSendsSuccessful > 0)
                        CheckpointRow("Detection response received", rtState.resultsReceivedCount > 0)
                        CheckpointRow("UI updated", rtState.lastUiUpdateTimestamp > 0 || rtState.userLabel != null)
                        CheckpointRow("Notification updated", rtState.notificationActive)
                        CheckpointRow("Call end detected", rtState.callEndDetected || rtState.callState == "ENDING" || rtState.callState == "IDLE")
                        CheckpointRow("Final window flushed", rtState.finalFlushStatus == "COMPLETE")
                        CheckpointRow("Call end sent", rtState.callEndMessageStatus == "SENT")
                        CheckpointRow("WebSocket closed", rtState.closed || rtState.webSocketState == "CLOSED" || rtState.webSocketState == "DISCONNECTED")
                        CheckpointRow("Service stopped", !rtState.serviceRunning)
                    }
                }
            }

            // ==========================================
            // SECTION 18: TEXT-TO-SPEECH (TTS) DIAGNOSTICS
            // ==========================================
            item {
                Text(
                    text = "TEXT-TO-SPEECH (TTS) DIAGNOSTICS",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Test Spoken Regional Voice Alerts",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Test live Text-To-Speech voice warnings in Telugu, Hindi, or English directly on this device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    com.example.services.audio.VoiceShieldTtsManager.getInstance(context)
                                        .speakAlert(language = "te", isDeepfake = true, riskScore = 85)
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Telugu (తెలుగు)", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = {
                                    com.example.services.audio.VoiceShieldTtsManager.getInstance(context)
                                        .speakAlert(language = "hi", isDeepfake = true, riskScore = 85)
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Hindi (हिंदी)", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Button(
                            onClick = {
                                com.example.services.audio.VoiceShieldTtsManager.getInstance(context)
                                    .speakAlert(language = "en", isDeepfake = true, riskScore = 85)
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = GovSurface),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("English Voice Warning", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                        }
                    }
                }
            }

            // ==========================================
            // SECTION 19: DEVICE COMPATIBILITY ASSESSMENT v1
            // ==========================================
            item {
                Text(
                    text = "DEVICE COMPATIBILITY ASSESSMENT v1",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                    color = TextMuted,
                    modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                )

                var assessmentResult by remember { mutableStateOf<com.example.data.remote.DeviceCompatibilityAssessmentResponse?>(null) }
                var assessmentHistory by remember { mutableStateOf<List<com.example.data.remote.DeviceCompatibilityAssessmentResponse>>(emptyList()) }
                var isSubmitting by remember { mutableStateOf(false) }
                var assessmentError by remember { mutableStateOf<String?>(null) }

                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Submit Device Assessment",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = TextPrimary
                        )
                        Text(
                            text = "Collects actual hardware metadata, permissions, battery optimization, and network latency, then submits to /api/v1/device-compatibility/check.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    isSubmitting = true
                                    assessmentError = null
                                    scope.launch {
                                        val provider = com.example.services.call.DeviceDiagnosticsProvider(context)
                                        val req = provider.collectDiagnostics()
                                        val repo = com.example.data.repository.AnalysisRepository(
                                            com.example.data.local.VoiceShieldDatabase.getInstance(context).callAnalysisDao(),
                                            com.example.data.repository.SettingsRepository(context),
                                            context
                                        )
                                        val res = repo.submitDeviceAssessment(req)
                                        res.fold(
                                            onSuccess = { resp ->
                                                assessmentResult = resp
                                                isSubmitting = false
                                            },
                                            onFailure = { err ->
                                                assessmentError = err.message ?: "Submission failed"
                                                isSubmitting = false
                                            }
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(if (isSubmitting) "Assessing..." else "Submit Assessment", style = MaterialTheme.typography.labelSmall)
                            }

                            Button(
                                onClick = {
                                    scope.launch {
                                        val repo = com.example.data.repository.AnalysisRepository(
                                            com.example.data.local.VoiceShieldDatabase.getInstance(context).callAnalysisDao(),
                                            com.example.data.repository.SettingsRepository(context),
                                            context
                                        )
                                        val res = repo.getAssessmentHistory()
                                        res.fold(
                                            onSuccess = { hist ->
                                                assessmentHistory = hist.assessments
                                            },
                                            onFailure = { err ->
                                                assessmentError = "History fetch failed: ${err.message}"
                                            }
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(4.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = GovSurface),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Get History", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                            }
                        }

                        if (!assessmentError.isNullOrEmpty()) {
                            Text(
                                text = "Error: $assessmentError",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = RiskHighColor
                            )
                        }

                        if (assessmentResult != null) {
                            val status = assessmentResult!!.overallStatus
                            val (statusColor, statusText) = when (status.uppercase()) {
                                "COMPATIBLE" -> Pair(RiskLowColor, "COMPATIBLE - Your device meets all VoiceShield compatibility requirements.")
                                "COMPATIBLE_WITH_WARNINGS" -> Pair(androidx.compose.ui.graphics.Color(0xFFE65100), "COMPATIBLE WITH WARNINGS - Device is compatible but review recommendations below.")
                                "PARTIALLY_COMPATIBLE" -> Pair(androidx.compose.ui.graphics.Color(0xFFF57C00), "PARTIALLY COMPATIBLE - Some features may not work reliably.")
                                "INCOMPATIBLE" -> Pair(RiskHighColor, "INCOMPATIBLE - Device has blocking compatibility issues.")
                                else -> Pair(TextMuted, "INSUFFICIENT INFORMATION - Missing diagnostics or permissions.")
                            }

                            Card(
                                shape = RoundedCornerShape(4.dp),
                                colors = CardDefaults.cardColors(containerColor = statusColor.copy(alpha = 0.1f)),
                                border = androidx.compose.foundation.BorderStroke(1.dp, statusColor),
                                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Status: $status (Score: ${assessmentResult!!.compatibilityScore}/100)",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
                                        color = statusColor
                                    )
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextPrimary
                                    )
                                    if (assessmentResult!!.warnings.isNotEmpty()) {
                                        Text(
                                            text = "Warnings: ${assessmentResult!!.warnings.joinToString("; ")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = statusColor
                                        )
                                    }
                                    if (assessmentResult!!.recommendations.isNotEmpty()) {
                                        Text(
                                            text = "Recommendations: ${assessmentResult!!.recommendations.joinToString("; ")}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = TextSecondary
                                        )
                                    }
                                    if (assessmentResult!!.blockingIssues.isNotEmpty()) {
                                        Text(
                                            text = "Blockers: ${assessmentResult!!.blockingIssues.joinToString("; ")}",
                                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                            color = RiskHighColor
                                        )
                                    }
                                }
                            }
                        }

                        if (assessmentHistory.isNotEmpty()) {
                            Text(
                                text = "Assessment History (${assessmentHistory.size} entries):",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            assessmentHistory.take(3).forEach { item ->
                                Text(
                                    text = "• ${item.assessedAt} - ${item.overallStatus} (Score: ${item.compatibilityScore})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // ==========================================
            // SECTION 1: CALL STATUS
            // ==========================================
            item {
                SectionHeader("1. CALL STATUS")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Call State", rtState.callState, rtState.callState != "IDLE")
                        DiagnosticRow("Authoritative Lifecycle State", rtState.lifecycleState, true)
                        DiagnosticRow("Call ID", rtState.callId ?: "N/A", rtState.callId != null)
                        DiagnosticRow("Realtime Session ID", rtState.sessionId ?: "N/A", rtState.sessionId != null)
                        DiagnosticRow("Call Start Time", if (rtState.callStartTime > 0) dateFormat.format(Date(rtState.callStartTime)) else "N/A", rtState.callStartTime > 0)
                        DiagnosticRow("Current Call Duration", if (rtState.callStartTime > 0) "${(System.currentTimeMillis() - rtState.callStartTime) / 1000}s" else "N/A", rtState.callStartTime > 0)
                        DiagnosticRow("Last Call State Change", if (rtState.lastStateChangeTimestamp > 0) dateFormat.format(Date(rtState.lastStateChangeTimestamp)) else "N/A", rtState.lastStateChangeTimestamp > 0)
                        DiagnosticRow("Last Call State Event", rtState.lastStateEvent, true)
                        DiagnosticRow("Call End Detected", if (rtState.callEndDetected) "YES" else "NO", !rtState.callEndDetected)
                        DiagnosticRow("Call End Detection Source", rtState.callEndDetectionSource, true)
                        DiagnosticRow("Stable IDLE Timer", rtState.stableIdleTimer, true)
                    }
                }
            }

            // ==========================================
            // SECTION 2: FOREGROUND SERVICE STATUS
            // ==========================================
            item {
                SectionHeader("2. FOREGROUND SERVICE STATUS")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Realtime Service", if (rtState.serviceRunning) "RUNNING" else "STOPPED", rtState.serviceRunning)
                        DiagnosticRow("Foreground Service", if (rtState.foregroundServiceActive) "ACTIVE" else "NOT ACTIVE", rtState.foregroundServiceActive)
                        DiagnosticRow("Service Started", if (rtState.serviceStartedTimestamp > 0) dateFormat.format(Date(rtState.serviceStartedTimestamp)) else "N/A", rtState.serviceStartedTimestamp > 0)
                        DiagnosticRow("Service State", rtState.serviceState, true)
                        DiagnosticRow("Service Coroutine", rtState.serviceCoroutineState, rtState.serviceCoroutineState == "RUNNING")
                        DiagnosticRow("Main Processing Job", rtState.mainProcessingJobState, rtState.mainProcessingJobState == "ACTIVE")
                        DiagnosticRow("Audio Processing Job", rtState.audioProcessingJobState, rtState.audioProcessingJobState == "ACTIVE")
                        DiagnosticRow("Service Last Event", rtState.serviceLastEvent, true)
                        DiagnosticRow("Service Last Event Time", if (rtState.serviceLastEventTime > 0) dateFormat.format(Date(rtState.serviceLastEventTime)) else "N/A", true)
                        DiagnosticRow("Service Destroyed", if (rtState.serviceDestroyed) "YES" else "NO", !rtState.serviceDestroyed)
                        DiagnosticRow("Service Stop Reason", rtState.serviceStopReason, true)
                        DiagnosticRow("Process Alive", if (rtState.processAlive) "YES" else "NO", rtState.processAlive)
                    }
                }
            }

            // ==========================================
            // SECTION 3: WEBSOCKET STATUS
            // ==========================================
            item {
                SectionHeader("3. WEBSOCKET STATUS (HIGH PRIORITY)")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("WebSocket State", rtState.webSocketState, rtState.webSocketState == "CONNECTED")
                        DiagnosticRow("Connection Established", if (rtState.connectionEstablished) "YES" else "NO", rtState.connectionEstablished)
                        DiagnosticRow("Connect Requested", if (rtState.connectRequestedTimestamp > 0) dateFormat.format(Date(rtState.connectRequestedTimestamp)) else "N/A", rtState.connectRequestedTimestamp > 0)
                        DiagnosticRow("Connected At", if (rtState.connectedAtTimestamp > 0) dateFormat.format(Date(rtState.connectedAtTimestamp)) else "N/A", rtState.connectedAtTimestamp > 0)
                        DiagnosticRow("Time From Call Start → WS Connected", if (rtState.timeToWsConnectedMs > 0) "${rtState.timeToWsConnectedMs}ms" else "N/A", rtState.timeToWsConnectedMs > 0)
                        DiagnosticRow("WebSocket URL", rtState.webSocketUrlSafe, true)
                        DiagnosticRow("Realtime Session Established", if (rtState.backendSessionCreated) "YES" else "NO", rtState.backendSessionCreated)
                        DiagnosticRow("Session Established At", if (rtState.sessionEstablishedAtTimestamp > 0) dateFormat.format(Date(rtState.sessionEstablishedAtTimestamp)) else "N/A", rtState.sessionEstablishedAtTimestamp > 0)
                        DiagnosticRow("Last WebSocket Event", rtState.lastWebSocketEvent, true)
                        DiagnosticRow("Last WebSocket Event Time", if (rtState.lastWebSocketEventTime > 0) dateFormat.format(Date(rtState.lastWebSocketEventTime)) else "N/A", true)
                        DiagnosticRow("Last Send", if (rtState.lastSendTimestamp > 0) dateFormat.format(Date(rtState.lastSendTimestamp)) else "N/A", rtState.lastSendTimestamp > 0)
                        DiagnosticRow("Last Send Result", rtState.lastSendResult, rtState.lastSendResult == "SUCCESS")
                        DiagnosticRow("Last Receive", if (rtState.lastReceiveTimestamp > 0) dateFormat.format(Date(rtState.lastReceiveTimestamp)) else "N/A", rtState.lastReceiveTimestamp > 0)
                        DiagnosticRow("Last Receive Type", rtState.lastReceiveType, true)
                        DiagnosticRow("Close Requested", if (rtState.closeRequested) "YES" else "NO", !rtState.closeRequested)
                        DiagnosticRow("Close Requested At", if (rtState.closeRequestedAtTimestamp > 0) dateFormat.format(Date(rtState.closeRequestedAtTimestamp)) else "N/A", true)
                        DiagnosticRow("Closed", if (rtState.closed) "YES" else "NO", !rtState.closed)
                        DiagnosticRow("Close Code", rtState.closeCode, true)
                        DiagnosticRow("Close Reason", rtState.closeReason, true)
                        DiagnosticRow("Connection Duration", if (rtState.connectionDurationMs > 0) "${rtState.connectionDurationMs / 1000}s" else "N/A", rtState.connectionDurationMs > 0)
                        DiagnosticRow("Ping/Heartbeat", rtState.pingHeartbeatStatus, true)
                    }
                }
            }

            // ==========================================
            // SECTION 4: AUDIO RECORDING FILE
            // ==========================================
            item {
                SectionHeader("4. AUDIO RECORDING FILE")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Recording File Detected", if (rtState.recordingStatus != "NOT_FOUND") "YES" else "NO", rtState.recordingStatus != "NOT_FOUND")
                        DiagnosticRow("Recording File Format", rtState.recordingFormat ?: "N/A", rtState.recordingFormat != null)
                        DiagnosticRow("Recording File Name", rtState.recordingFileName ?: (rtState.recordingPath?.substringAfterLast('/') ?: "N/A"), true)
                        DiagnosticRow("File Size", if (rtState.fileSize >= 0) "${rtState.fileSize} bytes" else "N/A", rtState.fileSize > 0)
                        DiagnosticRow("Previous File Size", if (rtState.previousFileSize >= 0) "${rtState.previousFileSize} bytes" else "N/A", true)
                        DiagnosticRow("File Growth", "${rtState.fileGrowthBytes} bytes", rtState.fileGrowthBytes > 0)
                        DiagnosticRow("Last File Growth Time", if (rtState.lastFileGrowthTime > 0) dateFormat.format(Date(rtState.lastFileGrowthTime)) else "N/A", true)
                        DiagnosticRow("File Growth Rate", if (rtState.fileGrowthRateBytesPerSec > 0f) "${rtState.fileGrowthRateBytesPerSec} bytes/sec" else "N/A", true)
                        DiagnosticRow("File Last Modified", if (rtState.fileLastModifiedTimestamp > 0) dateFormat.format(Date(rtState.fileLastModifiedTimestamp)) else "N/A", true)
                        DiagnosticRow("Recording File Readable", if (rtState.recordingFileReadable) "YES" else "NO", rtState.recordingFileReadable)
                        DiagnosticRow("Recording File Age", if (rtState.recordingFileAgeMs > 0) "${rtState.recordingFileAgeMs / 1000}s" else "N/A", true)
                    }
                }
            }

            // ==========================================
            // SECTION 5: AUDIO DECODER FORENSICS
            // ==========================================
            item {
                SectionHeader("5. AUDIO DECODER FORENSICS (CRITICAL)")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Decoder", rtState.decoderState, rtState.decoderState == "RUNNING" || rtState.decoderState == "IDLE")
                        DiagnosticRow("Decoder Type", rtState.decoderType, true)
                        DiagnosticRow("Decoder Cursor", if (rtState.decoderCursor >= 0) "${rtState.decoderCursor} us" else "N/A", rtState.decoderCursor >= 0)
                        DiagnosticRow("Cursor Time", if (rtState.cursorTimeSeconds >= 0f) "${rtState.cursorTimeSeconds}s" else "N/A", rtState.cursorTimeSeconds >= 0f)
                        DiagnosticRow("Last Decode Start", if (rtState.lastDecodeStartTimestamp > 0) dateFormat.format(Date(rtState.lastDecodeStartTimestamp)) else "N/A", true)
                        DiagnosticRow("Last Decode End", if (rtState.lastDecodeEndTimestamp > 0) dateFormat.format(Date(rtState.lastDecodeEndTimestamp)) else "N/A", true)
                        DiagnosticRow("Last Decode Duration", if (rtState.lastDecodeDurationMs >= 0) "${rtState.lastDecodeDurationMs}ms" else "N/A", rtState.lastDecodeDurationMs >= 0)
                        DiagnosticRow("Last Decode Result", rtState.lastDecodeResult, rtState.lastDecodeResult == "SUCCESS")
                        DiagnosticRow("Last Decode Error", rtState.lastDecodeError, rtState.lastDecodeError == "N/A")
                        DiagnosticRow("Frames Read", if (rtState.framesReadCount >= 0) rtState.framesReadCount.toString() else "N/A", rtState.framesReadCount > 0)
                        DiagnosticRow("Samples Produced", if (rtState.samplesProducedCount >= 0) rtState.samplesProducedCount.toString() else "N/A", rtState.samplesProducedCount > 0)
                        DiagnosticRow("PCM Bytes Produced", if (rtState.pcmBytesProducedCount >= 0) "${rtState.pcmBytesProducedCount} bytes" else "N/A", rtState.pcmBytesProducedCount > 0)
                        DiagnosticRow("PCM Duration Produced", if (rtState.pcmDurationProducedSeconds >= 0f) "${rtState.pcmDurationProducedSeconds}s" else "N/A", rtState.pcmDurationProducedSeconds > 0f)
                        DiagnosticRow("Total Frames Read", if (rtState.totalFramesReadCount >= 0) rtState.totalFramesReadCount.toString() else "N/A", true)
                        DiagnosticRow("Total Samples Produced", if (rtState.totalSamplesProducedCount >= 0) rtState.totalSamplesProducedCount.toString() else "N/A", true)
                        DiagnosticRow("Total PCM Bytes Produced", if (rtState.totalPcmBytesProducedCount >= 0) "${rtState.totalPcmBytesProducedCount} bytes" else "N/A", true)
                        DiagnosticRow("Compressed Bytes Read", "${rtState.audioPipelineMetrics.compressedBytesRead} bytes", true)
                        DiagnosticRow("Decoder Input Bytes", "${rtState.audioPipelineMetrics.decoderInputBytes} bytes", true)
                        DiagnosticRow("Decoded PCM Bytes", "${rtState.audioPipelineMetrics.decodedPcmBytes} bytes", true)
                        DiagnosticRow("Normalized PCM Bytes", "${rtState.audioPipelineMetrics.normalizedPcmBytes} bytes", true)
                        DiagnosticRow("Last PCM Produced At", if (rtState.lastPcmProducedTimestamp > 0) dateFormat.format(Date(rtState.lastPcmProducedTimestamp)) else "N/A", true)
                        DiagnosticRow("Time Since Last PCM", if (rtState.timeSinceLastPcmMs >= 0) "${rtState.timeSinceLastPcmMs}ms" else "N/A", true)
                        DiagnosticRow("EOF", if (rtState.decoderEof) "YES" else "NO", !rtState.decoderEof)
                    }
                }
            }

            // ==========================================
            // SECTION 6: PCM BUFFER STATUS
            // ==========================================
            item {
                SectionHeader("6. PCM BUFFER STATUS")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("PCM Buffer Size", if (rtState.pcmBufferSizeBytes >= 0) "${rtState.pcmBufferSizeBytes} bytes" else "N/A", rtState.pcmBufferSizeBytes > 0)
                        DiagnosticRow("PCM Duration", if (rtState.pcmBufferDurationSeconds >= 0f) "${rtState.pcmBufferDurationSeconds}s" else "N/A", rtState.pcmBufferDurationSeconds > 0f)
                        DiagnosticRow("PCM Samples", if (rtState.pcmBufferSamplesCount >= 0) rtState.pcmBufferSamplesCount.toString() else "N/A", rtState.pcmBufferSamplesCount > 0)
                        DiagnosticRow("Buffer Start Timestamp", if (rtState.bufferStartTimestamp > 0) dateFormat.format(Date(rtState.bufferStartTimestamp)) else "N/A", true)
                        DiagnosticRow("Buffer End Timestamp", if (rtState.bufferEndTimestamp > 0) dateFormat.format(Date(rtState.bufferEndTimestamp)) else "N/A", true)
                        DiagnosticRow("Buffer Growth Since Last Update", "${rtState.bufferGrowthSinceLastUpdateBytes} bytes", true)
                        DiagnosticRow("Last Buffer Update", if (rtState.lastBufferUpdateTimestamp > 0) dateFormat.format(Date(rtState.lastBufferUpdateTimestamp)) else "N/A", true)
                        DiagnosticRow("Buffer State", rtState.bufferState, rtState.bufferState == "GROWING")
                        DiagnosticRow("Old PCM Discarded", "${rtState.oldPcmDiscardedBytes} bytes", true)
                    }
                }
            }

            // ==========================================
            // SECTION 7: WINDOW GENERATION
            // ==========================================
            item {
                SectionHeader("7. WINDOW GENERATION")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Current Window Count", rtState.currentWindowCount.toString(), rtState.currentWindowCount > 0)
                        DiagnosticRow("Windows Created", rtState.windowsCreatedCount.toString(), rtState.windowsCreatedCount > 0)
                        DiagnosticRow("Windows Uploaded", rtState.windowsUploadedCount.toString(), rtState.windowsUploadedCount > 0)
                        DiagnosticRow("Windows Successful", rtState.windowsSuccessfulCount.toString(), rtState.windowsSuccessfulCount > 0)
                        DiagnosticRow("Windows Failed", rtState.windowsFailedCount.toString(), rtState.windowsFailedCount == 0)
                        DiagnosticRow("Windows Pending", rtState.windowsPendingCount.toString(), true)
                        DiagnosticRow("Windows Cancelled", rtState.windowsCancelledCount.toString(), true)
                        DiagnosticRow("Last Window Created", rtState.lastWindowCreatedId, true)
                        DiagnosticRow("Last Window Range", rtState.lastWindowRange, true)
                        DiagnosticRow("Last Window Duration", if (rtState.lastWindowDurationMs >= 0) "${rtState.lastWindowDurationMs}ms" else "N/A", true)
                        DiagnosticRow("Current Window Start", if (rtState.currentWindowStartTimestamp > 0) dateFormat.format(Date(rtState.currentWindowStartTimestamp)) else "N/A", true)
                        DiagnosticRow("Current Window End", if (rtState.currentWindowEndTimestamp > 0) dateFormat.format(Date(rtState.currentWindowEndTimestamp)) else "N/A", true)
                        DiagnosticRow("Current Window Duration", if (rtState.currentWindowDurationMs >= 0) "${rtState.currentWindowDurationMs}ms" else "N/A", true)
                        DiagnosticRow("Maximum Window Duration", "30 seconds", true)
                        DiagnosticRow("Minimum Window Duration", "1 second", true)
                        DiagnosticRow("Window Manager State", rtState.windowManagerState, true)
                    }
                }
            }

            // ==========================================
            // SECTION 8: WINDOW LEDGER
            // ==========================================
            item {
                SectionHeader("8. WINDOW LEDGER")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (rtState.windowLedger.isEmpty()) {
                            Text(
                                text = "No windows recorded in ledger yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        } else {
                            Text(
                                text = "#   WID   RANGE     DUR   REQUEST     STATE",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            HorizontalDivider(color = GovBorder)
                            rtState.windowLedger.take(15).forEach { entry ->
                                Text(
                                    text = "${entry.sequence.toString().padEnd(3)} ${entry.windowId.padEnd(5)} ${entry.range.padEnd(9)} ${entry.duration.padEnd(5)} ${entry.requestId.take(8).padEnd(11)} ${entry.state}",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // ==========================================
            // SECTION 9: REQUEST TRACKER
            // ==========================================
            item {
                SectionHeader("9. REQUEST TRACKER")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Requests Created", rtState.requestsCreatedCount.toString(), true)
                        DiagnosticRow("Requests Started", rtState.requestsStartedCount.toString(), true)
                        DiagnosticRow("Requests Sent", rtState.requestsSentCount.toString(), true)
                        DiagnosticRow("Requests Successful", rtState.requestsSuccessfulCount.toString(), true)
                        DiagnosticRow("Requests Failed", rtState.requestsFailedCount.toString(), rtState.requestsFailedCount == 0)
                        DiagnosticRow("Requests Retried", rtState.requestsRetriedCount.toString(), true)
                        DiagnosticRow("Requests Pending", rtState.requestsPendingCount.toString(), true)
                        DiagnosticRow("Requests Cancelled", rtState.requestsCancelledCount.toString(), true)
                        DiagnosticRow("Current Pending Requests", rtState.currentPendingRequestsCount.toString(), true)
                        DiagnosticRow("Oldest Pending Request", if (rtState.oldestPendingRequestAgeMs >= 0) "${rtState.oldestPendingRequestAgeMs}ms" else "N/A", true)
                        DiagnosticRow("Last Request ID", rtState.lastRequestId, true)
                        DiagnosticRow("Last Request State", rtState.lastRequestState, true)
                    }
                }
            }

            // ==========================================
            // SECTION 10: WEBSOCKET SEND PIPELINE
            // ==========================================
            item {
                SectionHeader("10. WEBSOCKET SEND PIPELINE")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Total Windows Created", rtState.totalWindowsCreated.toString(), true)
                        DiagnosticRow("Audio Messages Submitted (JSON)", rtState.audioPipelineMetrics.jsonAudioMessagesSubmitted.toString(), true)
                        DiagnosticRow("Audio Messages Accepted (JSON)", rtState.audioPipelineMetrics.jsonAudioMessagesAccepted.toString(), true)
                        DiagnosticRow("Audio Windows Queued", rtState.audioPipelineMetrics.audioWindowsQueued.toString(), true)
                        DiagnosticRow("Binary Audio Frames Sent", rtState.audioPipelineMetrics.binaryAudioFramesSent.toString(), true)
                        DiagnosticRow("Binary Audio Bytes Sent", "${rtState.audioPipelineMetrics.binaryAudioBytesSent} bytes", true)
                        DiagnosticRow("Control Messages Sent", rtState.audioPipelineMetrics.controlMessagesSent.toString(), true)
                        DiagnosticRow("Backend Audio Windows Acknowledged", rtState.audioPipelineMetrics.backendAudioWindowsAcknowledged.toString(), true)
                        DiagnosticRow("Predictions Received", rtState.audioPipelineMetrics.predictionsReceived.toString(), true)
                        DiagnosticRow("Final Results Received", rtState.audioPipelineMetrics.finalResultsReceived.toString(), true)
                        DiagnosticRow("All WS Messages Attempted", rtState.totalWsSendsAttempted.toString(), true)
                        DiagnosticRow("Total WS Sends Successful", rtState.totalWsSendsSuccessful.toString(), rtState.totalWsSendsSuccessful > 0)
                        DiagnosticRow("Total WS Sends Failed", rtState.totalWsSendsFailed.toString(), rtState.totalWsSendsFailed == 0)
                        DiagnosticRow("Last Sent Window", rtState.lastSentWindowId, true)
                        DiagnosticRow("Last Sent Request", rtState.lastSentRequestId, true)
                        DiagnosticRow("Last Send Time", if (rtState.lastSendTime > 0) dateFormat.format(Date(rtState.lastSendTime)) else "N/A", true)
                        DiagnosticRow("Last Send Result", rtState.lastSendResult, rtState.lastSendResult == "SUCCESS")
                        DiagnosticRow("Last Send Error", rtState.lastSendError, rtState.lastSendError == "N/A")
                        DiagnosticRow("Send Queue", rtState.sendQueueCount.toString(), true)
                    }
                }
            }

            // ==========================================
            // SECTION 11: DETECTION RESULTS
            // ==========================================
            item {
                SectionHeader("11. DETECTION RESULTS")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Results Received", rtState.resultsReceivedCount.toString(), rtState.resultsReceivedCount > 0)
                        DiagnosticRow("Last Result Window", rtState.lastResultWindowId, true)
                        DiagnosticRow("Last Classification", rtState.lastClassification, true)
                        DiagnosticRow("Raw Provider Classification", rtState.rawProviderClassification, true)
                        DiagnosticRow("Canonical Classification", rtState.canonicalClassification, true)
                        DiagnosticRow("Score", "${rtState.lastScore}/100", true)
                        DiagnosticRow("Confidence", "${rtState.lastConfidence * 100}%", true)
                        DiagnosticRow("Risk Level", rtState.riskLevel, rtState.riskLevel == "LOW")
                        DiagnosticRow("Last Detection Time", if (rtState.lastDetectionTimestamp > 0) dateFormat.format(Date(rtState.lastDetectionTimestamp)) else "N/A", true)
                        DiagnosticRow("Last Detection Latency", if (rtState.lastDetectionLatencyMs > 0) "${rtState.lastDetectionLatencyMs}ms" else "N/A", true)
                        DiagnosticRow("Aurigin Requests Completed", rtState.auriginRequestsCompleted.toString(), true)
                        DiagnosticRow("Aurigin Requests Failed", rtState.auriginRequestsFailed.toString(), true)
                    }
                }
            }

            // ==========================================
            // SECTION 12: NOTIFICATION STATE
            // ==========================================
            item {
                SectionHeader("12. NOTIFICATION STATE (HIGH PRIORITY)")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Notification Active", if (rtState.notificationActive) "YES" else "NO", rtState.notificationActive)
                        DiagnosticRow("Notification Type", rtState.notificationType, true)
                        DiagnosticRow("Notification Title", rtState.notificationTitle, true)
                        DiagnosticRow("Notification Body", rtState.notificationBody, true)
                        DiagnosticRow("Notification Classification", rtState.notificationClassification, true)
                        DiagnosticRow("Notification Score", "${rtState.notificationScore}/100", true)
                        DiagnosticRow("Notification Risk", rtState.notificationRisk, true)
                        DiagnosticRow("Last Notification Update", if (rtState.lastNotificationUpdateTimestamp > 0) dateFormat.format(Date(rtState.lastNotificationUpdateTimestamp)) else "N/A", true)
                        DiagnosticRow("Notification Source Event", rtState.notificationSourceEvent, true)
                        DiagnosticRow("Last Notification Reason", rtState.lastNotificationReason, true)
                        DiagnosticRow("Detection Result Available", if (rtState.detectionResultAvailable) "YES" else "NO", true)
                        DiagnosticRow("Notification State", rtState.notificationState, true)
                    }
                }
            }

            // ==========================================
            // SECTION 13: UI STATE
            // ==========================================
            item {
                SectionHeader("13. UI STATE")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Current UI Classification", rtState.currentUiClassification, true)
                        DiagnosticRow("Current UI Risk", rtState.currentUiRisk, true)
                        DiagnosticRow("Current UI Score", "${rtState.currentUiScore}/100", true)
                        DiagnosticRow("Current UI Confidence", "${rtState.currentUiConfidence * 100}%", true)
                        DiagnosticRow("UI State", rtState.uiState, true)
                        DiagnosticRow("Last UI Update", if (rtState.lastUiUpdateTimestamp > 0) dateFormat.format(Date(rtState.lastUiUpdateTimestamp)) else "N/A", true)
                        DiagnosticRow("Repository State", rtState.repositoryState, true)
                        DiagnosticRow("ViewModel State", rtState.viewModelState, true)
                    }
                }
            }

            // ==========================================
            // SECTION 14: CALL-END / FINAL FLUSH STATUS
            // ==========================================
            item {
                SectionHeader("14. CALL-END / FINAL FLUSH STATUS")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Call End Detected", if (rtState.callEndDetected) "YES" else "NO", true)
                        DiagnosticRow("Call End Time", if (rtState.callEndTimestamp > 0) dateFormat.format(Date(rtState.callEndTimestamp)) else "N/A", true)
                        DiagnosticRow("Final Flush", rtState.finalFlushStatus, true)
                        DiagnosticRow("Final Window", rtState.finalWindowId, true)
                        DiagnosticRow("Final Window Range", rtState.finalWindowRange, true)
                        DiagnosticRow("Final Window Duration", if (rtState.finalWindowDurationMs >= 0) "${rtState.finalWindowDurationMs}ms" else "N/A", true)
                        DiagnosticRow("Final Window Sent", if (rtState.finalWindowSent) "YES" else "NO", true)
                        DiagnosticRow("Call End Message", rtState.callEndMessageStatus, true)
                        DiagnosticRow("Pending Uploads At Call End", rtState.pendingUploadsAtCallEndCount.toString(), true)
                        DiagnosticRow("Pending Uploads Drained", if (rtState.pendingUploadsDrained) "YES" else "NO", true)
                        DiagnosticRow("WebSocket Close Requested", if (rtState.wsCloseRequested) "YES" else "NO", true)
                        DiagnosticRow("WebSocket Closed", if (rtState.wsClosed) "YES" else "NO", true)
                        DiagnosticRow("Service Stop Requested", if (rtState.serviceStopRequested) "YES" else "NO", true)
                        DiagnosticRow("Service Destroyed", if (rtState.finalServiceDestroyed) "YES" else "NO", true)
                    }
                }
            }

            // ==========================================
            // SECTION 15: ERROR / EXCEPTION STATUS
            // ==========================================
            item {
                SectionHeader("15. ERROR / EXCEPTION STATUS")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        DiagnosticRow("Last Error", rtState.lastError, rtState.lastError == "N/A")
                        DiagnosticRow("Error Component", rtState.errorComponent, true)
                        DiagnosticRow("Error Time", if (rtState.errorTimestamp > 0) dateFormat.format(Date(rtState.errorTimestamp)) else "N/A", true)
                        DiagnosticRow("Exception Type", rtState.exceptionType, true)
                        DiagnosticRow("Error Count", rtState.errorCount.toString(), rtState.errorCount == 0)
                        
                        if (rtState.recentErrors.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Recent Errors:",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            rtState.recentErrors.take(5).forEach { err ->
                                Text(
                                    text = "[${dateFormat.format(Date(err.timestamp))}] ${err.component}: ${err.message} (${err.exceptionType})",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                    color = RiskHighColor
                                )
                            }
                        }
                    }
                }
            }

            // ==========================================
            // SECTION 18: LAST EVENT TIMELINE
            // ==========================================
            item {
                SectionHeader("18. LAST EVENT TIMELINE")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (rtState.timelineEvents.isEmpty()) {
                            Text(
                                text = "No realtime events recorded yet.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextMuted
                            )
                        } else {
                            rtState.timelineEvents.take(25).forEach { evt ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = dateFormat.format(Date(evt.timestamp)).substring(11),
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                                        color = TextMuted
                                    )
                                    Text(
                                        text = "${evt.event} ${evt.detail}",
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp, fontWeight = FontWeight.Medium),
                                        color = TextPrimary,
                                        modifier = Modifier.weight(1f).padding(start = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // ==========================================
            // OEM STORAGE & RECURSIVE DISCOVERY (ORIGINAL UTILITIES)
            // ==========================================
            item {
                SectionHeader("OEM RECORDING DISCOVERY (RECURSIVE)")
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        DiagnosticRow(
                            label = "SAF Folder Access",
                            value = if (callRecordingsUri != null) {
                                val persistedPermissions = context.contentResolver.persistedUriPermissions
                                val isSafGranted = persistedPermissions.any { it.uri.toString() == callRecordingsUri && it.isReadPermission }
                                if (isSafGranted) "GRANTED (${Uri.parse(callRecordingsUri).lastPathSegment})" else "PERMISSION REVOKED"
                            } else {
                                "DEFAULT (Auto MediaStore / Music/PhoneRecord/)"
                            },
                            isOk = true
                        )
                        HorizontalDivider(color = GovBorder)
                        DiagnosticRow(
                            label = "Recursive Traversal Engine",
                            value = "ACTIVE (Traverses all PhoneRecord subdirectories)",
                            isOk = true
                        )

                        if (scanDetailsMessage != null) {
                            HorizontalDivider(color = GovBorder)
                            Text(
                                text = scanDetailsMessage ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Button(
                            onClick = {
                                if (!isScanning) {
                                    isScanning = true
                                    scanDetailsMessage = "Traversing subdirectories recursively..."
                                    scope.launch {
                                        val (candidates, stats) = withContext(Dispatchers.IO) {
                                            val discovery = SystemRecordingDiscovery(context)
                                            val list = discovery.discoverCandidateRecordings(
                                                callStartTimestamp = System.currentTimeMillis() - 86400_000L * 14,
                                                callEndTimestamp = System.currentTimeMillis() + 60_000L,
                                                safTreeUriString = callRecordingsUri
                                            )
                                            Pair(list, discovery.lastStats)
                                        }
                                        discoveredCandidates = candidates
                                        scanDetailsMessage = "Scan Complete:\n• ${stats.directoriesVisited} directories visited\n• ${stats.audioFilesFound} audio files encountered\n• ${stats.aacFilesFound} AAC files found\n• ${candidates.size} valid candidates discovered"
                                        isScanning = false
                                    }
                                }
                            },
                            shape = RoundedCornerShape(4.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                            modifier = Modifier.fillMaxWidth().testTag("test_scan_button")
                        ) {
                            Icon(imageVector = Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.size(8.dp))
                            Text(if (isScanning) "Traversing Subdirectories..." else "Test Scan OEM Recording Storage")
                        }
                    }
                }
            }

            // Discovered Candidates Preview if scan performed
            if (discoveredCandidates.isNotEmpty()) {
                item {
                    Text(
                        text = "DISCOVERED RECORDING CANDIDATES (${discoveredCandidates.size})",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                        color = TextMuted,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                    )
                }

                items(discoveredCandidates.take(5)) { cand ->
                    val extracted = RecordingMatcher.extractTimestampFromFilename(cand.displayName)
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = GovSurface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = cand.displayName,
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            if (cand.parentFolder != null) {
                                Text(
                                    text = "Folder: ${cand.parentFolder}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                            }
                            Text(
                                text = "Size: ${cand.size / 1024} KB | Extracted Time: ${if (extracted != null) dateFormat.format(Date(extracted)) else "N/A"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            // Recent Persistent Sessions
            item {
                SectionHeader("PERSISTENT CALL SESSIONS (ROOM)")
            }

            if (recentSessions.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GovSurface, RoundedCornerShape(4.dp))
                            .border(1.dp, GovBorder, RoundedCornerShape(4.dp))
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No call sessions recorded yet. Make a phone call to test background detection.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextMuted
                        )
                    }
                }
            } else {
                items(recentSessions) { session ->
                    SessionCard(session = session, dateFormat = dateFormat)
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
        color = TextMuted,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun PriorityRow(
    label: String,
    value: String,
    isOk: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
            color = TextPrimary
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold),
                color = if (isOk) GovBlue else TextSecondary
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(if (isOk) RiskLowColor else RiskHighColor, CircleShape)
            )
        }
    }
}

@Composable
private fun HealthSummaryRow(
    component: String,
    status: String,
    isHealthy: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = component,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
            color = TextPrimary
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, fontSize = 11.sp),
                color = TextSecondary
            )
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(if (isHealthy) RiskLowColor else RiskHighColor, CircleShape)
            )
        }
    }
}

@Composable
private fun CheckpointRow(
    checkpoint: String,
    checked: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "[${if (checked) "X" else " "}] $checkpoint",
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            color = if (checked) TextPrimary else TextMuted
        )
        Icon(
            imageVector = if (checked) Icons.Default.CheckCircle else Icons.Default.Info,
            contentDescription = null,
            tint = if (checked) RiskLowColor else TextMuted,
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    isOk: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = TextSecondary
            )
        }
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(if (isOk) RiskLowColor else RiskHighColor, CircleShape)
        )
    }
}

@Composable
private fun SessionCard(
    session: CallSessionEntity,
    dateFormat: SimpleDateFormat
) {
    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = GovSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${session.direction} CALL",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = GovBlue
                )
                Text(
                    text = session.state,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = when (session.state) {
                        "COMPLETED" -> RiskLowColor
                        "FAILED" -> RiskHighColor
                        else -> GovBlue
                    }
                )
            }
            Text(
                text = "Time: ${dateFormat.format(Date(session.startTimestamp))} (${session.durationSeconds}s)",
                style = MaterialTheme.typography.bodySmall,
                color = TextPrimary
            )
            if (session.matchedRecordingDisplayName != null) {
                Text(
                    text = "Matched: ${session.matchedRecordingDisplayName} (Score: ${session.recordingMatchScore}/100)",
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = TextSecondary
                )
            }
            if (session.backendSessionId != null) {
                Text(
                    text = "Backend ID: ${session.backendSessionId} | Chunks: ${session.chunksAnalyzed}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "Peak Risk: ${session.peakRisk} (${session.peakScore}/100)",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = when(session.peakRisk) {
                        "HIGH" -> RiskHighColor
                        "LOW" -> RiskLowColor
                        else -> GovBlue
                    }
                )
            }
            if (session.errorMessage != null) {
                Text(
                    text = "Note: ${session.errorMessage}",
                    style = MaterialTheme.typography.bodySmall,
                    color = RiskHighColor
                )
            }
        }
    }
}
