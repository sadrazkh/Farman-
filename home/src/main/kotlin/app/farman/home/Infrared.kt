package app.farman.home

import app.farman.core.AcState
import app.farman.core.Command
import app.farman.ir.AcProtocol
import app.farman.ir.AcProtocols
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The state wanted by [command], given what was sent last. A remote always sends everything, so gaps are filled. */
internal fun AcState?.with(command: Command.AirConditioner, temperatures: IntRange): AcState {
    val last = this ?: AcState()
    // Switching off keeps the settings for the next time, as remotes do.
    if (command.power == false) return last.copy(power = false)
    val temperature = (command.temperature ?: last.temperature) + (command.temperatureDelta ?: 0)
    return AcState(
        power = true,
        temperature = temperature.coerceIn(temperatures),
        mode = command.mode ?: last.mode,
        fan = command.fan ?: last.fan,
        swing = command.swing ?: last.swing,
    )
}

internal class Infrared(
    private val transmitter: IrTransmitter,
    private val store: HomeStore,
    private val messageGapMs: Long,
) {
    private val sending = Mutex()

    val available: Boolean get() = transmitter.available

    /** Why this phone cannot control any air conditioner; null if it can. */
    val problem: String?
        get() = when {
            !available -> NO_INFRARED
            !transmitter.accepts(AcProtocols.CARRIER_HZ) -> WRONG_INFRARED
            else -> null
        }

    /** False if the phone could not send. Whether the unit received it is never known. */
    suspend fun send(protocol: AcProtocol, target: (AcState?) -> AcState): Boolean = sending.withLock {
        withContext(Dispatchers.IO) {
            val last = store.lastAcState()
            val state = target(last)
            protocol.encodeChange(last, state).forEachIndexed { i, frame ->
                if (i > 0) delay(messageGapMs)
                if (!transmitter.transmit(frame)) return@withContext false
            }
            store.saveAcState(state)
            true
        }
    }
}
