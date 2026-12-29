package app.farman.home

import android.content.Context
import android.hardware.ConsumerIrManager
import app.farman.core.IrFrame

internal interface IrTransmitter {
    val available: Boolean

    /** Android only logs a refused frequency and then reports success, so it must be asked before sending. */
    fun accepts(carrierHz: Int): Boolean

    /** Blocks until sent. False if the phone refused. */
    fun transmit(frame: IrFrame): Boolean
}

internal class ConsumerIrTransmitter(context: Context) : IrTransmitter {
    private val manager = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    override val available: Boolean get() = manager?.hasIrEmitter() == true

    override fun accepts(carrierHz: Int): Boolean = try {
        carrierHz inRanges manager?.carrierFrequencies?.map { it.minFrequency..it.maxFrequency }
    } catch (_: RuntimeException) {
        true
    }

    override fun transmit(frame: IrFrame): Boolean = try {
        manager?.transmit(frame.carrierHz, frame.pattern.toIntArray()) != null
    } catch (_: RuntimeException) { // no emitter, busy, or a length this phone does not accept
        false
    }
}

/** A phone that does not say what it can send gets the benefit of the doubt. */
internal infix fun Int.inRanges(ranges: List<IntRange>?): Boolean = ranges.isNullOrEmpty() || ranges.any { this in it }
