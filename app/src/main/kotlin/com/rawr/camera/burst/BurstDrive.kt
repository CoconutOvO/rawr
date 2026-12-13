package com.rawr.camera.burst

import android.content.Context
import android.content.SharedPreferences
import com.rawr.camera.integration.RawPreviewCoordinator
import com.rawr.camera.video.RawVideoRecorder
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Rawr 17U fork: Photo's DRIVE key, SINGLE or BURST (Paulo, Dec 13: a tap takes the set number of frames, no holding;
 * bursts longer than 100 frames wanted). A burst is a short RAW recording: the camera's RAW frames, losslessly
 * compressed, streamed into one .rraw (video/RawVideoWriter, the RAW video's writer: it held 212 MB/s for minutes on
 * the 17U, where a DNG per frame at 12 MP would need ~250 MB/s at 10 fps), in Documents/Rawr RAW beside the RAW
 * videos; Settings > Video's CinemaDNG conversion turns it into one DNG per frame. A tap starts FRAMES frames at FPS;
 * a second tap stops early (the frames in are kept).
 */
object BurstDrive {
    val FRAMES = listOf(10, 20, 30, 60, 100, 200, 300)
    /** The camera runs 30 fps: 1 frame in 3, in 2, every frame. */
    val SPEEDS = listOf(10, 15, 30)
    private const val CAMERA_FPS = 30

    data class Run(val total: Int, val kept: Int = 0, val stopping: Boolean = false, val startedAtMs: Long = 0L)

    /** INTERVAL: seconds between photos. */
    val INTERVALS = listOf(1, 2, 5, 10, 30, 60)

    private var prefs: SharedPreferences? = null
    private val intervalOnFlow = MutableStateFlow(false)
    private val intervalFlow = MutableStateFlow(2)
    /** DRIVE is INTERVAL (with [on]): one photo every [intervalS] seconds, FRAMES of them, into one .rraw. */
    val intervalOn: StateFlow<Boolean> = intervalOnFlow.asStateFlow()
    val intervalS: StateFlow<Int> = intervalFlow.asStateFlow()
    private val onFlow = MutableStateFlow(false)
    private val framesFlow = MutableStateFlow(30)
    private val fpsFlow = MutableStateFlow(10)
    private val runFlow = MutableStateFlow<Run?>(null)
    private val lastFlow = MutableStateFlow("")
    /** DRIVE is BURST (kept across launches). */
    val on: StateFlow<Boolean> = onFlow.asStateFlow()
    val frames: StateFlow<Int> = framesFlow.asStateFlow()
    val fps: StateFlow<Int> = fpsFlow.asStateFlow()
    val run: StateFlow<Run?> = runFlow.asStateFlow()
    /** The last burst's result as the panel shows it ("30 frames · 0 lost"), or its failure. */
    val last: StateFlow<String> = lastFlow.asStateFlow()

    @Volatile private var context: Context? = null
    @Volatile private var preview: RawPreviewCoordinator? = null

    fun attach(context: Context, preview: RawPreviewCoordinator) {
        this.context = context.applicationContext
        this.preview = preview
        if (prefs != null) return
        val p = context.applicationContext.getSharedPreferences("rawr_burst", Context.MODE_PRIVATE)
        prefs = p
        onFlow.value = p.getBoolean("on", false)
        framesFlow.value = p.getInt("frames", 30).takeIf { it in FRAMES } ?: 30
        fpsFlow.value = p.getInt("fps", 10).takeIf { it in SPEEDS } ?: 10
        intervalOnFlow.value = p.getBoolean("interval_on", false) && onFlow.value
        intervalFlow.value = p.getInt("interval", 2).takeIf { it in INTERVALS } ?: 2
    }

    /** DRIVE: SINGLE, BURST, INTERVAL, and round again. */
    fun toggle() {
        if (runFlow.value != null) return
        when {
            !onFlow.value -> { onFlow.value = true; intervalOnFlow.value = false }
            !intervalOnFlow.value -> intervalOnFlow.value = true
            else -> { onFlow.value = false; intervalOnFlow.value = false }
        }
        prefs?.edit()?.putBoolean("on", onFlow.value)?.putBoolean("interval_on", intervalOnFlow.value)?.apply()
    }

    fun cycleInterval() {
        if (runFlow.value != null) return
        val next = INTERVALS[(INTERVALS.indexOf(intervalFlow.value).coerceAtLeast(0) + 1) % INTERVALS.size]
        intervalFlow.value = next
        prefs?.edit()?.putInt("interval", next)?.apply()
    }

    fun cycleFrames() {
        if (runFlow.value != null) return
        val next = FRAMES[(FRAMES.indexOf(framesFlow.value).coerceAtLeast(0) + 1) % FRAMES.size]
        framesFlow.value = next
        prefs?.edit()?.putInt("frames", next)?.apply()
    }

    fun cycleFps() {
        if (runFlow.value != null) return
        val next = SPEEDS[(SPEEDS.indexOf(fpsFlow.value).coerceAtLeast(0) + 1) % SPEEDS.size]
        fpsFlow.value = next
        prefs?.edit()?.putInt("fps", next)?.apply()
    }

    /** The shutter with DRIVE on BURST: start a burst, or stop the one running (its frames are kept). */
    @Synchronized fun press() {
        val running = runFlow.value
        if (running != null) {
            runFlow.value = running.copy(stopping = true)
            return
        }
        val context = context ?: return
        val preview = preview ?: return
        val total = framesFlow.value
        val fps = fpsFlow.value
        // INTERVAL: one camera frame in 30 x seconds.
        val interval = if (intervalOnFlow.value) intervalFlow.value else 0
        val every = if (interval > 0) CAMERA_FPS * interval else CAMERA_FPS / fps
        runFlow.value = Run(total, startedAtMs = android.os.SystemClock.uptimeMillis())
        Thread({
            val recorder = RawVideoRecorder(context, preview)
            var result = ""
            try {
                recorder.start(CAMERA_FPS, preview.captureDeviceRotationDegrees, "Burst", "Native", startTone = false,
                    burstFrames = total, burstEvery = every, burstIntervalMs = interval * 1000)
                val limitMs = total * 1000L * every / CAMERA_FPS + 6_000L
                val started = android.os.SystemClock.uptimeMillis()
                while (true) {
                    Thread.sleep(40)
                    val kept = recorder.stats().optInt("burstKept")
                    val now = runFlow.value ?: break
                    runFlow.value = now.copy(kept = kept)
                    if (kept >= total || now.stopping || android.os.SystemClock.uptimeMillis() - started > limitMs) break
                }
                val stats = recorder.stats()
                recorder.close()
                val kept = stats.optInt("burstKept")
                val lost = stats.optInt("dropped")
                result = "$kept frames" + if (lost > 0) " · $lost lost" else ""
                android.util.Log.i("RawrBurst", "BURST_DONE asked=$total fps=$fps intervalS=$interval kept=$kept dropped=$lost " +
                    "cameraMissed=${stats.optInt("cameraMissed")} fileMB=${stats.optDouble("fileMB")} " +
                    "MBps=${stats.optDouble("MBps")} writeMBpsMin1s=${stats.optDouble("writeMBpsMin1s")} " +
                    "ms=${android.os.SystemClock.uptimeMillis() - started}")
            } catch (e: Throwable) {
                runCatching { recorder.close() }
                result = "failed"
                android.util.Log.e("RawrBurst", "BURST_FAILED ${e.message}", e)
            } finally {
                lastFlow.value = result
                runFlow.value = null
            }
        }, "rawr-burst").start()
    }
}
