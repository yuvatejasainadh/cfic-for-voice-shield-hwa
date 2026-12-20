package com.example.data.remote

import okhttp3.MultipartBody
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

interface VoiceDetectionApi {

    @Multipart
    @POST("api/v2/analyze")
    suspend fun analyzeAudio(
        @Part audio: MultipartBody.Part,
        @Query("language") language: String? = null,
        @Query("include_voice_analysis") includeVoiceAnalysis: Boolean = true
    ): Response<CombinedAnalysisResponse>

    @GET("health")
    suspend fun healthDirect(): Response<HealthResponse>

    @GET("api/v2/health")
    suspend fun health(): Response<HealthResponse>

    @GET("api/v2/ready")
    suspend fun ready(): Response<ReadyResponse>

    @GET("api/v2/history")
    suspend fun getHistory(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 10
    ): Response<HistoryResponse>

    @GET("api/v2/reports")
    suspend fun getCallReports(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 10,
        @Query("status") status: String? = null
    ): Response<CallReportsResponse>

    @GET("api/v2/reports/{callSessionId}")
    suspend fun getCallReport(
        @Path("callSessionId") callSessionId: String
    ): Response<CallReportSchema>

    @GET("api/v2/analysis/{analysisId}")
    suspend fun getAnalysis(
        @Path("analysisId") analysisId: String
    ): Response<AnalysisResponse>

    @Multipart
    @POST("api/v2/transcription")
    suspend fun transcribe(
        @Part audio: MultipartBody.Part,
        @Query("language") language: String? = null,
        @Query("include_segments") includeSegments: Boolean = false
    ): Response<TranscriptionResponse>

    @POST("api/v2/device/compatibility")
    suspend fun checkDeviceCompatibility(
        @retrofit2.http.Body request: DeviceCompatibilityRequest
    ): Response<DeviceCompatibilityResponse>

    @POST("api/v2/auth/login")
    suspend fun loginWithToken(
        @retrofit2.http.Header("Authorization") bearerToken: String,
        @retrofit2.http.Body request: AuthLoginRequest? = null
    ): Response<AuthLoginResponse>

    @GET("api/v2/auth/me")
    suspend fun getProfile(
        @retrofit2.http.Header("Authorization") bearerToken: String
    ): Response<UserProfileResponse>

    // Device Compatibility Assessment API (v1)

    @GET("api/v1/device-compatibility/requirements")
    suspend fun getDeviceRequirements(): Response<DeviceRequirementsResponse>

    @GET("api/v1/device-compatibility/rules")
    suspend fun getOemRules(): Response<OemRulesResponse>

    @POST("api/v1/device-compatibility/check")
    suspend fun submitDeviceAssessment(
        @retrofit2.http.Header("Authorization") bearerToken: String?,
        @retrofit2.http.Body request: DeviceAssessmentSubmissionRequest
    ): Response<DeviceCompatibilityAssessmentResponse>

    @GET("api/v1/device-compatibility/history")
    suspend fun getAssessmentHistory(
        @retrofit2.http.Header("Authorization") bearerToken: String?
    ): Response<AssessmentHistoryResponse>
}
