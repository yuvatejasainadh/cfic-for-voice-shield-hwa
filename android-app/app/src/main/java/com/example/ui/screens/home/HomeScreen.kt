package com.example.ui.screens.home

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.ReportProblem
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.domain.model.AnalysisReport
import com.example.ui.components.VoiceShieldLogo
import com.example.ui.components.VoiceShieldTopBar
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.getRiskColor
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    onOpenReport: (String) -> Unit,
    onViewAllHistory: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onNavigateToCybercrimeReport: () -> Unit,
    onNavigateToIdentityVerification: () -> Unit,
    onNavigateToEvidencePack: (String) -> Unit,
    onNavigateToSafetyGuidance: () -> Unit,
    onNavigateToLiveAnalysis: () -> Unit,
    appLanguage: com.example.ui.theme.AppLanguage = com.example.ui.theme.AppLanguage.ENGLISH,
    modifier: Modifier = Modifier
) {
    val recentAnalyses by viewModel.recentAnalyses.collectAsStateWithLifecycle()
    val autoRecordCalls by viewModel.autoRecordCalls.collectAsStateWithLifecycle()
    val backendStatus by viewModel.backendStatus.collectAsStateWithLifecycle()
    val detectorVersion by viewModel.detectorVersion.collectAsStateWithLifecycle()
    val realtimeState by viewModel.realtimeState.collectAsStateWithLifecycle()
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_START || event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.startForegroundHealthMonitoring()
            } else if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP || event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) {
                viewModel.pauseForegroundHealthMonitoring()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            viewModel.pauseForegroundHealthMonitoring()
        }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val allGranted = permissions.entries.all { it.value }
        if (allGranted) {
            viewModel.toggleAutoRecord(true)
        } else {
            viewModel.toggleAutoRecord(true)
        }
    }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(title = com.example.ui.theme.AppStrings.get("app_title", appLanguage))
        },
        containerColor = GovBgLight,
        modifier = modifier.fillMaxSize()
    ) { innerPadding ->
        LazyColumn(
            contentPadding = PaddingValues(top = 0.dp, bottom = 80.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
                .testTag("home_screen")
        ) {
            // Active Call Protection Card
            if (realtimeState.serviceRunning || realtimeState.callState != "IDLE") {
                item {
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = if (realtimeState.lastResult == "HIGH" || realtimeState.lastResult == "CRITICAL") com.example.ui.theme.RiskHighContainer else GovSurface),
                        border = androidx.compose.foundation.BorderStroke(2.dp, if (realtimeState.lastResult == "HIGH" || realtimeState.lastResult == "CRITICAL") com.example.ui.theme.RiskHighColor else GovBlue),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(
                                        imageVector = Icons.Default.Shield,
                                        contentDescription = null,
                                        tint = if (realtimeState.lastResult == "HIGH" || realtimeState.lastResult == "CRITICAL") com.example.ui.theme.RiskHighColor else GovBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "ACTIVE CALL PROTECTION",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                                        color = if (realtimeState.lastResult == "HIGH" || realtimeState.lastResult == "CRITICAL") com.example.ui.theme.RiskHighColor else GovBlue
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (realtimeState.lastResult == "HIGH" || realtimeState.lastResult == "CRITICAL") com.example.ui.theme.RiskHighColor else GovBlue)
                                )
                            }
                            
                            val riskLabel = realtimeState.userLabel ?: realtimeState.lastResult ?: "ANALYZING..."
                            val riskColor = when (riskLabel.uppercase()) {
                                "HIGH", "CRITICAL", "SPOOFED", "VOICE CLONING DETECTED" -> com.example.ui.theme.RiskHighColor
                                "MEDIUM", "SUSPICIOUS" -> com.example.ui.theme.RiskMediumColor
                                "LOW", "SAFE", "REAL", "GENUINE" -> com.example.ui.theme.RiskLowColor
                                else -> when (realtimeState.lastResult) {
                                    "HIGH", "CRITICAL" -> com.example.ui.theme.RiskHighColor
                                    "MEDIUM" -> com.example.ui.theme.RiskMediumColor
                                    "LOW", "SAFE" -> com.example.ui.theme.RiskLowColor
                                    else -> TextSecondary
                                }
                            }
                            
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Current Status: $riskLabel",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = riskColor
                                )
                                if (realtimeState.lastScore > 0) {
                                    Text(
                                        text = "Detection Probability: ${realtimeState.lastScore}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = TextSecondary
                                    )
                                }
                                Text(
                                    text = "Decision State: ${realtimeState.decisionState ?: "observing"} | Windows: ${realtimeState.windowCount}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextMuted
                                )
                                if (realtimeState.windowCount == 0) {
                                    Text(
                                        text = "Waiting for audio/WS → ${com.example.BuildConfig.BASE_URL}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = com.example.ui.theme.RiskHighColor
                                    )
                                }
                            }
                            
                            val isHighRisk = realtimeState.lastResult == "HIGH" || 
                                            realtimeState.lastResult == "CRITICAL" || 
                                            realtimeState.decisionState == "confirmed" ||
                                            riskLabel.uppercase() == "SPOOFED"
                            
                            if (isHighRisk) {
                                Text(
                                    text = "WARNING: Highly suspicious spectral patterns detected. This call may be an AI-powered voice clone.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                    color = com.example.ui.theme.RiskHighColor
                                )
                            }
                        }
                    }
                }
            }

            // Official Detector Status Card
            item {
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth().clickable { viewModel.checkBackendHealth() }
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val (indicatorColor, statusTitle, statusSub) = when (backendStatus) {
                            "READY" -> Triple(
                                com.example.ui.theme.RiskLowColor,
                                "PRODUCTION DETECTOR READY",
                                "FastAPI engine active ($detectorVersion) • TLS Verified"
                            )
                            "CONNECTED" -> Triple(
                                com.example.ui.theme.GovBlue,
                                "DETECTOR ONLINE",
                                "Connected to FastAPI backend • Asterion Neural Engine"
                            )
                            "OFFLINE" -> Triple(
                                com.example.ui.theme.RiskHighColor,
                                "DETECTOR SERVICE OFFLINE",
                                "Tap to retry connection to cfic-api.yuvatejasainadh.me"
                            )
                            "NO_INTERNET" -> Triple(
                                com.example.ui.theme.RiskMediumColor,
                                "NO INTERNET CONNECTION",
                                "Check network connectivity to reach cfic-api.yuvatejasainadh.me"
                            )
                            else -> Triple(
                                com.example.ui.theme.RiskMediumColor,
                                "CONNECTING TO ENGINE...",
                                "Verifying endpoint health and neural model readiness"
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(indicatorColor)
                        )
                        Column {
                            Text(
                                text = statusTitle,
                                style = MaterialTheme.typography.labelMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                ),
                                color = TextPrimary
                            )
                            Text(
                                text = statusSub,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }
            
            // Auto Analyze Calls Switch
            item {
                Card(
                    shape = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = GovSurface),
                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Auto Analyze Calls",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = TextPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Automatically analyze supported system call recordings after your calls end.",
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = autoRecordCalls,
                            onCheckedChange = { isChecked ->
                                if (isChecked) {
                                    val perms = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                                        arrayOf(
                                            Manifest.permission.READ_PHONE_STATE,
                                            Manifest.permission.POST_NOTIFICATIONS,
                                            Manifest.permission.READ_MEDIA_AUDIO
                                        )
                                    } else {
                                        arrayOf(
                                            Manifest.permission.READ_PHONE_STATE,
                                            Manifest.permission.READ_EXTERNAL_STORAGE
                                        )
                                    }
                                    permissionsLauncher.launch(perms)
                                } else {
                                    viewModel.toggleAutoRecord(false)
                                }
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = Color.White,
                                checkedTrackColor = GovBlue,
                                uncheckedThumbColor = TextMuted,
                                uncheckedTrackColor = GovSurface
                            )
                        )
                    }
                }
            }

            // Citizen Safety & Action Hub Section
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "CITIZEN SAFETY & ACTION HUB",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = TextMuted
                    )

                    // Grid or List of Action Cards
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ActionHubCard(
                            title = "CFIC Live Audio Stream Analysis",
                            subtitle = "Stream microphone audio via WebSocket to wss://cfic-api.yuvatejasainadh.me/ws/analyze (Deepfake, Risk & Combined)",
                            icon = Icons.Default.Security,
                            onClick = onNavigateToLiveAnalysis
                        )

                        ActionHubCard(
                            title = "Cybercrime Report Generator",
                            subtitle = "Prepare structured incident reports for 1930 / Bank complaints",
                            icon = Icons.Default.ReportProblem,
                            onClick = onNavigateToCybercrimeReport
                        )

                        ActionHubCard(
                            title = "Caller Identity Verification",
                            subtitle = "Check caller directory status & official verification guidance",
                            icon = Icons.Default.PersonSearch,
                            onClick = onNavigateToIdentityVerification
                        )

                        val latestReportId = recentAnalyses.firstOrNull()?.id
                        ActionHubCard(
                            title = "Evidence Package Generator",
                            subtitle = if (latestReportId != null) "Export acoustic evidence for recent call session" else "Generate evidence summary package",
                            icon = Icons.Default.FolderZip,
                            onClick = {
                                if (latestReportId != null) {
                                    onNavigateToEvidencePack(latestReportId)
                                } else {
                                    onNavigateToCybercrimeReport()
                                }
                            }
                        )

                        ActionHubCard(
                            title = "Safety & Fraud Guidance",
                            subtitle = "Actionable rules for OTP, UPI, and voice impersonation safety",
                            icon = Icons.Default.Description,
                            onClick = onNavigateToSafetyGuidance
                        )
                    }
                }
            }

            // Recent Activity Section
            item {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "RECENT SECURITY ACTIVITY",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.2.sp
                        ),
                        color = TextMuted
                    )

                    Text(
                        text = "View All",
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold
                        ),
                        color = GovBlue,
                        modifier = Modifier
                            .clickable { onViewAllHistory() }
                            .padding(4.dp)
                            .testTag("view_all_history_button")
                    )
                }
            }

            if (recentAnalyses.isEmpty()) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GovSurface, RoundedCornerShape(4.dp))
                            .border(1.dp, GovBorder, RoundedCornerShape(4.dp))
                            .padding(vertical = 36.dp, horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .background(GovBlue.copy(alpha = 0.05f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                VoiceShieldLogo(modifier = Modifier.size(24.dp))
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "No Activity Yet",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                                Text(
                                    text = "When you place or receive calls, realtime risk results will appear here.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            } else {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(GovSurface, RoundedCornerShape(4.dp))
                            .border(1.dp, GovBorder, RoundedCornerShape(4.dp))
                    ) {
                        recentAnalyses.forEachIndexed { index, report ->
                            RecentActivityRow(
                                report = report,
                                onClick = { onOpenReport(report.id) }
                            )
                            if (index < recentAnalyses.size - 1) {
                                HorizontalDivider(color = GovBorder)
                            }
                        }
                    }
                }
            }

            // Trust / Footer Info
            item {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "Citizen Cyber Safety",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    Text(
                        text = "VoiceShield is a prototype security system designed to help citizens identify potential AI-powered voice impersonation attacks.",
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                        color = TextMuted,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.clickable { onOpenPrivacy() }) {
                        VoiceShieldLogo(
                            modifier = Modifier.size(12.dp),
                            contentDescription = null
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "Privacy-first voice protection",
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = TextMuted
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ActionHubCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = GovSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .background(GovBlue.copy(alpha = 0.1f), RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = GovBlue,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}

@Composable
fun RecentActivityRow(
    report: AnalysisReport,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dateFormat = SimpleDateFormat("dd MMM yyyy • hh:mm a", Locale.getDefault())
    val dateText = dateFormat.format(Date(report.timestamp))
    val riskColor = if (report.status == com.example.domain.model.AnalysisStatus.ACTIVE) GovBlue else getRiskColor(report.riskLevel)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(16.dp)
            .testTag("recent_analysis_card_${report.id}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = report.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            Text(
                text = if (report.status == com.example.domain.model.AnalysisStatus.ACTIVE) "Analyzing now..." else dateText,
                style = MaterialTheme.typography.bodySmall,
                color = if (report.status == com.example.domain.model.AnalysisStatus.ACTIVE) GovBlue else TextMuted
            )
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (report.status == com.example.domain.model.AnalysisStatus.ACTIVE) "ACTIVE" else "${report.riskLevel.label.uppercase()} RISK",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.5.sp
                ),
                color = riskColor
            )
            if (report.status != com.example.domain.model.AnalysisStatus.ACTIVE) {
                Text(
                    text = "${report.riskScore}/100",
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Medium,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                    ),
                    color = TextSecondary
                )
            } else {
                Text(
                    text = "${report.segmentsAnalyzed} chunks",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }
    }
}
