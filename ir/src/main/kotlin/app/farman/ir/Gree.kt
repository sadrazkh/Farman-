package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** Checksum shared by Gree and Kelvinator: low nibbles of bytes 0-3 plus high nibbles of bytes 4-6, plus 10. */
private fun greeChecksum(b: IntArray, from: Int): Int {
    var sum = 10
    for (i in 0..3) sum += b[from + i] and 0xF
    for (i in 4..6) sum += b[from + i] shr 4
    return sum and 0xF
}

private fun greeMode(mode: AcMode) = when (mode) {
    AcMode.AUTO -> 0
    AcMode.COOL -> 1
    AcMode.DRY -> 2
    AcMode.FAN -> 3
    AcMode.HEAT -> 4
}

/** The two remotes differ in one bit that is set while the power is on. */
internal class GreeProtocol private constructor(override val brand: AcBrand, private val modelBit: Boolean) : AcProtocol {
    override val temperatures = 16..30

    fun bytes(state: AcState): IntArray {
        // The remote fixes 25° in auto mode and the lowest fan speed in dry mode.
        val temperature = if (state.mode == AcMode.AUTO) 25 else state.temperature.coerceIn(temperatures)
        val fan = if (state.mode == AcMode.DRY) 1 else when (state.fan) {
            AcFan.AUTO -> 0
            AcFan.LOW -> 1
            AcFan.MEDIUM -> 2
            AcFan.HIGH -> 3
        }
        val b = IntArray(8)
        b[0] = greeMode(state.mode) or (state.power.bit shl 3) or (fan shl 4) or (state.swing.bit shl 6)
        b[1] = temperature - 16
        b[2] = 0x20 or ((modelBit && state.power).bit shl 6) // 0x20: display light on
        b[3] = 0x50
        b[4] = state.swing.bit
        b[5] = 0x20
        b[7] = greeChecksum(b, 0) shl 4
        return b
    }

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(620, 1600, 540)).apply {
        pulse(9000, 4500)
        bytesLsbFirst(b, 0, 4)
        bitsLsbFirst(0b010, 3)
        gap(19_980)
        bytesLsbFirst(b, 4, 8)
        gap(19_980)
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))

    companion object {
        val YAW1F = GreeProtocol(
            AcBrand("gree", "گری", "کولرهایی که ساخت گری هستند هم معمولاً با همین کار می‌کنند"), modelBit = true,
        )
        val YBOFB = GreeProtocol(AcBrand("gree_ybofb", "گری (مدل ۲)", "ریموت YBOFB"), modelBit = false)
    }
}

internal object KelvinatorProtocol : AcProtocol {
    override val brand = AcBrand("kelvinator", "کلویناتور", "بعضی مدل‌های گری و گرین هم همین ریموت را دارند")
    override val temperatures = 16..30

    fun bytes(state: AcState): IntArray {
        val fixed = state.mode == AcMode.AUTO || state.mode == AcMode.DRY
        val temperature = if (fixed) 25 else state.temperature.coerceIn(temperatures)
        // Two fan fields: a basic one up to 3 and a finer one up to 5.
        val fan = when (state.fan) {
            AcFan.AUTO -> 0
            AcFan.LOW -> 1
            AcFan.MEDIUM -> 2
            AcFan.HIGH -> 5
        }
        val b = IntArray(16)
        b[0] = greeMode(state.mode) or (state.power.bit shl 3) or (minOf(fan, 3) shl 4) or (state.swing.bit shl 6)
        b[1] = temperature - 16
        b[2] = 0x20 // display light on
        b[3] = 0x50
        b[4] = state.swing.bit
        b[7] = greeChecksum(b, 0) shl 4
        b[8] = b[0]
        b[9] = b[1]
        b[10] = b[2]
        b[11] = 0x70
        b[14] = fan shl 4
        b[15] = greeChecksum(b, 8) shl 4
        return b
    }

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(680, 1530, 510)).apply {
        for (block in 0..8 step 8) {
            pulse(9010, 4505)
            bytesLsbFirst(b, block, block + 4)
            bitsLsbFirst(0b010, 3)
            gap(19_975)
            bytesLsbFirst(b, block + 4, block + 8)
            gap(39_950)
        }
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))
}

internal val Boolean.bit: Int get() = if (this) 1 else 0
