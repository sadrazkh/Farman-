package app.farman.ir

import app.farman.core.AcBrand
import app.farman.core.AcState
import app.farman.core.IrFrame

/**
 * Turns the wanted state of an air conditioner into the infrared message its own remote would send.
 *
 * Layouts were learned from IRremoteESP8266 (David Conran and contributors, LGPL-2.1); see NOTICE.txt.
 */
interface AcProtocol {
    val brand: AcBrand

    /** Degrees Celsius the remote can set. */
    val temperatures: IntRange

    /** Out-of-range temperatures are clamped. Swing is left out where the unit only knows "toggle swing". */
    fun encode(state: AcState): IrFrame

    /**
     * All messages needed to go from [previous] (null = unknown) to [state], in order. Longer than one only for units
     * whose swing has a message of its own; those are sent only when the swing changes.
     */
    fun encodeChange(previous: AcState?, state: AcState): List<IrFrame> = listOf(encode(state))
}

object AcProtocols {
    /** The same for every protocol here. */
    const val CARRIER_HZ = 38_000

    val all: List<AcProtocol> = listOf(
        GreeProtocol.YAW1F, MideaProtocol, CoolixProtocol, LgProtocol.LG2, LgProtocol.LG, SamsungProtocol,
        FujitsuProtocol.ARRAH2E, FujitsuProtocol.ARDB1, MitsubishiElectricProtocol,
        HaierLongProtocol.AC160, HaierLongProtocol.YRW02, HaierShortProtocol,
        TclProtocol.TAC09CHSD, TclProtocol.GZ055BE1, DaikinProtocol, ElectraProtocol,
        GreeProtocol.YBOFB, KelvinatorProtocol,
    )

    fun byId(id: String): AcProtocol? = all.firstOrNull { it.brand.id == id }
}

/** Swing messages go only to a running unit, and only when the wish differs from what was sent last. */
internal fun swingChanged(previous: AcState?, state: AcState): Boolean =
    state.power && (previous?.swing ?: false) != state.swing
