package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame

/** 28 bits. The generations share the bits but not the header, and handle swing differently. */
internal class LgProtocol private constructor(
    override val brand: AcBrand,
    private val headerMark: Int,
    private val headerSpace: Int,
    private val timing: BitTiming,
    private val swingOn: Long,
    private val swingOff: Long,
) : AcProtocol {
    override val temperatures = 16..30

    fun message(state: AcState): Long {
        if (!state.power) return OFF
        val mode = when (state.mode) {
            AcMode.COOL -> 0
            AcMode.DRY -> 1
            AcMode.FAN -> 2
            AcMode.AUTO -> 3
            AcMode.HEAT -> 4
        }
        val fan = when (state.fan) {
            AcFan.LOW -> 1
            AcFan.MEDIUM -> 2
            AcFan.HIGH -> 4
            AcFan.AUTO -> 5
        }
        val temperature = state.temperature.coerceIn(temperatures) - 15
        val command = mode shl 8 or (temperature shl 4) or fan
        val checksum = (command shr 8) + (command shr 4 and 0xF) + (command and 0xF) and 0xF
        return 0x8800000L or (command shl 4).toLong() or checksum.toLong()
    }

    fun frame(message: Long): IrFrame = PulseBuilder(timing).apply {
        pulse(headerMark, headerSpace)
        bitsMsbFirst(message, 28)
        gap(39_750)
    }.build()

    override fun encode(state: AcState) = frame(message(state))

    override fun encodeChange(previous: AcState?, state: AcState): List<IrFrame> = listOfNotNull(
        encode(state),
        if (swingChanged(previous, state)) frame(if (state.swing) swingOn else swingOff) else null,
    )

    companion object {
        const val OFF = 0x88C0051L
        const val TOGGLE_SWING = 0x8810001L

        val LG = LgProtocol(
            AcBrand("lg", "ال‌جی (مدل ۲)", "ریموت‌های قدیمی‌تر"),
            8500, 4250, BitTiming(550, 1600, 550), TOGGLE_SWING, TOGGLE_SWING,
        )
        val LG2 = LgProtocol(
            AcBrand("lg2", "ال‌جی (مدل ۱)", "ریموت‌های سری AKB"),
            3200, 9900, BitTiming(480, 1600, 550), swingOn = 0x8813149, swingOff = 0x881315A,
        )
    }
}
