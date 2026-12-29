package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** 14 bytes. The two remotes differ in one marker bit. */
internal class TclProtocol private constructor(override val brand: AcBrand, private val marker: Boolean) : AcProtocol {
    override val temperatures = 16..31

    fun bytes(state: AcState): IntArray {
        val mode = when (state.mode) {
            AcMode.HEAT -> 1
            AcMode.DRY -> 2
            AcMode.COOL -> 3
            AcMode.FAN -> 7
            AcMode.AUTO -> 8
        }
        val fan = when (state.fan) {
            AcFan.AUTO -> 0
            AcFan.LOW -> 2
            AcFan.MEDIUM -> 3
            AcFan.HIGH -> 5
        }
        val b = IntArray(14)
        bytesOf(0x23, 0xCB, 0x26, 0x01).copyInto(b)
        b[5] = 0x20 or (state.power.bit shl 2)
        b[6] = mode
        b[7] = 31 - state.temperature.coerceIn(temperatures)
        b[8] = fan or (if (state.swing) 0x38 else 0)
        b[12] = if (marker) 0x80 else 0
        b[13] = b.sum(0, 13)
        return b
    }

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(500, 1050, 325)).apply {
        pulse(3000, 1650)
        bytesLsbFirst(b)
        gap(100_000)
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))

    companion object {
        val TAC09CHSD = TclProtocol(AcBrand("tcl", "تی‌سی‌ال / تورنادو (مدل ۱)"), marker = true)
        val GZ055BE1 = TclProtocol(AcBrand("tcl_gz055", "تی‌سی‌ال / تورنادو (مدل ۲)", "ریموت GZ-055B"), marker = false)
    }
}
