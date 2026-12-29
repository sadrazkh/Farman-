package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** Shared by Midea and Coolix. */
private fun mideaMode(mode: AcMode) = when (mode) {
    AcMode.COOL -> 0
    AcMode.DRY -> 1
    AcMode.AUTO -> 2
    AcMode.HEAT -> 3
    AcMode.FAN -> 4
}

/** 48 bits, sent once as they are and once inverted. */
internal object MideaProtocol : AcProtocol {
    override val brand = AcBrand("midea", "میدیا (مدل ۱)", "بسیاری از کولرهای مونتاژ ایران ساخت میدیا هستند")
    override val temperatures = 17..30

    const val TOGGLE_SWING = 0xA201FFFFFF7CL

    fun message(state: AcState): Long {
        val fan = when (state.fan) {
            AcFan.AUTO -> 0
            AcFan.LOW -> 1
            AcFan.MEDIUM -> 2
            AcFan.HIGH -> 3
        }
        val control = (state.power.bit shl 7) or (fan shl 3) or mideaMode(state.mode)
        val temperature = 0x40 or (state.temperature.coerceIn(temperatures) - 17)
        val b = bytesOf(0xA1, control, temperature, 0xFF, 0xFF)
        // The checksum is calculated on bit-reversed bytes and is itself bit-reversed.
        val checksum = reverse(256 - b.sumOf(::reverse) and 0xFF)
        return b.fold(0L) { all, byte -> all shl 8 or byte.toLong() } shl 8 or checksum.toLong()
    }

    fun frame(message: Long): IrFrame = PulseBuilder(BitTiming(560, 1680, 560)).apply {
        for (data in listOf(message, message.inv())) {
            pulse(4480, 4480)
            bitsMsbFirst(data, 48)
            gap(5600)
        }
    }.build()

    override fun encode(state: AcState) = frame(message(state))

    override fun encodeChange(previous: AcState?, state: AcState): List<IrFrame> =
        listOfNotNull(encode(state), if (swingChanged(previous, state)) frame(TOGGLE_SWING) else null)

    private fun reverse(byte: Int) = Integer.reverse(byte) ushr 24
}

/** 24 bits, every byte followed by its inverse, the whole message sent twice. */
internal object CoolixProtocol : AcProtocol {
    override val brand = AcBrand("coolix", "میدیا (مدل ۲)", "ریموت‌های Coolix و R51/RG")
    override val temperatures = 17..30

    const val OFF = 0xB27BE0L
    const val TOGGLE_SWING = 0xB26BE0L

    // The remote counts temperatures in Gray code.
    private val temperatureCodes = intArrayOf(0, 1, 3, 2, 6, 7, 5, 4, 12, 13, 9, 8, 10, 11)

    fun message(state: AcState): Long {
        if (!state.power) return OFF
        val automaticFan = state.mode == AcMode.AUTO || state.mode == AcMode.DRY
        val fan = if (automaticFan) 0 else when (state.fan) {
            AcFan.AUTO -> 5
            AcFan.LOW -> 4
            AcFan.MEDIUM -> 2
            AcFan.HIGH -> 1
        }
        // Fan-only is dry mode with a temperature code that means "none".
        val fanOnly = state.mode == AcMode.FAN
        val mode = mideaMode(if (fanOnly) AcMode.DRY else state.mode)
        val temperature = if (fanOnly) 0xE else temperatureCodes[state.temperature.coerceIn(temperatures) - 17]
        val noSensor = 0x1F
        return 0xB20000L or (fan shl 13 or (noSensor shl 8) or (temperature shl 4) or (mode shl 2)).toLong()
    }

    fun frame(message: Long): IrFrame = PulseBuilder(BitTiming(552, 1656, 552)).apply {
        repeat(2) {
            pulse(4692, 4416)
            for (shift in 16 downTo 0 step 8) {
                val byte = message shr shift and 0xFF
                bitsMsbFirst(byte, 8)
                bitsMsbFirst(byte xor 0xFF, 8)
            }
            gap(5244)
        }
    }.build()

    override fun encode(state: AcState) = frame(message(state))

    override fun encodeChange(previous: AcState?, state: AcState): List<IrFrame> =
        listOfNotNull(encode(state), if (swingChanged(previous, state)) frame(TOGGLE_SWING) else null)
}
