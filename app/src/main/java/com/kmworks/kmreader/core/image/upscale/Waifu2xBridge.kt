package com.kmworks.kmreader.core.image.upscale

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import com.kmworks.kmreader.core.logging.AppLog
import com.kmworks.kmreader.ui.reader.UpscalePrecision
import com.kmworks.kmreader.ui.reader.UpscalePreprocessingMode
import java.io.File
import java.io.IOException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * JNI bridge to the ncnn+Vulkan waifu2x engine.
 *
 * Models ship in assets and are extracted to the cache dir on first use; bump
 * [MODEL_CACHE_VERSION] whenever the bundled models change so stale extractions
 * are refreshed. All calls are serialized through [mutex] because the ncnn Net
 * instance is not thread-safe and the GPU has a single compute queue anyway.
 */
object Waifu2xBridge {

    const val SCALE = 2

    /**
     * Output budget of the native engine, mirrored by `waifu2x_jni.cpp`
     * (`kMaxPageOutput*`) and applied by [UpscaleDecision] before a page is queued.
     *
     * The width cap is one fused pass: that path holds the source page and its 2x result in VRAM
     * at once. The height cap is larger because a tall page (webtoon strip) is processed as stacked
     * bands, so what bounds it is the output bitmap instead — hence the pixel budget, which keeps
     * the allocation around 80 MB of ARGB. Applying the same numbers in the decision matters: a
     * page the engine would refuse must not reach the queue, where its null result counts as a
     * failed run and feeds the enhancer's circuit breaker.
     */
    const val MAX_OUTPUT_WIDTH = 4096
    const val MAX_OUTPUT_HEIGHT = 16384
    const val MAX_OUTPUT_PIXELS = 20_000_000L

    private const val TAG = "Waifu2xBridge"
    private const val MODEL_ASSET_DIR = "upscale-models/waifu2x-upconv7"
    private const val FP16_PROBE_STATE_FILE = "upscale/fp16-auto-probe-v1"
    private const val FP16_PROBE_REVISION = 1

    /** Public because [UpscaleConfig.MODEL_SIGNATURE] embeds it so cache entries self-invalidate. */
    const val MODEL_CACHE_VERSION = 1

    /** Denoise level → bundled model weight file suffix. Order matches the plan's DenoiseLevel enum. */
    enum class DenoiseModel(val modelSuffix: String) {
        NONE("scale2.0x"),
        LOW("noise0_scale2.0x"),
        MEDIUM("noise1_scale2.0x"),
        HIGH("noise2_scale2.0x"),
        MAX("noise3_scale2.0x"),
    }

    private val mutex = Mutex()

    @Volatile
    private var handle: Long = 0

    @Volatile
    private var activeModel: DenoiseModel? = null

    @Volatile
    private var activePrecision: UpscalePrecision? = null

    @Volatile
    private var activePreprocessingMode: UpscalePreprocessingMode? = null

    /** False when the native library is absent or cannot be loaded on this build/device. */
    @Volatile
    var available: Boolean = false
        private set

    @Volatile
    var isVulkan: Boolean = false
        private set

    /** True when the engine initialized with FP16 storage (self-tested on this driver). */
    @Volatile
    var isFp16: Boolean = false
        private set

    /** True when preproc/postproc run as Vulkan compute shaders instead of CPU conversions. */
    @Volatile
    var isFused: Boolean = false
        private set

    val isReady: Boolean get() = handle != 0L

    init {
        available = runCatching { System.loadLibrary("waifu2x-jni") }
            .onFailure { error ->
                Log.w(TAG, "waifu2x-jni not loadable on this build/device; upscaling unavailable", error)
                AppLog.w(
                    EnhancementDecoder.APP_TAG,
                    "native library unavailable (${error::class.simpleName}: ${error.message}); using source pages",
                )
            }
            .isSuccess
    }

