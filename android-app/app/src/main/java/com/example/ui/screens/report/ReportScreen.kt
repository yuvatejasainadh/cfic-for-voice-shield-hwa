package com.example.ui.screens.report

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.SpeakerTranscriptItem
import com.example.domain.model.AnalysisReport
import com.example.domain.model.AnalysisSource
import com.example.domain.model.RiskLevel
import com.example.domain.model.SuspiciousIndicator
import com.example.ui.components.RiskMeter
import com.example.ui.components.VoiceShieldTopBar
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ReportScreen(
    reportId: String,
    viewModel: ReportViewModel,
    onNavigateBack: () -> Unit,
    onNavigateToTranscript: (String) -> Unit,
    onNavigateToVerification: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val report by viewModel.report.collectAsStateWithLifecycle()

    LaunchedEffect(reportId) {
        viewModel.loadReport(reportId)
    }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(
                title = "Security Assessment Report",
                subtitle = "FastAPI Authenticity & Diarization Record",
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("back_button")) {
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
        if (report == null) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.fillMaxSize().padding(innerPadding)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(color = GovBlue, strokeWidth = 2.dp)
                    Text("Loading assessment...", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            val currentReport = report!!
            val dateFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
            val formattedDate = dateFormat.format(Date(currentReport.timestamp))
            val durationString = String.format("%02d:%02d", currentReport.durationSeconds / 60, currentReport.durationSeconds % 60)

            LazyColumn(
                contentPadding = PaddingValues(bottom = 32.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
                    .testTag("report_screen")
            ) {
                // Official Forensic Header Banner
                item {
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = GovSurface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Assessment Record", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    text = currentReport.id.take(22),
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace
                                    ),
                                    color = TextPrimary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Classification", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    text = currentReport.classification.ifEmpty { currentReport.riskLevel.name },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = getRiskColor(currentReport.riskLevel)
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("AI Clone Probability", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    text = currentReport.aiProbability?.let { "${(it * 100).toInt()}%" } ?: "Not available",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Confidence Score", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    text = if (currentReport.confidence > 0f) "${(currentReport.confidence * 100).toInt()}%" else "Not available",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }

                            if (!currentReport.detectedLanguage.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Detected Language", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text(
                                        text = "${currentReport.detectedLanguage}${if (!currentReport.detectedLanguageCode.isNullOrBlank()) " (${currentReport.detectedLanguageCode})" else ""}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                }
                            }

                            if (currentReport.detectorVersion.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Detector Engine", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text(
                                        text = currentReport.detectorVersion,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextSecondary
                                    )
                                }
                            }

                            if (currentReport.processingTimeMs > 0) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Processing Latency", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text(
                                        text = "${currentReport.processingTimeMs} ms (${String.format("%.1f", currentReport.processingTimeMs / 1000.0)}s)",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextSecondary
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text("Timestamp", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(formattedDate, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            }
                        }
                    }
                }

                // Degraded Quality Warning Banner if backend signaled degraded transcription
                if (currentReport.transcriptionQualityStatus == "degraded") {
                    item {
                        Card(
                            shape = RoundedCornerShape(4.dp),
                            colors = CardDefaults.cardColors(containerColor = RiskMediumContainer),
                            border = androidx.compose.foundation.BorderStroke(1.dp, RiskMediumColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = RiskMediumColor, modifier = Modifier.size(20.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Transcript quality may be imperfect.",
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextPrimary
                                    )
                                    if (currentReport.transcriptionQualityReasons.isNotEmpty()) {
                                        Text(
                                            text = "Reason: ${currentReport.transcriptionQualityReasons.joinToString(", ")}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Fallback Provider Notice if fallback transcription was used
                if (currentReport.providerFallbackUsed) {
                    item {
                        Card(
                            shape = RoundedCornerShape(4.dp),
                            colors = CardDefaults.cardColors(containerColor = GovSurface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = null, tint = GovBlue, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "Primary transcription provider unavailable; fallback transcription used (${currentReport.providerUsed ?: "Secondary engine"}).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary
                                )
                            }
                        }
                    }
                }

                // Authoritative Risk Assessment Score Meter
                item {
                    Text(
                        text = "AUTHENTICITY & RISK ASSESSMENT",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                        color = TextMuted,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = GovSurface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            RiskMeter(
                                score = currentReport.riskScore,
                                riskLevel = currentReport.riskLevel
                            )
                        }
                    }
                }

                // Assessment Interpretation Card
                item {
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = getRiskContainerColor(currentReport.riskLevel).copy(alpha = 0.5f)),
                        border = androidx.compose.foundation.BorderStroke(1.dp, getRiskColor(currentReport.riskLevel).copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Icon(
                                    imageVector = if (currentReport.riskLevel == RiskLevel.LOW) Icons.Default.CheckCircle else Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = getRiskColor(currentReport.riskLevel),
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Forensic Assessment",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = TextPrimary
                                )
                            }
                            Text(
                                text = currentReport.summaryText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextPrimary
                            )
                            if (currentReport.riskLevel == RiskLevel.HIGH || currentReport.riskLevel == RiskLevel.CRITICAL) {
                                Text(
                                    text = "This result indicates synthetic speech or clone characteristics. Verify the speaker through an independent trusted channel before acting on requests.",
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    color = TextPrimary,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }

                // Risk Assessment Reasons & Key Indicators
                if (currentReport.reasons.isNotEmpty() || currentReport.suspiciousIndicators.isNotEmpty()) {
                    item {
                        Text(
                            text = "RISK ASSESSMENT REASONS & INDICATORS",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                            color = TextMuted,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Card(
                            shape = RoundedCornerShape(4.dp),
                            colors = CardDefaults.cardColors(containerColor = GovSurface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                currentReport.reasons.forEach { reason ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = getRiskColor(currentReport.riskLevel), modifier = Modifier.size(16.dp))
                                        Text(
                                            text = reason,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = TextPrimary
                                        )
                                    }
                                }
                                currentReport.suspiciousIndicators.forEach { ind ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Default.Warning, contentDescription = null, tint = getRiskColor(currentReport.riskLevel), modifier = Modifier.size(16.dp))
                                        Column {
                                            Text(text = ind.title, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                                            Text(text = ind.description, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Conversation & Full Transcript Card
                if (currentReport.speakerTimeline.isNotEmpty() || !currentReport.fullTranscript.isNullOrBlank() || currentReport.transcriptSegments.isNotEmpty()) {
                    item {
                        Text(
                            text = "CONVERSATION & SPEECH TRANSCRIPT",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                            color = TextMuted,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                        Card(
                            shape = RoundedCornerShape(4.dp),
                            colors = CardDefaults.cardColors(containerColor = GovSurface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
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
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(Icons.Default.Group, contentDescription = null, tint = GovBlue, modifier = Modifier.size(18.dp))
                                        Text(
                                            text = "${currentReport.speakerCount} Speaker${if (currentReport.speakerCount > 1) "s" else ""} Identified",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = TextPrimary
                                        )
                                    }

                                    if (!currentReport.detectedLanguage.isNullOrBlank()) {
                                        Text(
                                            text = "Lang: ${currentReport.detectedLanguage}",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            color = GovBlue
                                        )
                                    }
                                }

                                HorizontalDivider(color = GovBorder)

                                // Show preview of diarized conversation segments or full transcript
                                if (currentReport.speakerTimeline.isNotEmpty()) {
                                    currentReport.speakerTimeline.take(3).forEach { seg ->
                                        SpeakerTimelineItemRow(seg)
                                    }

                                    if (currentReport.speakerTimeline.size > 3) {
                                        Text(
                                            text = "+ ${currentReport.speakerTimeline.size - 3} more segments in full transcript",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextMuted
                                        )
                                    }
                                } else if (!currentReport.fullTranscript.isNullOrBlank()) {
                                    Text(
                                        text = "\"${currentReport.fullTranscript}\"",
                                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                                        color = TextPrimary
                                    )
                                }

                                OutlinedButton(
                                    onClick = { onNavigateToTranscript(currentReport.id) },
                                    shape = RoundedCornerShape(4.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = GovBlue),
                                    border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                                    modifier = Modifier.fillMaxWidth().height(44.dp).testTag("view_full_transcript_button")
                                ) {
                                    Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.size(8.dp))
                                    Text("View Complete Speech Transcript", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                                }
                            }
                        }
                    }
                }

                // Recommended Actions
                item {
                    Text(
                        text = "SECURITY PROTOCOL & ACTIONS",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                        color = TextMuted,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = GovSurface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (currentReport.riskLevel == RiskLevel.HIGH || currentReport.riskLevel == RiskLevel.CRITICAL) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    ActionItem("1", "Do not transfer money or authorize transactions.")
                                    ActionItem("2", "Do not share OTPs, credentials, or sensitive files.")
                                    ActionItem("3", "Hang up and call back directly on a verified contact number.")
                                    ActionItem("4", "Initiate voice passphrase verification.")
                                }
                                Button(
                                    onClick = { onNavigateToVerification(currentReport.id) },
                                    colors = ButtonDefaults.buttonColors(containerColor = GovBlue, contentColor = Color.White),
                                    shape = RoundedCornerShape(4.dp),
                                    modifier = Modifier.fillMaxWidth().height(48.dp)
                                ) {
                                    Text("Perform Identity Verification Challenge", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                                }
                            } else {
                                Text(
                                    text = "No immediate security threat identified. Maintain standard awareness for unexpected requests.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }

                // Neural Detection Findings & Reasons
                item {
                    Text(
                        text = "DETECTION FINDINGS & REASONS",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                        color = TextMuted,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                if (currentReport.reasons.isNotEmpty()) {
                    items(currentReport.reasons) { reason ->
                        Card(
                            shape = RoundedCornerShape(4.dp),
                            colors = CardDefaults.cardColors(containerColor = GovSurface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(8.dp).clip(CircleShape).background(getRiskColor(currentReport.riskLevel))
                                )
                                Text(
                                    text = reason,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                } else if (currentReport.suspiciousIndicators.isNotEmpty()) {
                    items(currentReport.suspiciousIndicators) { indicator ->
                        SecurityFindingCard(indicator = indicator)
                    }
                } else {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().background(GovSurface, RoundedCornerShape(4.dp)).border(1.dp, GovBorder, RoundedCornerShape(4.dp)).padding(20.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("No suspicious vocal anomalies or synthetic speech artifacts detected.", color = TextMuted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SpeakerTimelineItemRow(item: SpeakerTranscriptItem) {
    val startStr = formatTimestamp(item.start)
    val endStr = formatTimestamp(item.end)

    Column(
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.speakerLabel.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                color = GovBlue
            )
            Text(
                text = "$startStr - $endStr",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace),
                color = TextMuted
            )
        }
        Text(
            text = item.text,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
    }
}

private fun formatTimestamp(seconds: Double): String {
    val totalSec = seconds.toInt()
    val mins = totalSec / 60
    val secs = totalSec % 60
    val millis = ((seconds - totalSec) * 100).toInt()
    return String.format("%02d:%02d.%02d", mins, secs, millis)
}

@Composable
fun ActionItem(number: String, text: String) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            text = number,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold),
            color = GovBlue
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = TextPrimary
        )
    }
}

@Composable
fun SecurityFindingCard(indicator: SuspiciousIndicator) {
    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = GovSurface),
        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(14.dp)
        ) {
            Text(
                text = indicator.severity.label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                color = getRiskColor(indicator.severity)
            )
            Text(
                text = indicator.title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = TextPrimary
            )
            Text(
                text = indicator.description,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

fun getRiskColor(riskLevel: RiskLevel): Color {
    return when (riskLevel) {
        RiskLevel.LOW -> RiskLowColor
        RiskLevel.MEDIUM -> RiskMediumColor
        RiskLevel.HIGH, RiskLevel.CRITICAL -> RiskHighColor
    }
}

fun getRiskContainerColor(riskLevel: RiskLevel): Color {
    return when (riskLevel) {
        RiskLevel.LOW -> RiskLowContainer
        RiskLevel.MEDIUM -> RiskMediumContainer
        RiskLevel.HIGH, RiskLevel.CRITICAL -> RiskHighContainer
    }
}
