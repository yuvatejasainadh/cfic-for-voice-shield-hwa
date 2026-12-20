package com.example.data.repository

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.data.remote.AuthLoginRequest
import com.example.data.remote.VoiceDetectionApi
import com.example.domain.model.UserProfile
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

sealed interface AuthState {
    data object Unauthenticated : AuthState
    data object SendingOtp : AuthState
    data class CodeSent(val verificationId: String, val resendToken: PhoneAuthProvider.ForceResendingToken) : AuthState
    data object Verifying : AuthState
    data class Authenticated(val profile: UserProfile) : AuthState
    data class Error(val message: String) : AuthState
}

class AuthRepository(
    private val context: Context,
    private val apiProvider: (suspend () -> VoiceDetectionApi)? = null
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("voiceshield_auth_prefs", Context.MODE_PRIVATE)

    private val firebaseAuth: FirebaseAuth? by lazy {
        try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            FirebaseAuth.getInstance()
        } catch (e: Exception) {
            Log.e(TAG, "Firebase Auth init failed: ${e.message}", e)
            null
        }
    }

    private val _userProfile = MutableStateFlow<UserProfile?>(loadSavedProfile())
    val userProfile: StateFlow<UserProfile?> = _userProfile.asStateFlow()

    private val _authState = MutableStateFlow<AuthState>(
        if (loadSavedProfile() != null) {
            AuthState.Authenticated(loadSavedProfile()!!)
        } else {
            AuthState.Unauthenticated
        }
    )
    val authState: StateFlow<AuthState> = _authState.asStateFlow()

    init {
        // Sync with Firebase Auth state
        try {
            firebaseAuth?.addAuthStateListener { auth ->
                val fbUser = auth.currentUser
                if (fbUser != null && _userProfile.value == null) {
                    val profile = UserProfile(
                        uid = fbUser.uid,
                        phoneNumber = fbUser.phoneNumber ?: "",
                        displayName = fbUser.displayName,
                        email = fbUser.email,
                        isPhoneVerified = true
                    )
                    saveUserProfile(profile)
                    _userProfile.value = profile
                    _authState.value = AuthState.Authenticated(profile)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not attach Firebase AuthStateListener: ${e.message}")
        }
    }

    fun isLoggedIn(): Boolean {
        val saved = loadSavedProfile()
        val currentFbUser = try { firebaseAuth?.currentUser } catch (_: Exception) { null }
        return saved != null || currentFbUser != null
    }

    fun getCurrentUser(): UserProfile? {
        return _userProfile.value ?: loadSavedProfile()
    }

    fun sendOtp(
        phoneNumber: String,
        activity: Activity,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ) {
        val formattedNumber = formatE164(phoneNumber)
        Log.d(TAG, "[AUTH] Requesting OTP for $formattedNumber")
        _authState.value = AuthState.SendingOtp

        val auth = firebaseAuth
        if (auth == null) {
            val errorMsg = "Firebase Authentication unavailable on this device."
            Log.e(TAG, errorMsg)
            _authState.value = AuthState.Error(errorMsg)
            callbacks.onVerificationFailed(com.google.firebase.FirebaseException(errorMsg))
            return
        }

        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(formattedNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setCallbacks(object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                override fun onVerificationCompleted(credential: PhoneAuthCredential) {
                    Log.d(TAG, "[AUTH] Verification completed automatically")
                    callbacks.onVerificationCompleted(credential)
                }

                override fun onVerificationFailed(e: com.google.firebase.FirebaseException) {
                    Log.e(TAG, "[AUTH] OTP send failed: ${e.message}", e)
                    _authState.value = AuthState.Error(e.message ?: "Verification failed")
                    callbacks.onVerificationFailed(e)
                }

                override fun onCodeSent(
                    verificationId: String,
                    token: PhoneAuthProvider.ForceResendingToken
                ) {
                    Log.d(TAG, "[AUTH] OTP code sent. verificationId=$verificationId")
                    _authState.value = AuthState.CodeSent(verificationId, token)
                    callbacks.onCodeSent(verificationId, token)
                }
            })
            .build()

        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    fun resendOtp(
        phoneNumber: String,
        activity: Activity,
        token: PhoneAuthProvider.ForceResendingToken,
        callbacks: PhoneAuthProvider.OnVerificationStateChangedCallbacks
    ) {
        val formattedNumber = formatE164(phoneNumber)
        Log.d(TAG, "[AUTH] Resending OTP for $formattedNumber")
        _authState.value = AuthState.SendingOtp

        val auth = firebaseAuth ?: return

        val options = PhoneAuthOptions.newBuilder(auth)
            .setPhoneNumber(formattedNumber)
            .setTimeout(60L, TimeUnit.SECONDS)
            .setActivity(activity)
            .setForceResendingToken(token)
            .setCallbacks(callbacks)
            .build()

        PhoneAuthProvider.verifyPhoneNumber(options)
    }

    suspend fun signInWithCredential(credential: PhoneAuthCredential): Result<UserProfile> {
        _authState.value = AuthState.Verifying
        val auth = firebaseAuth
            ?: return Result.failure(IllegalStateException("Firebase Auth unavailable"))

        return try {
            val authResult = auth.signInWithCredential(credential).await()
            val fbUser = authResult.user
                ?: return Result.failure(IllegalStateException("Firebase user is null after sign in"))

            Log.d(TAG, "[AUTH] Firebase Phone Auth success. UID=${fbUser.uid}, Phone=${fbUser.phoneNumber}")

            // Get ID token to verify with CloudForge backend
            val idTokenResult = fbUser.getIdToken(true).await()
            val idToken = idTokenResult.token

            val profile = UserProfile(
                uid = fbUser.uid,
                phoneNumber = fbUser.phoneNumber ?: "",
                displayName = fbUser.displayName,
                email = fbUser.email,
                createdAt = System.currentTimeMillis(),
                lastLoginAt = System.currentTimeMillis(),
                accountStatus = "ACTIVE",
                isPhoneVerified = true
            )

            // Verify ID Token with CloudForge backend if available
            if (!idToken.isNullOrEmpty() && apiProvider != null) {
                try {
                    val backendProfile = verifyIdTokenWithBackend(idToken)
                    if (backendProfile.isSuccess) {
                        Log.d(TAG, "[AUTH] CloudForge token verification successful")
                    }
                } catch (e: Exception) {
                    Log.w(TAG, "[AUTH] Backend token verification failed, using local Firebase profile: ${e.message}")
                }
            }

            saveUserProfile(profile)
            saveIdToken(idToken)

            _userProfile.value = profile
            _authState.value = AuthState.Authenticated(profile)
            Result.success(profile)
        } catch (e: Exception) {
            Log.e(TAG, "[AUTH] Sign in with credential failed: ${e.message}", e)
            val errorMsg = e.message ?: "Authentication failed"
            _authState.value = AuthState.Error(errorMsg)
            Result.failure(e)
        }
    }

    private suspend fun verifyIdTokenWithBackend(idToken: String): Result<UserProfile> {
        val provider = apiProvider ?: return Result.failure(IllegalStateException("API provider null"))
        return try {
            val api = provider()
            val bearer = "Bearer $idToken"
            val response = api.loginWithToken(bearer, AuthLoginRequest(idToken = idToken))
            if (response.isSuccessful && response.body() != null) {
                val authBody = response.body()!!
                val user = authBody.user?.toDomain()
                if (user != null) {
                    Result.success(user)
                } else {
                    Result.success(loadSavedProfile()!!)
                }
            } else {
                Result.failure(Exception("Backend token verification status=${response.code()}"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun getIdTokenSync(): String? {
        return prefs.getString(KEY_ID_TOKEN, null)
    }

    fun logout() {
        Log.d(TAG, "[AUTH] Logging out user")
        try {
            firebaseAuth?.signOut()
        } catch (e: Exception) {
            Log.w(TAG, "Firebase signOut exception: ${e.message}")
        }
        clearAuthPrefs()
        _userProfile.value = null
        _authState.value = AuthState.Unauthenticated
    }

    private fun saveUserProfile(profile: UserProfile) {
        prefs.edit()
            .putString(KEY_UID, profile.uid)
            .putString(KEY_PHONE, profile.phoneNumber)
            .putString(KEY_DISPLAY_NAME, profile.displayName)
            .putString(KEY_EMAIL, profile.email)
            .putLong(KEY_CREATED_AT, profile.createdAt)
            .putLong(KEY_LAST_LOGIN_AT, profile.lastLoginAt)
            .putString(KEY_ACCOUNT_STATUS, profile.accountStatus)
            .putBoolean(KEY_IS_VERIFIED, profile.isPhoneVerified)
            .apply()
    }

    private fun saveIdToken(token: String?) {
        if (token != null) {
            prefs.edit().putString(KEY_ID_TOKEN, token).apply()
        } else {
            prefs.edit().remove(KEY_ID_TOKEN).apply()
        }
    }

    private fun loadSavedProfile(): UserProfile? {
        val uid = prefs.getString(KEY_UID, null) ?: return null
        val phone = prefs.getString(KEY_PHONE, "") ?: ""
        return UserProfile(
            uid = uid,
            phoneNumber = phone,
            displayName = prefs.getString(KEY_DISPLAY_NAME, null),
            email = prefs.getString(KEY_EMAIL, null),
            createdAt = prefs.getLong(KEY_CREATED_AT, System.currentTimeMillis()),
            lastLoginAt = prefs.getLong(KEY_LAST_LOGIN_AT, System.currentTimeMillis()),
            accountStatus = prefs.getString(KEY_ACCOUNT_STATUS, "ACTIVE") ?: "ACTIVE",
            isPhoneVerified = prefs.getBoolean(KEY_IS_VERIFIED, true)
        )
    }

    private fun clearAuthPrefs() {
        prefs.edit().clear().apply()
    }

    fun formatE164(phone: String): String {
        val clean = phone.replace(Regex("[^0-9+]"), "")
        return when {
            clean.startsWith("+") -> clean
            clean.length == 10 -> "+91$clean"
            clean.length == 12 && clean.startsWith("91") -> "+$clean"
            else -> "+$clean"
        }
    }

    companion object {
        private const val TAG = "VoiceShieldAuth"
        private const val KEY_UID = "auth_uid"
        private const val KEY_PHONE = "auth_phone"
        private const val KEY_DISPLAY_NAME = "auth_display_name"
        private const val KEY_EMAIL = "auth_email"
        private const val KEY_CREATED_AT = "auth_created_at"
        private const val KEY_LAST_LOGIN_AT = "auth_last_login_at"
        private const val KEY_ACCOUNT_STATUS = "auth_account_status"
        private const val KEY_IS_VERIFIED = "auth_is_verified"
        private const val KEY_ID_TOKEN = "auth_id_token"
    }
}
