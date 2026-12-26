package com.vozmusica.app.data.model

import com.google.gson.annotations.SerializedName

data class HealthResponse(
    val status: String,
    val service: String,
    val version: String
)

data class EngineCapabilities(
    @SerializedName("api_version") val apiVersion: String,
    val device: String,
    @SerializedName("gpu_available") val gpuAvailable: Boolean,
    @SerializedName("gpu_name") val gpuName: String?,
    @SerializedName("ffmpeg_available") val ffmpegAvailable: Boolean,
    @SerializedName("separator_available") val separatorAvailable: Boolean,
    @SerializedName("separator_engines") val separatorEngines: List<String>,
    @SerializedName("f0_engines") val f0Engines: List<String>,
    @SerializedName("conversion_engines") val conversionEngines: List<String>,
    @SerializedName("hubert_ready") val hubertReady: Boolean,
    @SerializedName("rmvpe_ready") val rmvpeReady: Boolean,
    @SerializedName("faiss_available") val faissAvailable: Boolean,
    @SerializedName("rvc_ready") val rvcReady: Boolean,
    @SerializedName("missing_components") val missingComponents: List<String>,
    @SerializedName("ready_for_full_conversion") val readyForFullConversion: Boolean,
    @SerializedName("setup_command") val setupCommand: String
)

data class CreateVoiceRequest(
    val name: String
)

data class VoiceSampleInfo(
    @SerializedName("sample_id") val sampleId: String,
    val filename: String,
    @SerializedName("duration_sec") val durationSec: Double,
    @SerializedName("sample_rate") val sampleRate: Int,
    val channels: Int,
    @SerializedName("rms_dbfs") val rmsDbfs: Double,
    @SerializedName("peak_dbfs") val peakDbfs: Double,
    @SerializedName("clipping_ratio") val clippingRatio: Double,
    @SerializedName("snr_db") val snrDb: Double,
    @SerializedName("quality_ok") val qualityOk: Boolean,
    val warnings: List<String> = emptyList()
)

data class VoiceProfile(
    @SerializedName("voice_id") val voiceId: String,
    val name: String,
    val status: String,
    @SerializedName("total_duration_sec") val totalDurationSec: Double,
    @SerializedName("sample_count") val sampleCount: Int,
    val samples: List<VoiceSampleInfo> = emptyList(),
    @SerializedName("has_rvc_model") val hasRvcModel: Boolean,
    @SerializedName("has_faiss_index") val hasFaissIndex: Boolean,
    @SerializedName("recommended_pitch_shift") val recommendedPitchShift: Int = 0,
    @SerializedName("error_message") val errorMessage: String? = null
)

data class ConversionOptions(
    @SerializedName("pitch_shift") val pitchShift: Int = 0,
    @SerializedName("index_rate") val indexRate: Double = 0.75,
    @SerializedName("filter_radius") val filterRadius: Int = 3,
    @SerializedName("rms_mix_rate") val rmsMixRate: Double = 0.25,
    @SerializedName("protect_voiceless") val protectVoiceless: Double = 0.33,
    @SerializedName("f0_method") val f0Method: String = "rmvpe",
    @SerializedName("separator_model") val separatorModel: String = "htdemucs_ft",
    @SerializedName("export_formats") val exportFormats: List<String> = listOf("mp3_320", "wav_24", "wav_16"),
    @SerializedName("vocal_gain_db") val vocalGainDb: Double = 0.0,
    @SerializedName("preserve_reverb") val preserveReverb: Boolean = true
)

data class JobArtifacts(
    @SerializedName("original_wav") val originalWav: String? = null,
    @SerializedName("vocals_original_wav") val vocalsOriginalWav: String? = null,
    @SerializedName("instrumental_wav") val instrumentalWav: String? = null,
    @SerializedName("vocals_converted_wav") val vocalsConvertedWav: String? = null,
    @SerializedName("mixed_wav_24") val mixedWav24: String? = null,
    @SerializedName("mixed_wav_16") val mixedWav16: String? = null,
    @SerializedName("mixed_mp3_320") val mixedMp3320: String? = null,
    @SerializedName("f0_contour_json") val f0ContourJson: String? = null
)

data class ConversionJob(
    @SerializedName("job_id") val jobId: String,
    @SerializedName("voice_id") val voiceId: String,
    @SerializedName("original_filename") val originalFilename: String,
    @SerializedName("duration_sec") val durationSec: Double,
    @SerializedName("sample_rate") val sampleRate: Int,
    val status: String,
    val progress: Float,
    @SerializedName("stage_message") val stageMessage: String,
    @SerializedName("engine_used") val engineUsed: String? = null,
    val artifacts: JobArtifacts = JobArtifacts(),
    val metrics: Map<String, Double> = emptyMap(),
    @SerializedName("error_code") val errorCode: String? = null,
    @SerializedName("error_message") val errorMessage: String? = null
)
