package com.vozmusica.app.data.remote

import com.vozmusica.app.data.model.ConversionJob
import com.vozmusica.app.data.model.CreateVoiceRequest
import com.vozmusica.app.data.model.EngineCapabilities
import com.vozmusica.app.data.model.HealthResponse
import com.vozmusica.app.data.model.VoiceProfile
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Streaming

interface VozMusicaApi {
    @GET("api/v1/health")
    suspend fun health(): HealthResponse

    @GET("api/v1/capabilities")
    suspend fun capabilities(): EngineCapabilities

    @GET("api/v1/voices")
    suspend fun listVoices(): List<VoiceProfile>

    @POST("api/v1/voices")
    suspend fun createVoice(@Body req: CreateVoiceRequest): VoiceProfile

    @Multipart
    @POST("api/v1/voices/{voiceId}/samples")
    suspend fun uploadVoiceSample(
        @Path("voiceId") voiceId: String,
        @Part file: MultipartBody.Part
    ): VoiceProfile

    @Multipart
    @POST("api/v1/voices/{voiceId}/model")
    suspend fun uploadVoiceModel(
        @Path("voiceId") voiceId: String,
        @Part modelFile: MultipartBody.Part,
        @Part indexFile: MultipartBody.Part? = null
    ): VoiceProfile

    @DELETE("api/v1/voices/{voiceId}")
    suspend fun deleteVoice(@Path("voiceId") voiceId: String): ResponseBody

    @GET("api/v1/jobs")
    suspend fun listJobs(): List<ConversionJob>

    @Multipart
    @POST("api/v1/jobs")
    suspend fun createJob(
        @Part("voice_id") voiceId: RequestBody,
        @Part("options_json") optionsJson: RequestBody,
        @Part songFile: MultipartBody.Part
    ): ConversionJob

    @GET("api/v1/jobs/{jobId}")
    suspend fun getJob(@Path("jobId") jobId: String): ConversionJob

    @POST("api/v1/jobs/{jobId}/cancel")
    suspend fun cancelJob(@Path("jobId") jobId: String): ConversionJob

    @Streaming
    @GET("api/v1/jobs/{jobId}/artifacts/{artifact}")
    suspend fun downloadArtifact(
        @Path("jobId") jobId: String,
        @Path("artifact") artifact: String
    ): ResponseBody
}
