package com.example.data.remote

import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path

interface RealtimeApi {

    @POST("api/v2/realtime/sessions")
    suspend fun createSession(
        @Body request: RealtimeSessionRequest
    ): Response<RealtimeSessionResponse>

    @Multipart
    @POST("api/v2/realtime/sessions/{session_id}/chunks")
    suspend fun uploadChunk(
        @Path("session_id") sessionId: String,
        @Part audio: MultipartBody.Part,
        @Part("sequence_number") sequenceNumber: RequestBody,
        @Part("started_at") startedAt: RequestBody,
        @Part("ended_at") endedAt: RequestBody,
        @Part("duration_ms") durationMs: RequestBody,
        @Part("idempotency_key") idempotencyKey: RequestBody
    ): Response<RealtimeChunkResponse>

    @GET("api/v2/realtime/sessions/{session_id}")
    suspend fun getSessionStatus(
        @Path("session_id") sessionId: String
    ): Response<RealtimeSessionResponse>

    @POST("api/v2/realtime/sessions/{session_id}/complete")
    suspend fun completeSession(
        @Path("session_id") sessionId: String
    ): Response<RealtimeCompleteResponse>

    @Multipart
    @POST("api/v2/realtime/sessions/{session_id}/final-audio")
    suspend fun uploadFinalAudio(
        @Path("session_id") sessionId: String,
        @Part audio: MultipartBody.Part
    ): Response<CombinedAnalysisResponse>
}
