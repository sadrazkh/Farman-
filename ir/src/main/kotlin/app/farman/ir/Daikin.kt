package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** 280 bits in three sections, for ARC433 / ARC466 remotes. Daikin has many other, incompatible ones. */
internal object DaikinProtocol : AcProtocol {
    override val brand = AcBrand("daikin", "دایکین", "ریموت‌های ARC433 و ARC466")
    override val temperatures = 10..32

    private val sections = listOf(0 to 8, 8 to 16, 16 to 35)

    fun bytes(state: AcState): IntArray {
        val mode = when (state.mode) {
            AcMode.AUTO -> 0
            AcMode.DRY -> 2
            AcMode.COOL -> 3
            AcMode.HEAT -> 4
            AcMode.FAN -> 6
        }
        val fan = when (state.fan) {
            AcFan.LOW -> 3
            AcFan.MEDIUM -> 5
            AcFan.HIGH -> 7
            AcFan.AUTO -> 0xA
        }
        val b = bytesOf(
            0x11, 0xDA, 0x27, 0x00, 0xC5, 0x00, 0x00, 0x00,
            0x11, 0xDA, 0x27, 0x00, 0x42, 0x00, 0x00, 0x00,
            0x11, 0xDA, 0x27, 0x00, 0x00, 0x08 or (mode shl 4) or state.power.bit,
            state.temperature.coerceIn(temperatures) * 2, 0x00, fan shl 4 or (if (state.swing) 0xF else 0), 0x00,
            0x00, 0x06, 0x60, 0x00, 0x00, 0xC0, 0x00, 0x00, 0x00, // 0x600 twice: timers not set
        )
        for ((from, to) in sections) b[to - 1] = b.sum(from, to - 1)
        return b
    }

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(428, 1280, 428)).apply {
        bitsLsbFirst(0, 5)
        gap(29_428)
        for ((from, to) in sections) {
            pulse(3650, 1623)
            bytesLsbFirst(b, from, to)
            gap(29_428)
        }
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))
}
