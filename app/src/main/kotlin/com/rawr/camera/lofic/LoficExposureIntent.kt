package com.rawr.camera.lofic

import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.roundToInt

/** Capture-time copy of the camera controls. All ISO limits and requests use the camera's request scale. */
internal class LoficExposureIntent private constructor(private val values: LongArray) {
    val mode = values[0].toInt()
    val lockedShutterNs = values[1]
    val minNs = maxOf(20_000L, values[3])
    val maxNs = maxOf(minNs, values[4])
    val useViewfinder = values[5] != 0L
    val deferredNs = if (mode == SHUTTER && values[7] > 0) values[6] else 0L
    val flickerNs = values[11].coerceAtLeast(0L)
    val reportedPerRequestPpm = if (values[12] > 0L) values[12] else 1_000_000L
    private val reportedPerRequest = reportedPerRequestPpm / 1_000_000.0
    private val sensorIsoMinReq = maxOf(1, (50.0 / reportedPerRequest).roundToInt())
    private val sensorIsoMaxReq = maxOf(sensorIsoMinReq, (797.0 / reportedPerRequest).roundToInt())
    val isoMin = values[9].toInt().coerceIn(sensorIsoMinReq, sensorIsoMaxReq)
    val isoMax = values[10].toInt().coerceIn(isoMin, sensorIsoMaxReq)
    val lockedIso = values[2].toInt().coerceIn(isoMin, isoMax)
    val deferredIso = values[7].toInt().coerceIn(isoMin, isoMax)
    val maxShutterDropMilliEv =
        if (values.size >= 15 && values[14] >= 0L) values[14].coerceAtMost(12_000L) else DEFAULT_MAX_DROP_MILLI_EV

    fun requestIso(reported: Int): Int = (reported / reportedPerRequest).roundToInt()

    /** Resolve the reference once, using the first matched frame if the normal meter is stale. */
    fun referenceShutterNs(firstMatchedShutterNs: Long): Long =
        values[13].takeIf { it > 0L } ?: firstMatchedShutterNs.coerceAtLeast(0L)

    /** Allow small HAL line-time rounding below the Auto/I solver's highlight shutter floor. */
    fun shortestAcceptedShutter(referenceShutterNs: Long, shutterMaxNs: Long): Long {
        if (mode == SHUTTER || mode == MANUAL || referenceShutterNs <= 0L) return 0L
        val scaled = if (maxShutterDropMilliEv == DEFAULT_MAX_DROP_MILLI_EV) {
            referenceShutterNs / 4L + if (referenceShutterNs % 4L > 0L) 1L else 0L
        } else {
            ceil(referenceShutterNs * 2.0.pow(-maxShutterDropMilliEv / 1000.0)).toLong()
        }
        val floor = scaled.coerceIn(minNs, shutterMaxNs)
        return floor - minOf(1_000L, floor / 100L)
    }

    fun shutterLimit(motionLimit: Long): Long {
        if (mode == SHUTTER) return maxNs
        val configured = values[8].takeIf { it > 0 } ?: maxNs
        return minOf(configured, motionLimit).coerceIn(minNs, maxNs)
    }

    fun shouldSolve(enabled: Boolean): Boolean =
        mode != MANUAL && (deferredNs > 0 || (enabled && !useViewfinder))

    companion object {
        const val MANUAL = 1
        const val SHUTTER = 2
        const val ISO = 3
        const val DEFAULT_MAX_DROP_MILLI_EV = 2_000L
        const val HIGHLIGHT_MAX_DROP_MILLI_EV = 5_000L

        fun decode(values: LongArray?): LoficExposureIntent? =
            values?.takeIf { (it.size == 14 || it.size == 15) && it[0] in 0L..3L }?.let { LoficExposureIntent(it) }

        /** Prefer confirmed metadata without losing the first RAW pair to a retry. */
        fun initialPair(
            following: Boolean,
            isActive: () -> Boolean,
            request: () -> Unit,
            waitForPair: () -> Array<Any>?
        ): Array<Any>? {
            val first = waitForPair() ?: return null
            if (hasMatchedExposure(first) || !isActive()) return first
            // A follow capture already has the next pair queued or on its way.
            if (!following) request()
            return waitForPair()?.takeIf { hasMatchedExposure(it) } ?: first
        }

        fun hasMatchedExposure(pair: Array<Any>): Boolean =
            hasMatchedExposure(pair[2] as IntArray, pair[3] as LongArray)

        fun hasMatchedExposure(info: IntArray, times: LongArray): Boolean =
            info.size >= 4 && info[3] == 1 && info[2] > 0 && times.size >= 2 && times[1] > 0L

        /** Multi-frame noise stacks keep collecting frames even when gyro swing is unavailable (e.g. fast shutters). */
        fun shouldContinueBurst(wantedFrames: Int, hasGyroSwing: Boolean): Boolean =
            wantedFrames > 1 || hasGyroSwing
    }
}