    /**
     * Ensures the engine is initialized for [model], [precision] and [preprocessingMode],
     * re-initializing when any changes. Returns false when the engine/model failed to load — callers
     * must treat that as "upscaling unavailable" and fall back to the source image.
     */
    suspend fun ensureInitialized(
        context: Context,
        model: DenoiseModel,
        precision: UpscalePrecision = UpscalePrecision.Auto,
        preprocessingMode: UpscalePreprocessingMode = UpscalePreprocessingMode.Cpu,
    ): Boolean = mutex.withLock {
        if (!available) return@withLock false
        if (handle != 0L && activeModel == model && activePrecision == precision &&
            activePreprocessingMode == preprocessingMode
        ) return@withLock true
        releaseLocked()
        val dir = try {
            extractModels(context)
        } catch (e: IOException) {
            Log.e(TAG, "model extraction failed", e)
            AppLog.e(EnhancementDecoder.APP_TAG, "model extraction failed: ${e.message}", e)
            return@withLock false
        }
        val probeGuard = Fp16AutoProbeGuard(
            File(context.filesDir, FP16_PROBE_STATE_FILE),
            fp16ProbeFingerprint(context),
        )
        // Auto and explicit FP16 both enter the guarded native path: an Adreno/Vulkan FP16 SIGSEGV
        // cannot be caught in-process, so a forced FP16 request has to be quarantined the same way
        // instead of crashing the app on every launch.
        val wantsFp16 = precision != UpscalePrecision.Fp32
        val probeStart = if (wantsFp16) probeGuard.begin() else null
        val effectivePrecision = if (wantsFp16 && probeStart != Fp16AutoStart.ProbeFp16) {
            UpscalePrecision.Fp32
        } else {
            precision
        }
        val fp16Label = if (precision == UpscalePrecision.Fp16) "forced FP16" else "Auto FP16"
        when (probeStart) {
            Fp16AutoStart.UseFp32AfterCrash -> AppLog.w(
                EnhancementDecoder.APP_TAG,
                "previous $fp16Label probe did not return (native crash); using fp32 on this app/OS build",
            )
            Fp16AutoStart.UseFp32AfterRejection -> AppLog.w(
                EnhancementDecoder.APP_TAG,
                "$fp16Label was rejected on this app/OS build; using fp32",
            )
            Fp16AutoStart.UseFp32WithoutMarker -> AppLog.w(
                EnhancementDecoder.APP_TAG,
                "cannot persist the $fp16Label probe marker; using fp32",
            )
            else -> Unit
        }
        val h = nativeInit(
            dir.absolutePath,
            model.modelSuffix,
            effectivePrecision.ordinal,
            preprocessingMode.ordinal,
            nativeLogPath(context),
        )
        if (h == 0L) {
            if (probeStart == Fp16AutoStart.ProbeFp16) probeGuard.complete(initialized = false, isFp16 = false)
            val reason = lastError()
            Log.e(TAG, "nativeInit failed for ${model.modelSuffix}: $reason")
            AppLog.e(EnhancementDecoder.APP_TAG, "engine init failed (${model.modelSuffix}, ${precision.name}): $reason")
            return@withLock false
        }
        handle = h
        activeModel = model
        activePrecision = precision
        activePreprocessingMode = preprocessingMode
        isVulkan = nativeIsVulkan(h)
        isFp16 = nativeIsFp16(h)
        isFused = nativeIsFused(h)
        if (probeStart == Fp16AutoStart.ProbeFp16) {
            probeGuard.complete(initialized = true, isFp16 = isFp16)
        }
        Log.i(TAG, "initialized: ${model.modelSuffix}, vulkan=$isVulkan, fp16=$isFp16, fused=$isFused")
        AppLog.i(
            EnhancementDecoder.APP_TAG,
            "engine initialized: ${model.modelSuffix}, request=${precision.name}, " +
                (if (effectivePrecision != precision) "effectiveRequest=${effectivePrecision.name}, " else "") +
                "preprocessing=${preprocessingMode.name}, " +
                "vulkan=$isVulkan, precision=${if (isFp16) "fp16" else "fp32"}, " +
                "path=${if (isFused) "fused shaders" else "staged cpu"}",
        )
        true
    }

    /**
     * Upscales [input] (any config; converted to ARGB_8888 internally) by [SCALE].
     * Must be called after [ensureInitialized] returned true. Returns null on failure.
     */
    suspend fun process(input: Bitmap): Bitmap? = mutex.withLock {
        val h = handle
        if (h == 0L) return@withLock null
        val argb = if (input.config == Bitmap.Config.ARGB_8888) {
            input
        } else {
            input.copy(Bitmap.Config.ARGB_8888, false)
        } ?: return@withLock null
        // Checked before the output bitmap exists: a refused page used to allocate its 2x bitmap
        // first (65 MB for a webtoon strip) and only then be turned down by the engine.
        val outWidth = argb.width * SCALE
        val outHeight = argb.height * SCALE
        if (outWidth > MAX_OUTPUT_WIDTH || outHeight > MAX_OUTPUT_HEIGHT ||
            outWidth.toLong() * outHeight > MAX_OUTPUT_PIXELS
        ) {
            Log.w(TAG, "refusing ${argb.width}x${argb.height}: 2x is ${outWidth}x$outHeight, outside the engine budget")
            AppLog.w(
                EnhancementDecoder.APP_TAG,
                "upscale refused, 2x of ${argb.width}x${argb.height} = ${outWidth}x$outHeight is outside the engine budget",
            )
            return@withLock null
        }
        val output = try {
            Bitmap.createBitmap(argb.width * SCALE, argb.height * SCALE, Bitmap.Config.ARGB_8888)
        } catch (e: OutOfMemoryError) {
            Log.e(TAG, "output bitmap allocation failed: ${argb.width * SCALE}x${argb.height * SCALE}", e)
            AppLog.e(EnhancementDecoder.APP_TAG, "output bitmap OOM: ${argb.width * SCALE}x${argb.height * SCALE}")
            return@withLock null
        }
        if (!nativeProcess(h, argb, output)) {
            val reason = lastError()
            Log.e(TAG, "nativeProcess failed: $reason")
            AppLog.e(EnhancementDecoder.APP_TAG, "native process failed: $reason")
            output.recycle()
            return@withLock null
        }
        lastStats()?.let { AppLog.i(EnhancementDecoder.APP_TAG, it) }
        output
    }

