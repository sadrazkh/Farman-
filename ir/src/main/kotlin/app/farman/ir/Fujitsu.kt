package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** "Off" is a short message without settings. AR-DB1 has one byte less, another checksum, and toggles its swing. */
internal class FujitsuProtocol private constructor(override val brand: AcBrand, private val short: Boolean) : AcProtocol {
    override val temperatures = 16..30

    fun bytes(state: AcState): IntArray {
        if (!state.power) return command(0x02)
        val mode = when (state.mode) {
            AcMode.AUTO -> 0
            AcMode.COOL -> 1
            AcMode.DRY -> 2
            AcMode.FAN -> 3
            AcMode.HEAT -> 4
        }
        val fan = when (state.fan) {
            AcFan.AUTO -> 0
            AcFan.HIGH -> 1
            AcFan.MEDIUM -> 2
            AcFan.LOW -> 3
        }
        val temperature = state.temperature.coerceIn(temperatures) - 16
        val power = 1
        return if (short) {
            val b = HEADER + bytesOf(0xFC, 0x08, 0x30, temperature shl 4 or power, mode, fan, 0, 0, 0)
            b + (0x9B - b.sum(0, b.size) and 0xFF)
        } else {
            val b = HEADER +
                bytesOf(0xFE, 0x09, 0x30, temperature shl 4 or power, mode, state.swing.bit shl 4 or fan, 0, 0, 0, 0x20)
            b + (-b.sum(7, b.size) and 0xFF)
        }
    }

    fun command(code: Int): IntArray =
        if (short) HEADER + code else HEADER + bytesOf(code, code.inv() and 0xFF)

    fun frame(b: IntArray): IrFrame = PulseBuilder(BitTiming(448, 1182, 390)).apply {
        pulse(3324, 1574)
        bytesLsbFirst(b)
        gap(8100)
    }.build()

    override fun encode(state: AcState) = frame(bytes(state))

    override fun encodeChange(previous: AcState?, state: AcState): List<IrFrame> = listOfNotNull(
        encode(state),
        if (short && swingChanged(previous, state)) frame(command(TOGGLE_SWING)) else null,
    )

    companion object {
        private const val TOGGLE_SWING = 0x6D
        private val HEADER = bytesOf(0x14, 0x63, 0x00, 0x10, 0x10)

        val ARRAH2E = FujitsuProtocol(AcBrand("fujitsu", "جنرال / فوجیتسو (مدل ۱)", "اُ جنرال، ریموت AR-RAH"), short = false)
        val ARDB1 = FujitsuProtocol(AcBrand("fujitsu_ardb1", "جنرال / فوجیتسو (مدل ۲)", "اُ جنرال، ریموت AR-DB"), short = true)
    }
}
