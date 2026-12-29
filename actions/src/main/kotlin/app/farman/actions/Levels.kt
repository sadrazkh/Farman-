package app.farman.actions

import android.os.Build
import app.farman.core.LevelChange
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Levels are 0..1. */
internal fun newLevel(old: Double, change: LevelChange, step: Double): Double = when (change) {
    LevelChange.Up, LevelChange.Unmute -> old + step
    LevelChange.Down -> old - step
    LevelChange.Mute, LevelChange.Min -> 0.0
    LevelChange.Max -> 1.0
    is LevelChange.Percent -> change.value / 100.0
}.coerceIn(0.0, 1.0)

/**
 * Since Android 9 the brightness slider is not linear: its middle is about a tenth of the full value. The same curve
 * as in the system (hybrid log-gamma) makes "50 percent" put the slider in the middle.
 */
internal object Brightness {
    const val MAX = 255
    private const val MIN = 1
    private const val R = 0.5
    private const val A = 0.17883277
    private const val B = 0.28466892
    private const val C = 0.55991073
    private val curved = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

    fun toSetting(slider: Double): Int {
        val linear = when {
            !curved -> slider
            slider <= R -> (slider / R).pow(2) / 12
            else -> (exp((slider - C) / A) + B) / 12
        }
        return (MIN + linear.coerceIn(0.0, 1.0) * (MAX - MIN)).roundToInt()
    }

    fun toSlider(setting: Int): Double {
        val linear = ((setting - MIN).toDouble() / (MAX - MIN)).coerceIn(0.0, 1.0)
        return when {
            !curved -> linear
            linear * 12 <= 1 -> sqrt(linear * 12) * R
            else -> A * ln(linear * 12 - B) + C
        }.coerceIn(0.0, 1.0)
    }
}
