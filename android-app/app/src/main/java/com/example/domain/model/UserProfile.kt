package com.example.domain.model

data class UserProfile(
    val uid: String,
    val phoneNumber: String,
    val displayName: String? = null,
    val email: String? = null,
    val profileImage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val lastLoginAt: Long = System.currentTimeMillis(),
    val accountStatus: String = "ACTIVE",
    val isPhoneVerified: Boolean = true
)
