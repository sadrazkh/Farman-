package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** 13 bytes; the remote of AUX units, which are sold under many names. */
internal object ElectraProtocol : AcProtocol {
    override val brand = AcBrand("aux", "آکس (AUX)", "و کولرهایی که ساخت آکس هستند")
    override val temperatures = 16..32

    fun bytes(state: AcState): IntArray {
        val mode = when (state.mode) {
            AcMode.AUTO -> 0
            AcMode.COOL -> 1
            AcMode.DRY -> 2
            AcMode.HEAT -> 4
            AcMode.FAN -> 6
        }
        val fan = when (state.fan) {
            AcFan.HIGH -> 1
            AcFan.MEDIUM -> 2
            AcFan.LOW -> 3
            AcFan.AUTO -> 5
        }
        val b = IntArray(13)
        b[0] = 0xC3
        b[1] = state.temperature.coerceIn(temperatures) - 8 shl 3 or (if (state.swing) 0 else 0b111)
        b[2] = 0xE0 // no horizontal swing
        b[4] = fan shl 5
        b[6] = mode shl 5
        b[9] = state.power.bit shl 5
        b[11] = 0x08 // leave the display light alone
        b[12] = b.sum(0, 12)
        return b
    }

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(646, 1647, 547)).apply {
        pulse(9166, 4470)
        bytesLsbFirst(b)
        gap(100_000)
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))
}
