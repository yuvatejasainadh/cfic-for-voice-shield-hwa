package com.example.ui.screens.transcript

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
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.remote.SpeakerTranscriptItem
import com.example.domain.model.TranscriptSegment
import com.example.ui.components.VoiceShieldTopBar
import com.example.ui.screens.report.ReportViewModel
import com.example.ui.theme.GovBgLight
import com.example.ui.theme.GovBlue
import com.example.ui.theme.GovBorder
import com.example.ui.theme.GovSurface
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskHighContainer
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun TranscriptScreen(
    reportId: String,
    viewModel: ReportViewModel,
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val report by viewModel.report.collectAsStateWithLifecycle()

    LaunchedEffect(reportId) {
        viewModel.loadReport(reportId)
    }

    Scaffold(
        topBar = {
            VoiceShieldTopBar(
                title = "Conversation Transcript",
                subtitle = "Multilingual Speaker Diarization Timeline",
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
                    Text("Loading transcript...", color = TextMuted, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else {
            val currentReport = report!!
            val dateFormat = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault())
            val formattedDate = dateFormat.format(Date(currentReport.timestamp))
            val durationString = String.format("%02d:%02d", currentReport.durationSeconds / 60, currentReport.durationSeconds % 60)

            LazyColumn(
                contentPadding = PaddingValues(bottom = 32.dp, top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp)
                    .testTag("transcript_screen")
            ) {
                // Header Metadata Card
                item {
                    Card(
                        shape = RoundedCornerShape(4.dp),
                        colors = CardDefaults.cardColors(containerColor = GovSurface),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Assessment ID", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(
                                    currentReport.id.take(24),
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
                                    color = TextPrimary
                                )
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Timestamp", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(formattedDate, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            }
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Audio Duration", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                Text(durationString, style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = TextPrimary)
                            }
                            if (!currentReport.detectedLanguage.isNullOrBlank()) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Detected Language", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text(
                                        "${currentReport.detectedLanguage}${if (!currentReport.detectedLanguageCode.isNullOrBlank()) " (${currentReport.detectedLanguageCode})" else ""}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = GovBlue
                                    )
                                }
                            }
                            if (!currentReport.providerUsed.isNullOrBlank()) {
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Transcription Engine", style = MaterialTheme.typography.labelSmall, color = TextMuted)
                                    Text(
                                        "${currentReport.providerUsed}${if (!currentReport.providerModel.isNullOrBlank()) " (${currentReport.providerModel})" else ""}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                // Speaker Count & Info Bar
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "SPEAKER TIMELINE (${if (currentReport.speakerTimeline.isNotEmpty()) currentReport.speakerTimeline.size else currentReport.transcriptSegments.size} TURNS)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp),
                            color = TextMuted
                        )

                        Text(
                            text = "${currentReport.speakerCount} Speaker${if (currentReport.speakerCount > 1) "s" else ""}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = GovBlue
                        )
                    }
                }

                // Diarization timeline items
                if (currentReport.speakerTimeline.isNotEmpty()) {
                    items(currentReport.speakerTimeline) { item ->
                        DiarizationTimelineCard(item = item)
                    }
                } else if (currentReport.transcriptSegments.isNotEmpty()) {
                    items(currentReport.transcriptSegments) { segment ->
                        SegmentTimelineCard(segment = segment)
                    }
                } else if (!currentReport.fullTranscript.isNullOrBlank()) {
                    item {
                        Card(
                            shape = RoundedCornerShape(4.dp),
                            colors = CardDefaults.cardColors(containerColor = GovSurface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GovBorder),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("FULL TRANSCRIPT", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), color = GovBlue)
                                Text(
                                    text = currentReport.fullTranscript!!,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                } else {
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
                                text = "No spoken dialogue transcribed in this recording.",
                                color = TextMuted,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DiarizationTimelineCard(item: SpeakerTranscriptItem) {
    val startFormatted = formatTimestamp(item.start)
    val endFormatted = formatTimestamp(item.end)
    val isSpeaker1 = item.speaker.contains("1") || item.speaker.contains("0") || item.speakerLabel.contains("1")

    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(containerColor = GovSurface),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (isSpeaker1) GovBorder else GovBlue.copy(alpha = 0.4f)
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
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
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(if (isSpeaker1) GovBlue else Color(0xFFE65100))
                    )
                    Text(
                        text = item.speakerLabel.uppercase(),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        ),
                        color = if (isSpeaker1) GovBlue else Color(0xFFE65100)
                    )
                }

                Text(
                    text = "$startFormatted - $endFormatted",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Medium
                    ),
                    color = TextMuted
                )
            }

            Text(
                text = item.text,
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary
            )

            if (item.confidence != null && item.confidence > 0.0) {
                Text(
                    text = "Confidence: ${(item.confidence * 100).toInt()}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
            }
        }
    }
}

@Composable
private fun SegmentTimelineCard(segment: TranscriptSegment) {
    val timestampFormatted = formatTimestamp(segment.timestamp)

    Card(
        shape = RoundedCornerShape(4.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (segment.isSuspicious) RiskHighContainer.copy(alpha = 0.3f) else GovSurface
        ),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (segment.isSuspicious) RiskHighColor.copy(alpha = 0.4f) else GovBorder
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = segment.speaker.uppercase(),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.5.sp
                    ),
                    color = if (segment.isSuspicious) RiskHighColor else GovBlue
                )

                if (segment.timestamp > 0.0) {
                    Text(
                        text = timestampFormatted,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = TextMuted
                    )
                }
            }

            Text(
                text = segment.text,
                style = MaterialTheme.typography.bodyLarge,
                color = TextPrimary
            )
        }
    }
}

private fun formatTimestamp(seconds: Double): String {
    val totalSec = seconds.toInt()
    val mins = totalSec / 60
    val secs = totalSec % 60
    val millis = ((seconds - totalSec) * 100).toInt()
    return String.format("%02d:%02d.%02d", mins, secs, millis)
}
