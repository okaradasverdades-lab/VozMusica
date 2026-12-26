package com.vozmusica.app.engine

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import java.io.File

enum class ProcessingMode {
    LOCAL_ONNX,
    CLOUD_BACKEND
}

data class DeviceCapabilityReport(
    val apiLevel: Int,
    val androidVersion: String,
    val primaryAbi: String,
    val cpuCores: Int,
    val totalRamMb: Long,
    val hasLocalOnnxModels: Boolean,
    val recommendedMode: ProcessingMode,
    val reason: String
)

/**
 * Avalia automaticamente o hardware do dispositivo (Android 5.0 API 21 até Android 16 API 36)
 * e decide entre inferência local (ONNX Runtime) ou processamento em nuvem (servidor GPU).
 */
object DeviceCapabilityEvaluator {

    private const val MIN_RAM_FOR_LOCAL_MB = 6144L
    private const val MIN_CORES_FOR_LOCAL = 6

    fun evaluate(context: Context): DeviceCapabilityReport {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        val totalRamMb = memInfo.totalMem / (1024L * 1024L)
        val cpuCores = Runtime.getRuntime().availableProcessors()
        val abi = Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown"
        val apiLevel = Build.VERSION.SDK_INT
        val is64BitArm = abi.contains("arm64")

        val modelsDir = File(context.filesDir, "models")
        val hasHubert = File(modelsDir, "hubert_base.onnx").exists()
        val hasRmvpe = File(modelsDir, "rmvpe.onnx").exists()
        val hasLocalModels = hasHubert && hasRmvpe

        val canRunLocal = is64BitArm &&
            apiLevel >= Build.VERSION_CODES.O_MR1 && // NNAPI (API 27+)
            totalRamMb >= MIN_RAM_FOR_LOCAL_MB &&
            cpuCores >= MIN_CORES_FOR_LOCAL &&
            hasLocalModels

        val reason = when {
            canRunLocal ->
                "Hardware compatível (${totalRamMb} MB RAM, $cpuCores núcleos, $abi) e modelos ONNX disponíveis."
            !hasLocalModels ->
                "Modelos neurais ONNX não instalados no aparelho — usando nuvem GPU para máxima qualidade."
            !is64BitArm ->
                "Arquitetura $abi sem aceleração 64-bit — processamento enviado automaticamente à nuvem."
            totalRamMb < MIN_RAM_FOR_LOCAL_MB ->
                "RAM disponível (${totalRamMb} MB) abaixo do ideal (6 GB) — processamento em nuvem recomendado."
            else ->
                "Android ${Build.VERSION.RELEASE} (API $apiLevel) — nuvem GPU selecionada para fidelidade máxima."
        }

        return DeviceCapabilityReport(
            apiLevel = apiLevel,
            androidVersion = Build.VERSION.RELEASE ?: "?",
            primaryAbi = abi,
            cpuCores = cpuCores,
            totalRamMb = totalRamMb,
            hasLocalOnnxModels = hasLocalModels,
            recommendedMode = if (canRunLocal) ProcessingMode.LOCAL_ONNX else ProcessingMode.CLOUD_BACKEND,
            reason = reason
        )
    }
}
