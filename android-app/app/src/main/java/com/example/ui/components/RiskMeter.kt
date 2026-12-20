package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.model.RiskLevel
import com.example.ui.theme.GovBorder
import com.example.ui.theme.RiskCriticalColor
import com.example.ui.theme.RiskHighColor
import com.example.ui.theme.RiskLowColor
import com.example.ui.theme.RiskMediumColor
import com.example.ui.theme.TextMuted
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.getRiskColor
import com.example.ui.theme.getRiskContainerColor

@Composable
fun RiskMeter(
    score: Int,
    riskLevel: RiskLevel,
    modifier: Modifier = Modifier
) {
    val riskColor = getRiskColor(riskLevel)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("risk_meter"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column {
                Text(
                    text = "Risk Level",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Text(
                    text = riskLevel.label.uppercase(),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = riskColor
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = "Risk Score",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted
                )
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = score.toString(),
                        style = MaterialTheme.typography.displayMedium.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 36.sp,
                            letterSpacing = (-1).sp
                        ),
                        color = TextPrimary
                    )
                    Text(
                        text = " / 100",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                        color = TextMuted,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                }
            }
        }

        // Horizontal Risk Scale
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(12.dp)
                    .clip(RoundedCornerShape(4.dp)),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Box(modifier = Modifier.weight(1f).height(12.dp).background(if (score <= 25) riskColor else RiskLowColor.copy(alpha = 0.3f)))
                Box(modifier = Modifier.weight(1f).height(12.dp).background(if (score in 26..50) riskColor else RiskMediumColor.copy(alpha = 0.3f)))
                Box(modifier = Modifier.weight(1f).height(12.dp).background(if (score in 51..75) riskColor else RiskHighColor.copy(alpha = 0.3f)))
                Box(modifier = Modifier.weight(1f).height(12.dp).background(if (score > 75) riskColor else RiskCriticalColor.copy(alpha = 0.3f)))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("LOW", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextMuted)
                Text("MEDIUM", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextMuted)
                Text("HIGH", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextMuted)
                Text("CRITICAL", style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp), color = TextMuted)
            }
        }
        
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Assessment Confidence",
                style = MaterialTheme.typography.labelMedium,
                color = TextMuted
            )
            Text(
                text = "High",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = TextPrimary
            )
        }
    }
}

@Composable
fun RiskScoreBadge(
    riskLevel: RiskLevel,
    score: Int,
    modifier: Modifier = Modifier
) {
    val color = getRiskColor(riskLevel)
    val container = getRiskContainerColor(riskLevel)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(container)
            .border(1.dp, color.copy(alpha = 0.2f), RoundedCornerShape(4.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
            .testTag("risk_badge_${riskLevel.name.lowercase()}")
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = "${riskLevel.label} • $score/100",
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.5.sp
            ),
            color = color
        )
    }
}
