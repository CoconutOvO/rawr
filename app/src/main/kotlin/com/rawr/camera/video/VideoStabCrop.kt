package com.rawr.camera.video

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Rawr 17U fork: Open Gate with the gyro stabilisation on records a centred crop of the image area, so the frame has
 * room to move (itzdfplayer's ask on Telegram). Open Gate records the whole area, which left the stabiliser no margin:
 * Standard did nothing there (17U, vgate1: 117% / 102% of the shake left). The crop keeps the pixels 1:1 (no upscale):
 * Standard 58/64 a side (4096x3072 -> 3712x2784, ~190 / 140 px of margin), Strong 51/64 (-> 3264x2448, ~410 / 310 px).
 * Off records the whole area as before; the RAW codec is never cropped. Same rule natively: SessionEngine (viewfinder)
 * and VideoSession (prewarm).
 */
object VideoStabCrop {
    const val STANDARD = 58
    const val STRONG = 51

    private val flow = MutableStateFlow(0)
    /** Sixty-fourths of each side kept (0 = no crop). */
    val sixtyFourths: StateFlow<Int> = flow

    /** Stabilisation mode (0 Off, 1 Standard, 2 Strong) in video. */
    fun setMode(mode: Int) {
        flow.value = when (mode) {
            1 -> STANDARD
            2 -> STRONG
            else -> 0
        }
    }

    /** [size] cropped by [n] sixty-fourths a side, each side a multiple of 16. */
    fun apply(size: VideoFrameSize, n: Int): VideoFrameSize {
        if (n <= 0 || n >= 64) return size
        val w = ((size.width.toLong() * n / 64).toInt()) and -16
        val h = ((size.height.toLong() * n / 64).toInt()) and -16
        return if (w >= 16 && h >= 16) VideoFrameSize(w, h) else size
    }
}
