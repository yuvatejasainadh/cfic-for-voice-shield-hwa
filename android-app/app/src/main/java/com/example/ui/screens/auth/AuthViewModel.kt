package com.example.ui.screens.auth

import android.app.Activity
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.repository.AuthRepository
import com.example.domain.model.UserProfile
import com.google.firebase.FirebaseException
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface AuthUiState {
    data object Idle : AuthUiState
    data object SendingOtp : AuthUiState
    data class OtpSent(
        val verificationId: String,
        val phoneNumber: String,
        val resendToken: PhoneAuthProvider.ForceResendingToken
    ) : AuthUiState
    data object Verifying : AuthUiState
    data class Success(val userProfile: UserProfile) : AuthUiState
    data class Error(val message: String) : AuthUiState
}

class AuthViewModel(
    private val authRepository: AuthRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow<AuthUiState>(
        if (authRepository.isLoggedIn()) {
            val profile = authRepository.getCurrentUser()
            if (profile != null) AuthUiState.Success(profile) else AuthUiState.Idle
        } else {
            AuthUiState.Idle
        }
    )
    val uiState: StateFlow<AuthUiState> = _uiState.asStateFlow()

    private val _phoneNumber = MutableStateFlow("")
    val phoneNumber: StateFlow<String> = _phoneNumber.asStateFlow()

    private val _countryCode = MutableStateFlow("+91")
    val countryCode: StateFlow<String> = _countryCode.asStateFlow()

    private val _otpCode = MutableStateFlow("")
    val otpCode: StateFlow<String> = _otpCode.asStateFlow()

    private val _resendCountdown = MutableStateFlow(60)
    val resendCountdown: StateFlow<Int> = _resendCountdown.asStateFlow()

    private val _canResend = MutableStateFlow(false)
    val canResend: StateFlow<Boolean> = _canResend.asStateFlow()

    private var countdownJob: Job? = null
    private var currentVerificationId: String? = null
    private var currentResendToken: PhoneAuthProvider.ForceResendingToken? = null

    fun updatePhoneNumber(number: String) {
        val cleanNumber = number.filter { it.isDigit() }.take(10)
        _phoneNumber.value = cleanNumber
    }

    fun updateCountryCode(code: String) {
        _countryCode.value = code
    }

    fun updateOtpCode(otp: String) {
        val cleanOtp = otp.filter { it.isDigit() }
        if (cleanOtp.length <= 6) {
            _otpCode.value = cleanOtp
            if (cleanOtp.length == 6 && _uiState.value is AuthUiState.OtpSent) {
                verifyOtp(cleanOtp)
            }
        }
    }

    fun getFullPhoneNumber(): String {
        return "${_countryCode.value}${_phoneNumber.value}"
    }

    fun sendOtp(activity: Activity) {
        val fullNumber = getFullPhoneNumber()
        if (_phoneNumber.value.length < 10) {
            _uiState.value = AuthUiState.Error("Please enter a valid 10-digit mobile number")
            return
        }

        _uiState.value = AuthUiState.SendingOtp
        _otpCode.value = ""

        authRepository.sendOtp(
            phoneNumber = fullNumber,
            activity = activity,
            callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    Log.d("AuthViewModel", "onVerificationCompleted automatically triggered")
                    signInWithCredential(credential)
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    Log.e("AuthViewModel", "onVerificationFailed: ${e.message}")
                    val msg = parseFirebaseErrorMessage(e.message)
                    _uiState.value = AuthUiState.Error(msg)
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    Log.d("AuthViewModel", "onCodeSent: verificationId=$verificationId")
                    currentVerificationId = verificationId
                    currentResendToken = token
                    _uiState.value = AuthUiState.OtpSent(
                        verificationId = verificationId,
                        phoneNumber = fullNumber,
                        resendToken = token
                    )
                    startResendCountdown()
                }
            }
        )
    }

    fun resendOtp(activity: Activity) {
        val token = currentResendToken ?: run {
            sendOtp(activity)
            return
        }
        val fullNumber = getFullPhoneNumber()
        _uiState.value = AuthUiState.SendingOtp

        authRepository.resendOtp(
            phoneNumber = fullNumber,
            activity = activity,
            token = token,
            callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    signInWithCredential(credential)
                }

                override fun onVerificationFailed(e: FirebaseException) {
                    val msg = parseFirebaseErrorMessage(e.message)
                    _uiState.value = AuthUiState.Error(msg)
                }

                override fun onCodeSent(
                    verificationId: String,
                    newToken: PhoneAuthProvider.ForceResendingToken
                ) {
                    currentVerificationId = verificationId
                    currentResendToken = newToken
                    _uiState.value = AuthUiState.OtpSent(
                        verificationId = verificationId,
                        phoneNumber = fullNumber,
                        resendToken = newToken
                    )
                    startResendCountdown()
                }
            }
        )
    }

    fun verifyOtp(code: String = _otpCode.value) {
        val verificationId = currentVerificationId ?: run {
            _uiState.value = AuthUiState.Error("Session expired. Please request a new OTP.")
            return
        }

        if (code.length != 6) {
            _uiState.value = AuthUiState.Error("Please enter a valid 6-digit verification code.")
            return
        }

        val credential = PhoneAuthProvider.getCredential(verificationId, code)
        signInWithCredential(credential)
    }

    private fun signInWithCredential(credential: PhoneAuthCredential) {
        _uiState.value = AuthUiState.Verifying
        viewModelScope.launch {
            val result = authRepository.signInWithCredential(credential)
            if (result.isSuccess) {
                val profile = result.getOrThrow()
                Log.d("AuthViewModel", "User authenticated successfully: ${profile.phoneNumber}")
                _uiState.value = AuthUiState.Success(profile)
            } else {
                val exception = result.exceptionOrNull()
                val errorMsg = parseFirebaseErrorMessage(exception?.message)
                _uiState.value = AuthUiState.Error(errorMsg)
            }
        }
    }

    private fun startResendCountdown() {
        countdownJob?.cancel()
        _canResend.value = false
        _resendCountdown.value = 60
        countdownJob = viewModelScope.launch {
            for (seconds in 59 downTo 0) {
                delay(1000L)
                _resendCountdown.value = seconds
            }
            _canResend.value = true
        }
    }

    fun clearError() {
        if (_uiState.value is AuthUiState.Error) {
            if (currentVerificationId != null) {
                _uiState.value = AuthUiState.OtpSent(
                    verificationId = currentVerificationId!!,
                    phoneNumber = getFullPhoneNumber(),
                    resendToken = currentResendToken!!
                )
            } else {
                _uiState.value = AuthUiState.Idle
            }
        }
    }

    fun resetState() {
        authRepository.logout()
        _uiState.value = AuthUiState.Idle
        _phoneNumber.value = ""
        _otpCode.value = ""
        _canResend.value = false
        currentVerificationId = null
        currentResendToken = null
        countdownJob?.cancel()
    }

    fun parseFirebaseErrorMessage(msg: String?): String {
        if (msg.isNullOrBlank()) return "Authentication failed. Please try again."
        return when {
            msg.contains("invalid-phone-number", ignoreCase = true) || msg.contains("invalid phone", ignoreCase = true) ->
                "Please enter a valid 10-digit mobile number."
            msg.contains("operation-not-allowed", ignoreCase = true) || msg.contains("provider is disabled", ignoreCase = true) || msg.contains("not allowed", ignoreCase = true) ->
                "Phone verification is temporarily disabled in Firebase. Enable Phone Auth in Firebase Console -> Auth -> Sign-in method."
            msg.contains("SMS unable to be sent", ignoreCase = true) || msg.contains("region enabled", ignoreCase = true) ->
                "SMS verification is unavailable for India (+91). Enable India in Firebase Console -> Auth -> Settings -> SMS Region Policy."
            msg.contains("quota-exceeded", ignoreCase = true) || msg.contains("quota exceeded", ignoreCase = true) ->
                "SMS quota exceeded. Please use a test phone number."
            msg.contains("invalid-verification-code", ignoreCase = true) || msg.contains("invalid verification", ignoreCase = true) ->
                "Incorrect verification code. Please check and try again."
            msg.contains("session-expired", ignoreCase = true) || msg.contains("expired", ignoreCase = true) ->
                "Your verification code has expired. Please request a new OTP."
            msg.contains("too-many-requests", ignoreCase = true) || msg.contains("too many attempts", ignoreCase = true) ->
                "Too many attempts. Please try again later."
            msg.contains("network", ignoreCase = true) || msg.contains("connection", ignoreCase = true) ->
                "Check your internet connection and try again."
            else -> msg
        }
    }
}
