package com.example.services.audio

import android.content.Context
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import java.util.Locale

class VoiceShieldTtsManager private constructor(context: Context) : TextToSpeech.OnInitListener {

    companion object {
        private const val TAG = "VoiceShieldTts"

        @Volatile
        private var INSTANCE: VoiceShieldTtsManager? = null

        fun getInstance(context: Context): VoiceShieldTtsManager {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: VoiceShieldTtsManager(context.applicationContext).also { INSTANCE = it }
            }
        }
    }

    private var tts: TextToSpeech? = TextToSpeech(context.applicationContext, this)
    private var isInitialized = false
    private val availableLocales = mutableMapOf<String, Locale>()

    init {
        availableLocales["te"] = Locale("te", "IN")
        availableLocales["hi"] = Locale("hi", "IN")
        availableLocales["en"] = Locale("en", "IN")
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isInitialized = true
            Log.d(TAG, "[TTS] TextToSpeech initialized successfully")
            
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    Log.d(TAG, "[TTS] Started speaking utteranceId=$utteranceId")
                }

                override fun onDone(utteranceId: String?) {
                    Log.d(TAG, "[TTS] Finished speaking utteranceId=$utteranceId")
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    Log.e(TAG, "[TTS] Error speaking utteranceId=$utteranceId")
                }
            })
        } else {
            Log.e(TAG, "[TTS] Failed to initialize TextToSpeech status=$status")
            isInitialized = false
        }
    }

    fun isLanguageSupported(languageCode: String): Boolean {
        if (!isInitialized || tts == null) return false
        val locale = when (languageCode.lowercase()) {
            "te", "telugu" -> availableLocales["te"]
            "hi", "hindi" -> availableLocales["hi"]
            else -> availableLocales["en"]
        } ?: Locale.ENGLISH
        
        val result = tts?.isLanguageAvailable(locale)
        return result != TextToSpeech.LANG_MISSING_DATA && result != TextToSpeech.LANG_NOT_SUPPORTED
    }

    fun speakAlert(
        language: String = "auto",
        isDeepfake: Boolean = true,
        riskScore: Int = 80,
        customText: String? = null
    ) {
        if (!isInitialized || tts == null) {
            Log.w(TAG, "[TTS] Cannot speak: TTS not initialized yet")
            return
        }

        val targetLocale = resolveLocale(language)
        val langResult = tts?.setLanguage(targetLocale)

        if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
            Log.w(TAG, "[TTS] Preferred language $targetLocale not supported on this device. Falling back to English.")
            tts?.setLanguage(Locale.ENGLISH)
        }

        val textToSpeak = customText ?: getStandardAlertMessage(targetLocale.language, isDeepfake, riskScore)
        Log.d(TAG, "[TTS] Speaking alert in '${targetLocale.displayName}': '$textToSpeak'")

        val utteranceId = "VS_ALERT_${System.currentTimeMillis()}"

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val params = Bundle().apply {
                putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
            }
            tts?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, params, utteranceId)
        } else {
            @Suppress("DEPRECATION")
            val params = HashMap<String, String>().apply {
                put(TextToSpeech.Engine.KEY_PARAM_STREAM, "3") // STREAM_MUSIC
                put(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
            }
            @Suppress("DEPRECATION")
            tts?.speak(textToSpeak, TextToSpeech.QUEUE_FLUSH, params)
        }
    }

    private fun resolveLocale(languageInput: String): Locale {
        return when (languageInput.lowercase().trim()) {
            "te", "telugu" -> availableLocales["te"] ?: Locale("te", "IN")
            "hi", "hindi" -> availableLocales["hi"] ?: Locale("hi", "IN")
            "en", "english" -> availableLocales["en"] ?: Locale.ENGLISH
            else -> Locale("te", "IN").takeIf { isLanguageSupported("te") }
                ?: Locale("hi", "IN").takeIf { isLanguageSupported("hi") }
                ?: Locale.ENGLISH
        }
    }

    private fun getStandardAlertMessage(langCode: String, isDeepfake: Boolean, riskScore: Int): String {
        return when (langCode.lowercase()) {
            "te" -> if (isDeepfake) {
                "జాగ్రత్త! ఈ కాల్‌లో AI ద్వారా సృష్టించబడిన నకిలీ వాయిస్ కనుగొనబడింది."
            } else {
                "హెచ్చరిక! ఈ కాల్‌లో అనుమానాస్పద స్కామ్ సంకేతాలు కనుగొనబడ్డాయి. రిస్క్ స్కోర్ $riskScore percent."
            }
            "hi" -> if (isDeepfake) {
                "सावधान! इस कॉल में एआई द्वारा निर्मित नकली आवाज का पता चला है।"
            } else {
                "चेतावनी! इस कॉल में संदिग्ध धोखाधड़ी के संकेत मिले हैं। जोखिम स्कोर $riskScore percent."
            }
            else -> if (isDeepfake) {
                "Warning! High risk of synthetic AI voice cloning detected on this call."
            } else {
                "Caution! Suspicious call indicators detected. Risk score $riskScore percent."
            }
        }
    }

    fun stop() {
        try {
            if (tts?.isSpeaking == true) {
                tts?.stop()
            }
        } catch (e: Exception) {
            Log.e(TAG, "[TTS] Error stopping TTS: ${e.message}")
        }
    }

    fun shutdown() {
        try {
            tts?.stop()
            tts?.shutdown()
            tts = null
            isInitialized = false
            INSTANCE = null
            Log.d(TAG, "[TTS] TTS engine shut down")
        } catch (e: Exception) {
            Log.e(TAG, "[TTS] Error shutting down TTS: ${e.message}")
        }
    }
}
