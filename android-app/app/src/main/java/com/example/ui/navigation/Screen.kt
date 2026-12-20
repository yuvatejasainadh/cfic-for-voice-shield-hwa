package com.example.ui.navigation

sealed class Screen(val route: String) {
    // Authentication Routes
    data object WelcomeAuth : Screen("welcome_auth")
    data object OtpVerification : Screen("otp_verification")

    data object Home : Screen("home")
    data object LiveAnalysis : Screen("live_analysis")
    data object Setup : Screen("setup")
    data object History : Screen("history")
    data object Settings : Screen("settings")
    data object Privacy : Screen("privacy")
    data object About : Screen("about")
    data object Diagnostics : Screen("diagnostics")

    // Safety & Incident Feature Routes
    data object CybercrimeReport : Screen("cybercrime_report") {
        fun createRoute(sessionId: String? = null) = if (sessionId != null) "cybercrime_report?sessionId=$sessionId" else "cybercrime_report"
    }
    data object IdentityVerification : Screen("identity_verification") {
        fun createRoute(phoneNumber: String? = null) = if (phoneNumber != null) "identity_verification?phone=$phoneNumber" else "identity_verification"
    }
    data object EvidencePack : Screen("evidence_pack/{reportId}") {
        fun createRoute(reportId: String) = "evidence_pack/$reportId"
    }
    data object SafetyGuidance : Screen("safety_guidance")

    data object Report : Screen("report/{reportId}") {
        fun createRoute(reportId: String) = "report/$reportId"
    }
    data object Transcript : Screen("transcript/{reportId}") {
        fun createRoute(reportId: String) = "transcript/$reportId"
    }
    data object Verification : Screen("verification/{reportId}") {
        fun createRoute(reportId: String) = "verification/$reportId"
    }
}
