package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** 1 = high ... 3 = low, in every Haier remote; only "auto" differs. */
private fun haierFan(fan: AcFan, auto: Int) = when (fan) {
    AcFan.AUTO -> auto
    AcFan.HIGH -> 1
    AcFan.MEDIUM -> 2
    AcFan.LOW -> 3
}

private fun haierFrame(b: IntArray): IrFrame = PulseBuilder(BitTiming(520, 1650, 650)).apply {
    pulse(3000, 3000)
    pulse(3000, 4300)
    bytesMsbFirst(b)
    gap(150_000)
}.build()

/** Remote HSU07-HEA03 and alike. */
internal object HaierShortProtocol : AcProtocol {
    override val brand = AcBrand("haier", "حایر (مدل ۳)", "ریموت‌های قدیمی‌تر، HSU")
    override val temperatures = 16..30

    fun bytes(state: AcState): IntArray {
        val mode = when (state.mode) {
            AcMode.AUTO -> 0
            AcMode.COOL -> 1
            AcMode.DRY -> 2
            AcMode.HEAT -> 3
            AcMode.FAN -> 4
        }
        val b = IntArray(9)
        b[0] = 0xA5
        b[1] = state.temperature.coerceIn(temperatures) - 16 shl 4 or state.power.bit // low half: the "on" or "off" key
        b[2] = 0x20 or (if (state.swing) 0xC0 else 0)
        b[4] = 12 // unused off-timer hour
        b[5] = haierFan(state.fan, auto = 0) shl 6
        b[6] = mode shl 5
        b[8] = b.sum(0, 8)
        return b
    }

    fun frame(b: IntArray) = haierFrame(b)

    override fun encode(state: AcState) = frame(bytes(state))
}

/** 14 bytes; the newer 160-bit remotes add a second block of 6. */
internal class HaierLongProtocol private constructor(override val brand: AcBrand, private val extended: Boolean) :
    AcProtocol {
    override val temperatures = 16..30

    fun bytes(state: AcState): IntArray {
        val mode = when (state.mode) {
            AcMode.AUTO -> 0
            AcMode.COOL -> 1
            AcMode.DRY -> 2
            AcMode.HEAT -> 4
            AcMode.FAN -> 6
        }
        val b = IntArray(14)
        b[0] = 0xA6
        b[1] = state.temperature.coerceIn(temperatures) - 16 shl 4 or (if (state.swing) 0xC else 0)
        b[4] = state.power.bit shl 6
        b[5] = haierFan(state.fan, auto = 5) shl 5
        b[7] = mode shl 5
        b[12] = 0x05 // the power key
        b[13] = b.sum(0, 13)
        if (!extended) return b
        val fan = haierFan(state.fan, auto = 0) shl 5
        return b + bytesOf(0xB5, 0, fan, 0, 0, 0xB5 + fan and 0xFF)
    }

    fun frame(b: IntArray) = haierFrame(b)

    override fun encode(state: AcState) = frame(bytes(state))

    companion object {
        val YRW02 = HaierLongProtocol(AcBrand("haier_yrw02", "حایر (مدل ۲)", "ریموت YR-W02"), extended = false)
        val AC160 = HaierLongProtocol(AcBrand("haier160", "حایر (مدل ۱)", "مدل‌های جدیدتر"), extended = true)
    }
}
