package com.example.ui.screens.live

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.CficAnalysisMode
import com.example.data.remote.CficDeepfakeResult
import com.example.data.remote.CficRiskResult
import com.example.data.remote.CficServerResponse
import com.example.data.repository.CficSessionState
import com.example.domain.model.AnalysisReport
import com.example.domain.model.RiskLevel
import com.example.ui.components.VoiceShieldTopBar
import com.example.ui.components.WaveformVisualizer
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskHighContainer
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.RiskLowContainer
import com.example.ui.theme.RiskMediumColor
import com.example.ui.theme.RiskMediumContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.IconButton

@Composable
fun LiveAnalysisScreen(
    viewModel: LiveAnalysisViewModel,
    onNavigateBack: () -> Unit,
    onOpenReport: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedMode by viewModel.selectedMode.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val latestReport by viewModel.latestReport.collectAsStateWithLifecycle()
    val serverResponse by viewModel.latestServerResponse.collectAsStateWithLifecycle()
    val errorMessage by viewModel.errorMessage.collectAsStateWithLifecycle()
    val partialWarning by viewModel.partialSuccessWarning.collectAsStateWithLifecycle()
    val amplitude by viewModel.amplitudeLevel.collectAsStateWithLifecycle()
    val isRecording by viewModel.isRecording.collectAsStateWithLifecycle()

    val context = LocalContext.current

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { isGranted: Boolean ->
        if (isGranted) {
            viewModel.startAnalysis()
        }
    }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(
                title = "CFIC Unified Live Analysis",
                subtitle = "Real-Time WebSocket Audio Inference",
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
            contentPadding = PaddingValues(top = 16.dp, bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            // Mode Selection Header Card
            item {
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "1. SELECT ANALYSIS PIPELINE MODE",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = TextMuted
                        )

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ModeChip(
                                mode = CficAnalysisMode.DEEPFAKE_DETECTION,
                                icon = Icons.Default.Psychology,
                                label = "Deepfake",
                                selected = selectedMode == CficAnalysisMode.DEEPFAKE_DETECTION,
                                enabled = sessionState == CficSessionState.IDLE || sessionState == CficSessionState.COMPLETED || sessionState == CficSessionState.ERROR,
                                onClick = { viewModel.selectMode(CficAnalysisMode.DEEPFAKE_DETECTION) },
                                modifier = Modifier.weight(1f)
                            )

                            ModeChip(
                                mode = CficAnalysisMode.RISK_ASSESSMENT,
                                icon = Icons.Default.Analytics,
                                label = "Risk & Fraud",
                                selected = selectedMode == CficAnalysisMode.RISK_ASSESSMENT,
                                enabled = sessionState == CficSessionState.IDLE || sessionState == CficSessionState.COMPLETED || sessionState == CficSessionState.ERROR,
                                onClick = { viewModel.selectMode(CficAnalysisMode.RISK_ASSESSMENT) },
                                modifier = Modifier.weight(1f)
                            )

                            ModeChip(
                                mode = CficAnalysisMode.COMBINED,
                                icon = Icons.Default.Security,
                                label = "Combined",
                                selected = selectedMode == CficAnalysisMode.COMBINED,
                                enabled = sessionState == CficSessionState.IDLE || sessionState == CficSessionState.COMPLETED || sessionState == CficSessionState.ERROR,
                                onClick = { viewModel.selectMode(CficAnalysisMode.COMBINED) },
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = when (selectedMode) {
                                CficAnalysisMode.DEEPFAKE_DETECTION -> "Analyzes vocal spectral markers for AI speech cloning or voice manipulation."
                                CficAnalysisMode.RISK_ASSESSMENT -> "Analyzes spoken content for social engineering, fraud indicators, and threat risk."
                                CficAnalysisMode.COMBINED -> "Runs both deepfake detection and risk assessment pipelines concurrently."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            // Live Audio Stream & Recording Interface Card
            item {
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Text(
                            text = "2. REAL-TIME AUDIO STREAMING",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = TextMuted,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Status Badge
                        var statusText = "READY TO RECORD"
                        var statusBg = GovBgLight
                        var statusColor = TextSecondary

                        when (sessionState) {
                            CficSessionState.IDLE -> {
                                statusText = "READY TO RECORD"
                                statusBg = GovBgLight
                                statusColor = TextSecondary
                            }
                            CficSessionState.CONNECTING -> {
                                statusText = "CONNECTING WSS..."
                                statusBg = GovBgLight
                                statusColor = GovBlue
                            }
                            CficSessionState.CONNECTED_WAITING_START -> {
                                statusText = "STARTING SESSION..."
                                statusBg = GovBgLight
                                statusColor = GovBlue
                            }
                            CficSessionState.RECORDING_STREAMING -> {
                                statusText = "STREAMING 16KHZ PCM AUDIO"
                                statusBg = RiskHighContainer
                                statusColor = RiskHighColor
                            }
                            CficSessionState.STOPPING_WAITING_FINAL -> {
                                statusText = "PROCESSING ANALYSIS..."
                                statusBg = GovBgLight
                                statusColor = GovBlue
                            }
                            CficSessionState.COMPLETED -> {
                                statusText = "ANALYSIS COMPLETED"
                                statusBg = RiskLowContainer
                                statusColor = RiskLowColor
                            }
                            CficSessionState.PARTIAL_SUCCESS -> {
                                statusText = "PARTIAL SUCCESS"
                                statusBg = RiskMediumContainer
                                statusColor = RiskMediumColor
                            }
                            CficSessionState.ERROR -> {
                                statusText = "STREAMING ERROR"
                                statusBg = RiskHighContainer
                                statusColor = RiskHighColor
                            }
                        }

                        Box(
                            modifier = Modifier
                                .background(statusBg, RoundedCornerShape(16.dp))
                                .border(1.dp, statusColor.copy(alpha = 0.3f), RoundedCornerShape(16.dp))
                                .padding(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (sessionState == CficSessionState.CONNECTING || sessionState == CficSessionState.STOPPING_WAITING_FINAL) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = statusColor
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(statusColor)
                                    )
                                }
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.5.sp
                                    ),
                                    color = statusColor
                                )
                            }
                        }

                        // Audio Waveform Visualization
                        WaveformVisualizer(
                            isAnalyzing = isRecording,
                            amplitude = amplitude,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(54.dp)
                        )

                        // Big Record / Stop Action Button
                        Row(
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (sessionState == CficSessionState.RECORDING_STREAMING) {
                                Button(
                                    onClick = { viewModel.stopAnalysis() },
                                    colors = ButtonDefaults.buttonColors(containerColor = RiskHighColor),
                                    shape = CircleShape,
                                    modifier = Modifier.size(72.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Stop,
                                        contentDescription = "Stop Streaming",
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            } else if (sessionState == CficSessionState.CONNECTING || sessionState == CficSessionState.STOPPING_WAITING_FINAL) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(56.dp),
                                    color = GovBlue
                                )
                            } else {
                                Button(
                                    onClick = {
                                        if (viewModel.hasMicPermission()) {
                                            viewModel.startAnalysis()
                                        } else {
                                            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                    shape = CircleShape,
                                    modifier = Modifier.size(72.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Mic,
                                        contentDescription = "Start Streaming",
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = if (isRecording) "Tap red button to stop recording and finish analysis" else "Tap microphone to stream speech to wss://cfic-api.yuvatejasainadh.me/ws/analyze",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Error Display Card
            if (errorMessage != null) {
                item {
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = RiskHighContainer),
                        border = androidx.compose.foundation.BorderStroke(1.dp, RiskHighColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ReportProblem,
                                contentDescription = null,
                                tint = RiskHighColor,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Streaming Error",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = RiskHighColor
                                )
                                Text(
                                    text = errorMessage!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }

            // Partial Success Warning Banner
            if (partialWarning != null) {
                item {
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = RiskMediumContainer),
                        border = androidx.compose.foundation.BorderStroke(1.dp, RiskMediumColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = RiskMediumColor,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Partial Pipeline Outcome",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = RiskMediumColor
                                )
                                Text(
                                    text = partialWarning!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextPrimary
                                )
                                Text(
                                    text = "Results from the successful pipeline have been preserved below.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // Results Section
            if (serverResponse != null || latestReport != null) {
                item {
                    Text(
                        text = "3. CFIC INFERENCE RESULTS",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = TextMuted
                    )
                }

                // Render Deepfake Detection Card
                if (selectedMode == CficAnalysisMode.DEEPFAKE_DETECTION || selectedMode == CficAnalysisMode.COMBINED) {
                    item {
                        DeepfakeResultCard(
                            result = serverResponse?.deepfakeDetection,
                            report = latestReport
                        )
                    }
                }

                // Render Risk Assessment Card
                if (selectedMode == CficAnalysisMode.RISK_ASSESSMENT || selectedMode == CficAnalysisMode.COMBINED) {
                    item {
                        RiskAssessmentResultCard(
                            result = serverResponse?.riskAssessment,
                            report = latestReport
                        )
                    }
                }

                // Reset / Full Report Actions
                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = { viewModel.resetSession() },
                            shape = RoundedCornerShape(4.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("New Session")
                        }

                        if (latestReport != null) {
                            Button(
                                onClick = { onOpenReport(latestReport!!.id) },
                                colors = ButtonDefaults.buttonColors(containerColor = GovBlue),
                                shape = RoundedCornerShape(4.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Full Report")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ModeChip(
    mode: CficAnalysisMode,
    icon: ImageVector,
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (selected) GovBlue else GovSurface
    val contentColor = if (selected) Color.White else TextPrimary
    val borderColor = if (selected) GovBlue else GovBorder

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(4.dp))
            .clickable(enabled = enabled) { onClick() }
            .padding(vertical = 12.dp, horizontal = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = contentColor,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    fontSize = 11.sp
                ),
                color = contentColor,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun DeepfakeResultCard(
    result: CficDeepfakeResult?,
    report: AnalysisReport?
) {
    val label = result?.label ?: report?.classification ?: "ANALYZED"
    val isDeepfake = result?.isDeepfake
        ?: (label.contains("FAKE", ignoreCase = true) || label.contains("SPOOFED", ignoreCase = true) || report?.riskLevel == RiskLevel.HIGH)
    val confidence = result?.confidence ?: report?.confidence ?: 0.9f
    val reasons = result?.reasons ?: report?.reasons ?: emptyList()

    val badgeColor = if (isDeepfake) RiskHighColor else RiskLowColor
    val badgeBg = if (isDeepfake) RiskHighContainer else RiskLowContainer

    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = GovSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Psychology,
                        contentDescription = null,
                        tint = GovBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "DEEPFAKE DETECTION RESULTS",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        ),
                        color = TextPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .background(badgeBg, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isDeepfake) "AI CLONE DETECTED" else "GENUINE VOICE",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeColor
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Classification Label",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Text(
                        text = label.uppercase(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = badgeColor
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Model Confidence",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Text(
                        text = "${(confidence * 100).toInt()}%",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = TextPrimary
                    )
                }
            }

            if (result?.summary != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(GovBgLight, RoundedCornerShape(4.dp))
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Total", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text("${result.summary.totalSegments ?: result.summary.processedSegments ?: 0}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Genuine", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text("${result.summary.genuineSegments ?: 0}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = RiskLowColor))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Fake", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                        Text("${result.summary.fakeSegments ?: 0}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = RiskHighColor))
                    }
                    if (result.summary.failedSegments != null && result.summary.failedSegments > 0) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Failed", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                            Text("${result.summary.failedSegments}", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, color = RiskMediumColor))
                        }
                    }
                }
            }

            if (result?.segments != null && result.segments.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Authoritative Segment Timeline:",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    result.segments.forEachIndexed { idx, seg ->
                        val isSegFake = seg.isDeepfake == true || seg.displayLabel.contains("FAKE") || seg.displayLabel.contains("SPOOFED")
                        val segColor = if (isSegFake) RiskHighColor else RiskLowColor
                        val startSec = seg.start ?: (idx * 5.0)
                        val endSec = seg.end ?: (startSec + (seg.duration ?: 5.0))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(GovBgLight, RoundedCornerShape(4.dp))
                                .border(1.dp, GovBorder, RoundedCornerShape(4.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(segColor)
                                )
                                Text(
                                    text = "Segment ${idx + 1} (${String.format(java.util.Locale.US, "%.1fs - %.1fs", startSec, endSec)})",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = TextPrimary
                                )
                            }

                            Text(
                                text = "${seg.displayLabel} (${(seg.displayConfidence * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = segColor
                            )
                        }
                    }
                }
            }

            if (reasons.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Acoustic & Prosodic Indicators:",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    reasons.forEach { reason ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = GovBlue,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RiskAssessmentResultCard(
    result: CficRiskResult?,
    report: AnalysisReport?
) {
    val riskScore = result?.riskScore ?: report?.riskScore ?: 15
    val riskLevelLabel = result?.riskLevel ?: report?.riskLevel?.label ?: "LOW"
    val language = result?.language ?: report?.detectedLanguage ?: "Auto"
    val transcript = result?.transcript ?: report?.fullTranscript
    val indicators = result?.indicators?.ifEmpty { result.reasons } ?: report?.reasons ?: emptyList()

    val riskColor = when (riskLevelLabel.uppercase()) {
        "HIGH", "CRITICAL" -> RiskHighColor
        "MEDIUM", "SUSPICIOUS" -> RiskMediumColor
        else -> RiskLowColor
    }

    val riskContainer = when (riskLevelLabel.uppercase()) {
        "HIGH", "CRITICAL" -> RiskHighContainer
        "MEDIUM", "SUSPICIOUS" -> RiskMediumContainer
        else -> RiskLowContainer
    }

    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = GovSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Analytics,
                        contentDescription = null,
                        tint = GovBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "RISK ASSESSMENT RESULTS",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        ),
                        color = TextPrimary
                    )
                }

                Box(
                    modifier = Modifier
                        .background(riskContainer, RoundedCornerShape(4.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${riskLevelLabel.uppercase()} RISK",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = riskColor
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Overall Threat Risk Score",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Text(
                        text = "$riskScore / 100",
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace
                        ),
                        color = riskColor
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "Detected Language",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                    Text(
                        text = language.uppercase(),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = TextPrimary
                    )
                }
            }

            if (!transcript.isNullOrBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Speech Transcript:",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GovBgLight, RoundedCornerShape(4.dp))
                            .border(1.dp, GovBorder, RoundedCornerShape(4.dp))
                            .padding(10.dp)
                    ) {
                        Text(
                            text = "\"$transcript\"",
                            style = MaterialTheme.typography.bodySmall.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                            color = TextPrimary
                        )
                    }
                }
            }

            if (indicators.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Risk Indicators & Fraud Triggers:",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    indicators.forEach { ind ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = riskColor,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = ind,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}
