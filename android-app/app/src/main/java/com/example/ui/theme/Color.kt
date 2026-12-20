package com.example.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.domain.model.RiskLevel

// Government-Grade Institutional Palette
val GovNavy = Color(0xFF0F2537)
val GovBlue = Color(0xFF1A365D)
val GovBlueDark = Color(0xFF0D1C2F)
val GovBlueLight = Color(0xFF2B5292)

val GovBgLight = Color(0xFFF8FAFC)
val GovSurface = Color(0xFFFFFFFF)
val GovBorder = Color(0xFFE2E8F0)
val GovBorderStrong = Color(0xFFCBD5E1)

val TextPrimary = Color(0xFF0F172A)
val TextSecondary = Color(0xFF334155)
val TextMuted = Color(0xFF64748B)

// Risk Colors (Restrained, clear meaning)
val RiskLowColor = Color(0xFF059669) // Emerald 600
val RiskLowContainer = Color(0xFFD1FAE5) // Emerald 100
val RiskMediumColor = Color(0xFFD97706) // Amber 600
val RiskMediumContainer = Color(0xFFFEF3C7) // Amber 100
val RiskHighColor = Color(0xFFDC2626) // Red 600
val RiskHighContainer = Color(0xFFFEE2E2) // Red 100
val RiskCriticalColor = Color(0xFF991B1B) // Red 800
val RiskCriticalContainer = Color(0xFFFECACA) // Red 200

fun getRiskColor(level: RiskLevel): Color {
    return when (level) {
        RiskLevel.LOW -> RiskLowColor
        RiskLevel.MEDIUM -> RiskMediumColor
        RiskLevel.HIGH -> RiskHighColor
        RiskLevel.CRITICAL -> RiskCriticalColor
    }
}

fun getRiskContainerColor(level: RiskLevel): Color {
    return when (level) {
        RiskLevel.LOW -> RiskLowContainer
        RiskLevel.MEDIUM -> RiskMediumContainer
        RiskLevel.HIGH -> RiskHighContainer
        RiskLevel.CRITICAL -> RiskCriticalContainer
    }
}

