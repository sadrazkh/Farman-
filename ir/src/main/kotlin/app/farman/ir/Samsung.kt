package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/**
 * Three sections of 7 bytes. The remote drops the middle one while the unit is running, but a change of power is only
 * accepted with it, and infrared is one-way, so the long form is always sent.
 */
internal object SamsungProtocol : AcProtocol {
    override val brand = AcBrand("samsung", "سامسونگ")
    override val temperatures = 16..30

    fun bytes(state: AcState): IntArray {
        val mode = when (state.mode) {
            AcMode.AUTO -> 0
            AcMode.COOL -> 1
            AcMode.DRY -> 2
            AcMode.FAN -> 3
            AcMode.HEAT -> 4
        }
        val fan = if (state.mode == AcMode.AUTO) 6 else when (state.fan) {
            AcFan.AUTO -> 0
            AcFan.LOW -> 2
            AcFan.MEDIUM -> 4
            AcFan.HIGH -> 5
        }
        val power = if (state.power) 0xF0 else 0xC0
        val swing = if (state.swing) 0b010 else 0b111
        val b = bytesOf(
            0x02, 0x02, 0x00, 0x00, 0x00, 0x00, power,
            0x01, 0x02, 0x00, 0x00, 0x00, 0x00, 0x00,
            0x01, 0x02, 0x80 or (swing shl 4), 0x71, state.temperature.coerceIn(temperatures) - 16 shl 4,
            0x01 or (fan shl 1) or (mode shl 4), power,
        )
        for (section in 0..14 step 7) addChecksum(b, section)
        return b
    }

    /** Inverted count of the ones; its low half goes to the top of byte 1, its high half to the bottom of byte 2. */
    private fun addChecksum(b: IntArray, from: Int) {
        val ones = (0..6).sumOf { Integer.bitCount(b[from + it]) }
        val checksum = ones.inv() and 0xFF
        b[from + 1] = b[from + 1] or (checksum and 0xF shl 4)
        b[from + 2] = b[from + 2] or (checksum shr 4)
    }

    /** [b] is 14 or 21 bytes. */
    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(586, 1432, 436)).apply {
        pulse(690, 17_844)
        for (section in b.indices step 7) {
            pulse(3086, 8864)
            bytesLsbFirst(b, section, section + 7)
            gap(2886)
        }
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))
}
