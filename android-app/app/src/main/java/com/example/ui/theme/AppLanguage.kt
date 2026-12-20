package com.example.ui.theme

enum class AppLanguage(val code: String, val displayName: String, val flag: String) {
    ENGLISH("en", "English", "🇬🇧"),
    TELUGU("te", "తెలుగు", "🇮🇳"),
    HINDI("hi", "हिंदी", "🇮🇳");

    companion object {
        fun fromCode(code: String?): AppLanguage {
            if (code.isNullOrBlank()) return ENGLISH
            return entries.find { it.code.equals(code, ignoreCase = true) } ?: ENGLISH
        }
    }
}

object AppStrings {
    fun get(key: String, lang: AppLanguage): String {
        return when (lang) {
            AppLanguage.TELUGU -> teluguStrings[key] ?: englishStrings[key] ?: key
            AppLanguage.HINDI -> hindiStrings[key] ?: englishStrings[key] ?: key
            AppLanguage.ENGLISH -> englishStrings[key] ?: key
        }
    }

    private val englishStrings = mapOf(
        "app_title" to "VoiceShield",
        "app_subtitle" to "AI-Powered Voice Security",
        "nav_shield" to "Shield",
        "nav_history" to "History",
        "nav_settings" to "Settings",
        "active_protection" to "ACTIVE CALL PROTECTION",
        "status_analyzing" to "Current Status: ANALYZING...",
        "detector_ready" to "PRODUCTION DETECTOR READY",
        "detector_sub" to "FastAPI engine active (v2.0) • TLS Verified",
        "auto_analyze" to "Auto Analyze Calls",
        "auto_analyze_sub" to "Automatically analyze supported system call recordings after your calls end.",
        "test_tts_title" to "TEST VOICE ALERTS & TTS SPEAKOUT",
        "test_tts_sub" to "Tap a button to trigger a simulated deepfake alert and verify spoken voice warnings in your language:",
        "history_title" to "Call History",
        "no_history" to "No Call Analysis Records Found",
        "delete_record" to "Delete Record",
        "delete_record_confirm" to "Are you sure you want to delete this call record?",
        "clear_all" to "Clear All History",
        "language_setting" to "App Language",
        "language_setting_sub" to "Choose preferred display language for VoiceShield UI"
    )

    private val teluguStrings = mapOf(
        "app_title" to "వాయిస్ షీల్డ్",
        "app_subtitle" to "AI వాయిస్ భద్రత",
        "nav_shield" to "రక్షణ",
        "nav_history" to "చరిత్ర",
        "nav_settings" to "సెట్టింగ్‌లు",
        "active_protection" to "లైవ్ కాల్ రక్షణ",
        "status_analyzing" to "ప్రస్తుత స్థితి: విశ్లేషిస్తోంది...",
        "detector_ready" to "డిటెక్టర్ సిద్ధంగా ఉంది",
        "detector_sub" to "FastAPI ఇంజిన్ క్రియాశీలంగా ఉంది (v2.0)",
        "auto_analyze" to "స్వయంచాలక కాల్ విశ్లేషణ",
        "auto_analyze_sub" to "కాల్ ముగిసిన తర్వాత ఆటోమేటిక్‌గా విశ్లేషించండి.",
        "test_tts_title" to "వాయిస్ హెచ్చరికల పరీక్ష (TTS)",
        "test_tts_sub" to "మీ భాషలో వాయిస్ హెచ్చరికను వినడానికి బటన్‌ను నొక్కండి:",
        "history_title" to "కాల్ చరిత్ర",
        "no_history" to "కాల్ రికార్డులు ఏవీ కనుగొనబడలేదు",
        "delete_record" to "రికార్డును తొలగించండి",
        "delete_record_confirm" to "మీరు ఖచ్చితంగా ఈ కాల్ రికార్డును తొలగించాలనుకుంటున్నారా?",
        "clear_all" to "మొత్తం చరిత్రను తొలగించండి",
        "language_setting" to "యాప్ భాష",
        "language_setting_sub" to "VoiceShield కోసం మీ ప్రాధాన్యత భాషను ఎంచుకోండి"
    )

    private val hindiStrings = mapOf(
        "app_title" to "वॉइस शील्ड",
        "app_subtitle" to "एआई वॉइस सुरक्षा",
        "nav_shield" to "सुरक्षा",
        "nav_history" to "इतिहास",
        "nav_settings" to "सेटिंग्स",
        "active_protection" to "लाइव कॉल सुरक्षा",
        "status_analyzing" to "वर्तमान स्थिति: विश्लेषण जारी है...",
        "detector_ready" to "डिटेक्टर तैयार है",
        "detector_sub" to "FastAPI इंजन सक्रिय है (v2.0)",
        "auto_analyze" to "स्वचालित कॉल विश्लेषण",
        "auto_analyze_sub" to "कॉल समाप्त होने के बाद स्वचालित रूप से विश्लेषण करें।",
        "test_tts_title" to "वॉइस अलर्ट और टीटीएस परीक्षण",
        "test_tts_sub" to "अपनी भाषा में वॉइस चेतावनी सुनने के लिए बटन दबाएं:",
        "history_title" to "कॉल इतिहास",
        "no_history" to "कोई कॉल रिकॉर्ड नहीं मिला",
        "delete_record" to "रिकॉर्ड हटाएं",
        "delete_record_confirm" to "क्या आप वाकई इस कॉल रिकॉर्ड को हटाना चाहते हैं?",
        "clear_all" to "सभी इतिहास हटाएं",
        "language_setting" to "ऐप भाषा",
        "language_setting_sub" to "VoiceShield के लिए अपनी पसंदीदा भाषा चुनें"
    )
}
