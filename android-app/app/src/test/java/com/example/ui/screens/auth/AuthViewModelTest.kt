package com.example.ui.screens.auth

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.repository.AuthRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthViewModelTest {

    private lateinit var repository: AuthRepository
    private lateinit var viewModel: AuthViewModel

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        repository = AuthRepository(context)
        viewModel = AuthViewModel(repository)
    }

    @Test
    fun `verify updatePhoneNumber sanitizes digits and limits length`() {
        viewModel.updatePhoneNumber("999-999-9999123")
        assertEquals("9999999999", viewModel.phoneNumber.value)
    }

    @Test
    fun `verify getFullPhoneNumber produces correct E164 string`() {
        viewModel.updateCountryCode("+91")
        viewModel.updatePhoneNumber("9999999999")
        assertEquals("+919999999999", viewModel.getFullPhoneNumber())
    }

    @Test
    fun `verify parseFirebaseErrorMessage for provider disabled error`() {
        val rawError = "This operation is not allowed. This may be because the given sign-in provider is disabled for this Firebase project."
        val parsed = viewModel.parseFirebaseErrorMessage(rawError)
        assertTrue(parsed.contains("temporarily disabled"))
        assertTrue(parsed.contains("Firebase Console"))
    }

    @Test
    fun `verify parseFirebaseErrorMessage for SMS region policy error`() {
        val rawError = "SMS unable to be sent until this region enabled by the app developer."
        val parsed = viewModel.parseFirebaseErrorMessage(rawError)
        assertTrue(parsed.contains("unavailable for India (+91)"))
        assertTrue(parsed.contains("SMS Region Policy"))
    }

    @Test
    fun `verify parseFirebaseErrorMessage for invalid OTP code`() {
        val rawError = "The SMS verification code is invalid (invalid-verification-code)."
        val parsed = viewModel.parseFirebaseErrorMessage(rawError)
        assertEquals("Incorrect verification code. Please check and try again.", parsed)
    }

    @Test
    fun `verify parseFirebaseErrorMessage for expired OTP code`() {
        val rawError = "The SMS code has expired (session-expired)."
        val parsed = viewModel.parseFirebaseErrorMessage(rawError)
        assertEquals("Your verification code has expired. Please request a new OTP.", parsed)
    }

    @Test
    fun `verify parseFirebaseErrorMessage for quota exceeded`() {
        val rawError = "Exceeded quota for sending SMS (quota-exceeded)."
        val parsed = viewModel.parseFirebaseErrorMessage(rawError)
        assertEquals("SMS quota exceeded. Please use a test phone number.", parsed)
    }
}
