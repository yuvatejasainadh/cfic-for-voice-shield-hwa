package com.example.data.remote

import com.example.domain.model.UserProfile
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class AuthLoginRequest(
    @field:Json(name = "id_token") val idToken: String
)

@JsonClass(generateAdapter = true)
data class UserProfileResponse(
    @field:Json(name = "uid") val uid: String,
    @field:Json(name = "phone_number") val phoneNumber: String,
    @field:Json(name = "display_name") val displayName: String? = null,
    @field:Json(name = "email") val email: String? = null,
    @field:Json(name = "profile_image") val profileImage: String? = null,
    @field:Json(name = "created_at") val createdAt: Long? = null,
    @field:Json(name = "last_login_at") val lastLoginAt: Long? = null,
    @field:Json(name = "account_status") val accountStatus: String? = "ACTIVE",
    @field:Json(name = "is_phone_verified") val isPhoneVerified: Boolean = true
) {
    fun toDomain(): UserProfile {
        return UserProfile(
            uid = uid,
            phoneNumber = phoneNumber,
            displayName = displayName,
            email = email,
            profileImage = profileImage,
            createdAt = createdAt ?: System.currentTimeMillis(),
            lastLoginAt = lastLoginAt ?: System.currentTimeMillis(),
            accountStatus = accountStatus ?: "ACTIVE",
            isPhoneVerified = isPhoneVerified
        )
    }
}

@JsonClass(generateAdapter = true)
data class AuthLoginResponse(
    @field:Json(name = "success") val success: Boolean = true,
    @field:Json(name = "message") val message: String? = null,
    @field:Json(name = "user") val user: UserProfileResponse? = null
)
