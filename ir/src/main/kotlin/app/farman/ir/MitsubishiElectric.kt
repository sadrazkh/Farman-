package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** 18 bytes, sent twice. */
internal object MitsubishiElectricProtocol : AcProtocol {
    override val brand = AcBrand("mitsubishi_electric", "میتسوبیشی الکتریک", "برای میتسوبیشی هوی (Heavy) نیست")
    override val temperatures = 16..31

    fun bytes(state: AcState): IntArray {
        val b = IntArray(18)
        bytesOf(0x23, 0xCB, 0x26, 0x01).copyInto(b)
        b[5] = state.power.bit shl 5
        val (mode, modeExtra) = when (state.mode) {
            AcMode.HEAT -> 1 to 0x0
            AcMode.DRY -> 2 to 0x2
            AcMode.COOL -> 3 to 0x6
            AcMode.AUTO -> 4 to 0x0
            AcMode.FAN -> 7 to 0x7
        }
        b[6] = mode shl 3
        b[7] = state.temperature.coerceIn(temperatures) - 16
        val wideVaneMiddle = 0x30
        b[8] = wideVaneMiddle or modeExtra
        val fan = when (state.fan) {
            AcFan.AUTO -> 0x80
            AcFan.LOW -> 1
            AcFan.MEDIUM -> 2
            AcFan.HIGH -> 4
        }
        val vane = if (state.swing) 7 else 0
        b[9] = 0x40 or (vane shl 3) or fan
        b[17] = b.sum(0, 17)
        return b
    }

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(450, 1300, 420)).apply {
        repeat(2) {
            pulse(3400, 1750)
            bytesLsbFirst(b)
            gap(15_500, mark = 440)
        }
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))
}
