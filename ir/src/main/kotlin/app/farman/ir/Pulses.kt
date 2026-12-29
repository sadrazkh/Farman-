package app.farman.ir

import app.farman.core.IrFrame

internal const val CARRIER_HZ = 38_000

/** Mark and space lengths of one bit, in microseconds. */
internal class BitTiming(val mark: Int, val oneSpace: Int, val zeroSpace: Int)

internal class PulseBuilder(private val bit: BitTiming) {
    private val pattern = ArrayList<Int>()

    fun pulse(mark: Int, space: Int) {
        pattern += mark
        pattern += space
    }

    /** The mark that ends a block, followed by silence. */
    fun gap(space: Int, mark: Int = bit.mark) = pulse(mark, space)

    fun bitsLsbFirst(value: Int, count: Int) {
        for (i in 0 until count) bit(value shr i and 1)
    }

    fun bitsMsbFirst(value: Long, count: Int) {
        for (i in count - 1 downTo 0) bit((value shr i and 1).toInt())
    }

    fun bytesLsbFirst(bytes: IntArray, from: Int = 0, to: Int = bytes.size) {
        for (i in from until to) bitsLsbFirst(bytes[i], 8)
    }

    fun bytesMsbFirst(bytes: IntArray) {
        for (b in bytes) bitsMsbFirst(b.toLong(), 8)
    }

    /** The silence after the last mark is dropped: nothing follows it. */
    fun build(): IrFrame {
        if (pattern.size % 2 == 0) pattern.removeAt(pattern.lastIndex)
        return IrFrame(CARRIER_HZ, pattern.toList())
    }

    private fun bit(value: Int) = pulse(bit.mark, if (value == 1) bit.oneSpace else bit.zeroSpace)
}

internal fun IntArray.sum(from: Int, to: Int): Int {
    var sum = 0
    for (i in from until to) sum += this[i]
    return sum and 0xFF
}

internal fun bytesOf(vararg values: Int): IntArray = values
