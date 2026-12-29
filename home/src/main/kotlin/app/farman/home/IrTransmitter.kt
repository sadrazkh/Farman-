package app.farman.home

import android.content.Context
import android.hardware.ConsumerIrManager
import app.farman.core.IrFrame

internal interface IrTransmitter {
    val available: Boolean

    /** Blocks until sent. False if the phone refused. */
    fun transmit(frame: IrFrame): Boolean
}

internal class ConsumerIrTransmitter(context: Context) : IrTransmitter {
    private val manager = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    override val available: Boolean get() = manager?.hasIrEmitter() == true

    override fun transmit(frame: IrFrame): Boolean = try {
        manager?.transmit(frame.carrierHz, frame.pattern.toIntArray()) != null
    } catch (_: RuntimeException) { // no emitter, busy, or a carrier or length this phone does not accept
        false
    }
}
