package dev.duma.android.hal.plugins.common.feedback

import android.content.Context
import android.media.SoundPool
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * Beep and vibrate feedback for scan events, on the device itself. Shared by the scanner plugins, so
 * they all sound the same.
 */
class Beeper(context: Context) {

    // Codes can come faster than a beep lasts.
    private val soundPool: SoundPool = SoundPool.Builder().setMaxStreams(4).build()
    private val soundId: Int = soundPool.load(context, R.raw.hal_scan_beep, 1)
    private val vibrator: Vibrator? = context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    fun beep() = play(rate = 1f)

    /** The same sound, an octave lower. */
    fun errorBeep() = play(rate = 0.5f)

    fun vibrate() {
        val v = vibrator ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(100, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(100)
        }
    }

    /** Frees the sound; the beeper must not be used any more. */
    fun release() = soundPool.release()

    private fun play(rate: Float) {
        soundPool.play(soundId, 1f, 1f, 1, 0, rate)
    }
}
