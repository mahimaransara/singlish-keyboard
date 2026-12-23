package lk.singlish.keyboard

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator

/**
 * A short vibration for a key press. It runs the motor itself, because the usual key feedback of
 * Android stays silent when touch vibration is off in the phone, even if it is on in this keyboard.
 */
class Buzz(context: Context) {
    @Suppress("DEPRECATION")
    private val motor = context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?

    val works get() = motor?.hasVibrator() == true

    // Made once, so a key press costs nothing extra.
    private val effect = when {
        Build.VERSION.SDK_INT >= 29 -> VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        Build.VERSION.SDK_INT >= 26 -> VibrationEffect.createOneShot(LENGTH, VibrationEffect.DEFAULT_AMPLITUDE)
        else -> null
    }

    @Suppress("DEPRECATION")
    fun play() {
        val motor = motor ?: return
        when {
            Build.VERSION.SDK_INT >= 33 -> motor.vibrate(effect!!, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_MEDIA))
            Build.VERSION.SDK_INT >= 26 -> motor.vibrate(effect!!, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            else -> motor.vibrate(LENGTH)
        }
    }

    private companion object {
        const val LENGTH = 25L
    }
}
