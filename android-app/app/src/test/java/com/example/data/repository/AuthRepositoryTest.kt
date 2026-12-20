package com.example.data.repository

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AuthRepositoryTest {

    private lateinit var repository: AuthRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        repository = AuthRepository(context)
    }

    @Test
    fun `verify formatE164 correctly formats 10 digit Indian phone number`() {
        val input = "9999999999"
        val expected = "+919999999999"
        val actual = repository.formatE164(input)
        assertEquals(expected, actual)
    }

    @Test
    fun `verify formatE164 handles 12 digit number with 91 prefix without doubling`() {
        val input = "919999999999"
        val expected = "+919999999999"
        val actual = repository.formatE164(input)
        assertEquals(expected, actual)
    }

    @Test
    fun `verify formatE164 preserves existing plus prefix`() {
        val input = "+919999999999"
        val actual = repository.formatE164(input)
        assertEquals("+919999999999", actual)
    }

    @Test
    fun `verify formatE164 strips spaces and hyphens`() {
        val input = "+91 99999-99999"
        val actual = repository.formatE164(input)
        assertEquals("+919999999999", actual)
    }

    @Test
    fun `verify formatE164 handles international US number`() {
        val input = "+12025550123"
        val actual = repository.formatE164(input)
        assertEquals("+12025550123", actual)
    }
}
