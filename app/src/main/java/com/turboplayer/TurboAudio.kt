package com.turboplayer

import android.media.audiofx.LoudnessEnhancer
import androidx.media3.common.C

/** Boosts playback loudness beyond the system maximum using [LoudnessEnhancer]. */
class TurboAudio {

    private var enhancer: LoudnessEnhancer? = null
    private var gainMb = 0

    val isAvailable: Boolean
        get() = enhancer != null

    fun attach(audioSessionId: Int) {
        release()
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET) return
        enhancer = try {
            LoudnessEnhancer(audioSessionId)
        } catch (unsupported: RuntimeException) {
            null
        }
        applyGain()
    }

    fun setGain(milliBels: Int) {
        gainMb = milliBels
        applyGain()
    }

    fun release() {
        enhancer?.release()
        enhancer = null
    }

    private fun applyGain() {
        val effect = enhancer ?: return
        try {
            effect.setTargetGain(gainMb)
            effect.setEnabled(gainMb > 0)
        } catch (unsupported: RuntimeException) {
            release()
        }
    }
}