    /**
     * Abandons the page currently inside [process] at its next tile boundary. The reader calls this
     * when it closes or switches books; without it a 15-second FP32 page keeps the GPU busy long
     * after the reader has disappeared.
     */
    fun cancelInFlight() {
        if (!available) return
        runCatching { nativeAdvanceGeneration() }
    }

    /** Park/resume the native tile loop while the user is actively scrolling. */
    fun setPaused(paused: Boolean) {
        if (!available) return
        runCatching { nativeSetPaused(paused) }
    }

    suspend fun release() = mutex.withLock { releaseLocked() }

    private fun releaseLocked() {
        if (handle != 0L) {
            nativeRelease(handle)
            handle = 0L
            activeModel = null
            activePrecision = null
            activePreprocessingMode = null
            isVulkan = false
            isFp16 = false
            isFused = false
        }
    }

    /**
     * Copies the bundled models into the cache dir. Skipped entirely when the version
     * marker matches, so steady-state cost is one file-exists check.
     */
    private fun extractModels(context: Context): File {
        val dir = File(context.cacheDir, "upscale-models/$MODEL_ASSET_DIR")
        val marker = File(dir, ".v$MODEL_CACHE_VERSION")
        if (marker.exists()) return dir

        val assetManager = context.assets
        val names = assetManager.list(MODEL_ASSET_DIR)
            ?: throw IOException("asset dir $MODEL_ASSET_DIR not found")
        dir.deleteRecursively()
        dir.mkdirs()
        for (name in names) {
            assetManager.open("$MODEL_ASSET_DIR/$name").use { input ->
                File(dir, name).outputStream().use { input.copyTo(it) }
            }
        }
        marker.writeText("ok")
        Log.i(TAG, "models extracted: ${names.size} files (v$MODEL_CACHE_VERSION)")
        return dir
    }

    /** Last native failure text (null when the previous call succeeded). */
    /** Per-page timing breakdown of the last successful native run, for tuning. */
    private fun lastStats(): String? = runCatching { nativeLastStats() }.getOrNull()

    private fun lastError(): String = runCatching { nativeLastError() }.getOrNull() ?: "unknown (no native error recorded)"

    private external fun nativeLastError(): String?

    private external fun nativeLastStats(): String?

    private external fun nativeIsFp16(handle: Long): Boolean

    private external fun nativeIsFused(handle: Long): Boolean

    /**
     * Where the native side appends its breadcrumbs. Vulkan bring-up can die with a segfault that
     * only logcat would explain, and logcat is not reachable on the test device — writing into the
     * app's own log file leaves the last-reached milestone visible on the logs page after a crash.
     */
    private fun nativeLogPath(context: Context): String {
        val dir = File(context.filesDir, "logs").apply { mkdirs() }
        return File(dir, "app.log").absolutePath
    }

    /**
     * A quarantine belongs to the software that produced it. A new app/native revision (including
     * a versionCode-only bump), a changed ABI or OS/driver build gets one fresh probe instead of
     * inheriting a permanent block from an older build.
     */
    private fun fp16ProbeFingerprint(context: Context): String {
        val packageInfo = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }.getOrNull()
        val appVersion = packageInfo?.versionName?.ifBlank { "unknown" } ?: "unknown"
        // minSdk 28: PackageInfo.longVersionCode is always available.
        val appBuild = packageInfo?.longVersionCode?.toString() ?: "0"
        val abi = Build.SUPPORTED_ABIS.joinToString("-").ifBlank { "unknown" }
        return "probe=$FP16_PROBE_REVISION;app=$appVersion($appBuild);abi=$abi;" +
            "os=${Build.FINGERPRINT};model=$MODEL_CACHE_VERSION"
    }

    private external fun nativeInit(
        modelDir: String,
        modelSuffix: String,
        precisionMode: Int,
        preprocessingMode: Int,
        logPath: String,
    ): Long
    private external fun nativeProcess(handle: Long, input: Bitmap, output: Bitmap): Boolean
    private external fun nativeIsVulkan(handle: Long): Boolean
    private external fun nativeRelease(handle: Long)
    private external fun nativeAdvanceGeneration()
    private external fun nativeSetPaused(paused: Boolean)
}
