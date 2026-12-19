package com.kmworks.kmreader.core.image.upscale

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

/** The action Auto mode may take before entering the native initializer. */
internal enum class Fp16AutoStart {
    ProbeFp16,
    UseFp32AfterCrash,
    UseFp32AfterRejection,
    UseFp32WithoutMarker,
}

/**
 * Crash-resistant capability detection for Auto precision.
 *
 * A native SIGSEGV cannot reach the existing "FP16 failed, retry FP32" branch in C++. Auto therefore
 * persists PROBING before calling native code. Seeing that state on the next initialization means the
 * previous call never returned, so FP16 is quarantined and native is entered directly in FP32 mode.
 * BLOCKED_CRASH remains on disk; consuming the marker once would merely crash again on a later launch.
 *
 * The app version and OS fingerprint are part of [fingerprint], so an update gets one fresh probe.
 * Forced FP16 bypasses this guard, while a successful forced-FP16 initialization can clear a stale
 * quarantine through [recordForcedFp16Success]. Forced FP32 never changes the recorded capability.
 */
internal class Fp16AutoProbeGuard(
    private val stateFile: File,
    private val fingerprint: String,
) {

    private enum class State {
        PROBING,
        SUPPORTED,
        BLOCKED_CRASH,
        BLOCKED_REJECTION,
    }

    @Synchronized
    fun begin(): Fp16AutoStart {
        if (!stateFile.exists()) return startProbe()

        val persisted = readState()
        if (persisted == null) {
            // A partial/corrupt marker is treated like an interrupted probe. Retrying FP16 without
            // knowing which side failed would defeat the crash guard.
            writeState(State.BLOCKED_CRASH)
            return Fp16AutoStart.UseFp32AfterCrash
        }
        if (persisted.first != fingerprint) return startProbe()

        return when (persisted.second) {
            State.PROBING -> {
                writeState(State.BLOCKED_CRASH)
                Fp16AutoStart.UseFp32AfterCrash
            }
            State.SUPPORTED -> startProbe()
            State.BLOCKED_CRASH -> Fp16AutoStart.UseFp32AfterCrash
            State.BLOCKED_REJECTION -> Fp16AutoStart.UseFp32AfterRejection
        }
    }

    /** Completes a native Auto call that actually returned. */
    @Synchronized
    fun complete(initialized: Boolean, isFp16: Boolean) {
        if (!initialized) {
            // The native side returned normally, so this was not the native-crash loop. Leave the
            // next launch free to retry; both FP16 and its FP32 fallback may have failed to load.
            stateFile.delete()
            return
        }
        writeState(if (isFp16) State.SUPPORTED else State.BLOCKED_REJECTION)
    }

    /** A successful explicit request is fresh evidence that Auto may probe this build again. */
    @Synchronized
    fun recordForcedFp16Success() {
        writeState(State.SUPPORTED)
    }

    private fun startProbe(): Fp16AutoStart {
        // Without a durable PROBING marker a native crash would be indistinguishable from a first
        // run. Fail safe instead of entering FP16 without the ability to recover on the next launch.
        return if (writeState(State.PROBING)) {
            Fp16AutoStart.ProbeFp16
        } else {
            Fp16AutoStart.UseFp32WithoutMarker
        }
    }

    private fun readState(): Pair<String, State>? = runCatching {
        val lines = stateFile.readLines()
        require(lines.size == 2)
        Pair(lines[0], State.valueOf(lines[1]))
    }.getOrNull()

    private fun writeState(state: State): Boolean = runCatching {
        stateFile.parentFile?.let {
            if (!it.exists() && !it.mkdirs()) throw IOException("cannot create ${it.path}")
        }
        // Sync before native code runs: the PROBING state must survive an immediate process death.
        // A torn later write is handled conservatively by readState().
        FileOutputStream(stateFile, false).use { output ->
            output.write((fingerprint + "\n" + state.name + "\n").toByteArray(Charsets.UTF_8))
            output.fd.sync()
        }
    }.isSuccess
}
