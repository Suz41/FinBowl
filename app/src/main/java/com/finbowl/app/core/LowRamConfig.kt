package com.finbowl.app.core

import android.app.ActivityManager
import android.content.Context
import java.io.BufferedReader
import java.io.FileReader
import java.util.Locale

/**
 * Memory-tier classification and deterministic .NET 10 / FFmpeg tuning profiles
 * for keeping Jellyfin stable on 1-3 GB RAM Android devices without LMK kills.
 */
object LowRamConfig {

    private const val PREF_SETTINGS = "finbowl_settings"
    private const val KEY_RAM_PROFILE_MODE = "ram_profile_mode"

    enum class RamTier(val displayName: String) {
        ULTRA_LOW("Ultra-Low RAM"),
        LOW("Low RAM"),
        BALANCED("Balanced")
    }

    enum class RamProfileMode(val prefValue: String, val label: String) {
        AUTO("auto", "Auto (Recommended)"),
        ULTRA_LOW("ultra_low", "Ultra-Low (1-2 GB RAM)"),
        LOW("low", "Low RAM (3 GB RAM)"),
        BALANCED("balanced", "Balanced (4 GB+ RAM)");

        companion object {
            @JvmStatic
            fun fromPref(value: String?): RamProfileMode {
                if (value == null) return AUTO
                return entries.firstOrNull { it.prefValue.equals(value.trim(), ignoreCase = true) } ?: AUTO
            }
        }
    }

    data class LowRamTuning(
        val tier: RamTier,
        val mode: RamProfileMode,
        val totalRamMb: Long,
        val gcHeapHardLimitMb: Long,
        val gcHeapHardLimitHex: String,
        val gcHighMemPercentHex: String,
        val gcConserveMemory: Int,
        val threadPoolMinHex: String,
        val threadPoolMaxHex: String,
        val defaultStackSizeHex: String,
        val ffmpegThreads: Int,
        val enableTranscodeThrottling: Boolean,
        val transcodeThrottleDelaySec: Int,
        val segmentKeepSeconds: Int,
        val maxMuxingQueueSize: Int
    ) {
        val summaryLabel: String
            get() = "${tier.displayName} • ${gcHeapHardLimitMb} MB GC Cap"
    }

    @JvmStatic
    fun detectTier(totalRamMb: Long): RamTier {
        return when {
            totalRamMb <= 0L -> RamTier.LOW
            totalRamMb <= 2048L -> RamTier.ULTRA_LOW
            totalRamMb <= 3584L -> RamTier.LOW
            else -> RamTier.BALANCED
        }
    }

    @JvmStatic
    @JvmOverloads
    fun computeTuning(totalRamMb: Long, mode: RamProfileMode = RamProfileMode.AUTO): LowRamTuning {
        val effectiveTier = when (mode) {
            RamProfileMode.AUTO -> detectTier(totalRamMb)
            RamProfileMode.ULTRA_LOW -> RamTier.ULTRA_LOW
            RamProfileMode.LOW -> RamTier.LOW
            RamProfileMode.BALANCED -> RamTier.BALANCED
        }

        val heapMb: Long = when (effectiveTier) {
            RamTier.ULTRA_LOW -> {
                val raw = if (totalRamMb > 0L) (totalRamMb * 24L) / 100L else 320L
                raw.coerceIn(224L, 384L)
            }
            RamTier.LOW -> {
                val raw = if (totalRamMb > 0L) (totalRamMb * 28L) / 100L else 576L
                raw.coerceIn(384L, 704L)
            }
            RamTier.BALANCED -> {
                val raw = if (totalRamMb > 0L) (totalRamMb * 38L) / 100L else 1024L
                raw.coerceIn(768L, 1536L)
            }
        }

        val heapBytes = heapMb * 1024L * 1024L
        val heapHex = java.lang.Long.toHexString(heapBytes)

        return when (effectiveTier) {
            RamTier.ULTRA_LOW -> LowRamTuning(
                tier = effectiveTier,
                mode = mode,
                totalRamMb = totalRamMb,
                gcHeapHardLimitMb = heapMb,
                gcHeapHardLimitHex = heapHex,
                gcHighMemPercentHex = "32", // 0x32 = 50%
                gcConserveMemory = 9,
                threadPoolMinHex = "2",
                threadPoolMaxHex = "10",    // 0x10 = 16 worker threads
                defaultStackSizeHex = "100000", // 0x100000 = 1 MB per thread stack
                ffmpegThreads = 2,
                enableTranscodeThrottling = true,
                transcodeThrottleDelaySec = 60,
                segmentKeepSeconds = 180,
                maxMuxingQueueSize = 1024
            )
            RamTier.LOW -> LowRamTuning(
                tier = effectiveTier,
                mode = mode,
                totalRamMb = totalRamMb,
                gcHeapHardLimitMb = heapMb,
                gcHeapHardLimitHex = heapHex,
                gcHighMemPercentHex = "3c", // 0x3c = 60%
                gcConserveMemory = 6,
                threadPoolMinHex = "2",
                threadPoolMaxHex = "18",    // 0x18 = 24 worker threads
                defaultStackSizeHex = "100000", // 1 MB per thread stack
                ffmpegThreads = 2,
                enableTranscodeThrottling = true,
                transcodeThrottleDelaySec = 90,
                segmentKeepSeconds = 240,
                maxMuxingQueueSize = 1024
            )
            RamTier.BALANCED -> LowRamTuning(
                tier = effectiveTier,
                mode = mode,
                totalRamMb = totalRamMb,
                gcHeapHardLimitMb = heapMb,
                gcHeapHardLimitHex = heapHex,
                gcHighMemPercentHex = "4b", // 0x4b = 75%
                gcConserveMemory = 3,
                threadPoolMinHex = "4",
                threadPoolMaxHex = "20",    // 0x20 = 32 worker threads
                defaultStackSizeHex = "180000", // 1.5 MB per thread stack
                ffmpegThreads = -1,         // Auto
                enableTranscodeThrottling = true,
                transcodeThrottleDelaySec = 180,
                segmentKeepSeconds = 420,
                maxMuxingQueueSize = 2048
            )
        }
    }

    @JvmStatic
    fun applyDotnetEnvironment(env: MutableMap<String, String>, tuning: LowRamTuning) {
        env["DOTNET_gcServer"] = "0"
        env["DOTNET_gcConcurrent"] = "1"
        env["DOTNET_GCConserveMemory"] = tuning.gcConserveMemory.toString()
        env["DOTNET_GCHeapHardLimit"] = tuning.gcHeapHardLimitHex
        env["DOTNET_GCHighMemPercent"] = tuning.gcHighMemPercentHex
        env["DOTNET_DefaultStackSize"] = tuning.defaultStackSizeHex
        env["COMPlus_DefaultStackSize"] = tuning.defaultStackSizeHex
        env["DOTNET_ThreadPool_ForceMinWorkerThreads"] = tuning.threadPoolMinHex
        env["DOTNET_ThreadPool_ForceMaxWorkerThreads"] = tuning.threadPoolMaxHex
        env["DOTNET_EnableWriteXorExecute"] = "0"
        env["DOTNET_TieredCompilation"] = "1"
        env["DOTNET_TieredPGO"] = "0"
        env["DOTNET_ReadyToRun"] = "1"
    }

    @JvmStatic
    fun readTotalRamMb(context: Context?): Long {
        if (context != null) {
            try {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                if (am != null) {
                    val mi = ActivityManager.MemoryInfo()
                    am.getMemoryInfo(mi)
                    if (mi.totalMem > 0L) {
                        return mi.totalMem / (1024L * 1024L)
                    }
                }
            } catch (_: Throwable) {}
        }
        return readMemInfoTotalMb()
    }

    @JvmStatic
    fun readMemInfoTotalMb(): Long {
        try {
            BufferedReader(FileReader("/proc/meminfo")).use { br ->
                while (true) {
                    val line = br.readLine() ?: break
                    if (line.startsWith("MemTotal:")) {
                        val parts = line.trim().split(Regex("\\s+"))
                        if (parts.size >= 2) {
                            val kb = parts[1].toLongOrNull() ?: 0L
                            return kb / 1024L
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
        return 0L
    }

    @JvmStatic
    fun getConfiguredMode(context: Context?): RamProfileMode {
        if (context == null) return RamProfileMode.AUTO
        val prefs = context.getSharedPreferences(PREF_SETTINGS, Context.MODE_PRIVATE)
        return RamProfileMode.fromPref(prefs.getString(KEY_RAM_PROFILE_MODE, RamProfileMode.AUTO.prefValue))
    }

    @JvmStatic
    fun setConfiguredMode(context: Context, mode: RamProfileMode) {
        context.getSharedPreferences(PREF_SETTINGS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_RAM_PROFILE_MODE, mode.prefValue)
            .apply()
    }

    @JvmStatic
    fun resolveTuning(context: Context?): LowRamTuning {
        val totalMb = readTotalRamMb(context)
        val mode = getConfiguredMode(context)
        return computeTuning(totalMb, mode)
    }

    @JvmStatic
    fun formatRamSummary(context: Context?): String {
        val tuning = resolveTuning(context)
        val ramStr = if (tuning.totalRamMb > 0) String.format(Locale.US, "%d MB RAM", tuning.totalRamMb) else "RAM auto"
        return "${tuning.mode.label} • ${tuning.summaryLabel} ($ramStr)"
    }
}
