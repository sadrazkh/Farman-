package app.farman.ir

import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every mode, fan speed, swing and both ends of the temperature range, read back from the pulses with a decoder of its
 * own. The code numbers are those of IRremoteESP8266's headers.
 */
class AcFieldsTest {
    /**
     * [read] cuts the message bits out of the pulses. Codes are in the order of the enums: modes auto, cool, heat, dry,
     * fan; speeds auto, low, medium, high.
     */
    private class Expected(
        val id: String,
        val bits: Bits,
        val mode: (IntArray) -> Int, val modes: List<Int>,
        val fan: (IntArray) -> Int, val fans: List<Int>,
        val temperature: (IntArray) -> Int, val range: IntRange,
        val swing: ((IntArray) -> Int)? = null, val swings: List<Int> = emptyList(),
        val intact: (IntArray) -> Boolean,
    )

    /** Pulses before the first bit; per block the bits and the pulses (mark and space) after it. */
    private class Bits(val lead: Int, val blocks: List<Int>, val between: Int, val msbFirst: Boolean = false)

    private fun decode(frame: IrFrame, bits: Bits): IntArray {
        val pulses = frame.pattern + 100_000 // the silence at the end
        val all = mutableListOf<Int>()
        var at = bits.lead * 2
        val limit = pulses.filterIndexed { i, _ -> i % 2 == 1 }.filter { it < 2_500 }.let { (it.min() + it.max()) / 2 }
        for ((i, count) in bits.blocks.withIndex()) {
            if (i > 0) at += bits.between * 2
            repeat(count) {
                all += if (pulses[at + 1] > limit) 1 else 0
                at += 2
            }
        }
        return all.chunked(8) { byte ->
            byte.foldIndexed(0) { i, sum, bit -> sum or (bit shl if (bits.msbFirst) byte.size - 1 - i else i) }
        }.toIntArray()
    }

    private fun sumIsLast(b: IntArray, from: Int = 0, to: Int = b.size) = b.slice(from until to - 1).sum() and 0xFF == b[to - 1]

    private fun haier(id: String, bytes: Int, auto: Int) = Expected(
        id, Bits(2, listOf(bytes * 8), 0, msbFirst = true),
        { it[if (bytes == 9) 6 else 7] shr 5 }, if (bytes == 9) listOf(0, 1, 3, 2, 4) else listOf(0, 1, 4, 2, 6),
        { it[5] shr if (bytes == 9) 6 else 5 }, listOf(auto, 3, 2, 1),
        { (it[1] shr 4) + 16 }, 16..30,
        { if (bytes == 9) it[2] shr 6 else it[1] and 0xF }, if (bytes == 9) listOf(0, 3) else listOf(0, 0xC),
    ) { b -> if (bytes == 20) sumIsLast(b, 0, 14) && sumIsLast(b, 14, 20) else sumIsLast(b) }

    private fun gree(id: String) = Expected(
        id, Bits(1, listOf(32, 32), 4),
        { it[0] and 7 }, listOf(0, 1, 4, 2, 3), { it[0] shr 4 and 3 }, listOf(0, 1, 2, 3),
        { (it[1] and 0xF) + 16 }, 16..30, { (it[0] shr 6 and 1) * 16 + it[4] }, listOf(0, 17),
    ) { b -> (10 + (0..3).sumOf { b[it] and 0xF } + (4..6).sumOf { b[it] shr 4 }) and 0xF == b[7] shr 4 }

    private fun tcl(id: String) = Expected(
        id, Bits(1, listOf(112), 0),
        { it[6] and 0xF }, listOf(8, 3, 1, 2, 7), { it[8] and 7 }, listOf(0, 2, 3, 5),
        { 31 - (it[7] and 0xF) }, 16..31, { it[8] shr 3 and 7 }, listOf(0, 7),
    ) { sumIsLast(it) }

    private val expected = listOf(
        gree("gree"), gree("gree_ybofb"), tcl("tcl"), tcl("tcl_gz055"),
        haier("haier", 9, auto = 0), haier("haier_yrw02", 14, auto = 5), haier("haier160", 20, auto = 5),
        Expected(
            "kelvinator", Bits(1, listOf(32, 32), 4),
            { it[0] and 7 }, listOf(0, 1, 4, 2, 3), { it[0] shr 4 and 3 }, listOf(0, 1, 2, 3),
            { (it[1] and 0xF) + 16 }, 16..30, { it[0] shr 6 and 1 }, listOf(0, 1),
        ) { b -> (10 + (0..3).sumOf { b[it] and 0xF } + (4..6).sumOf { b[it] shr 4 }) and 0xF == b[7] shr 4 },
        Expected(
            "samsung", Bits(2, listOf(56, 56, 56), 2),
            { it[19] shr 4 and 7 }, listOf(0, 1, 4, 2, 3), { it[19] shr 1 and 7 }, listOf(0, 2, 4, 5),
            { (it[18] shr 4) + 16 }, 16..30, { it[16] shr 4 and 7 }, listOf(7, 2),
        ) { b ->
            listOf(0, 7, 14).all { s ->
                val sum = (b[s + 1] shr 4) or (b[s + 2] and 0xF shl 4)
                val ones = (0..6).sumOf { Integer.bitCount(b[s + it]) } - Integer.bitCount(sum)
                sum == ones xor 0xFF
            }
        },
        Expected(
            "mitsubishi_electric", Bits(1, listOf(144), 0),
            { it[6] shr 3 }, listOf(4, 3, 1, 2, 7), { it[9] and 0x87 }, listOf(0x80, 1, 2, 4),
            { it[7] + 16 }, 16..31, { it[9] shr 3 and 7 }, listOf(0, 7),
        ) { sumIsLast(it) },
        Expected(
            "aux", Bits(1, listOf(104), 0),
            { it[6] shr 5 }, listOf(0, 1, 4, 2, 6), { it[4] shr 5 }, listOf(5, 3, 2, 1),
            { (it[1] shr 3) + 8 }, 16..32, { it[1] and 7 }, listOf(7, 0),
        ) { sumIsLast(it) },
        Expected(
            "daikin", Bits(7, listOf(64, 64, 152), 2),
            { it[21] shr 4 }, listOf(0, 3, 4, 2, 6), { it[24] shr 4 }, listOf(0xA, 3, 5, 7),
            { it[22] / 2 }, 10..32, { it[24] and 0xF }, listOf(0, 0xF),
        ) { sumIsLast(it, 0, 8) && sumIsLast(it, 8, 16) && sumIsLast(it, 16, 35) },
        Expected(
            "fujitsu", Bits(1, listOf(128), 0),
            { it[9] and 7 }, listOf(0, 1, 4, 2, 3), { it[10] and 7 }, listOf(0, 3, 2, 1),
            { (it[8] shr 4) + 16 }, 16..30, { it[10] shr 4 }, listOf(0, 1),
        ) { b -> b.slice(7..15).sum() and 0xFF == 0 },
        Expected(
            "fujitsu_ardb1", Bits(1, listOf(120), 0),
            { it[9] and 7 }, listOf(0, 1, 4, 2, 3), { it[10] and 7 }, listOf(0, 3, 2, 1),
            { (it[8] shr 4) + 16 }, 16..30,
        ) { b -> b.sum() and 0xFF == 0x9B },
        Expected(
            "midea", Bits(1, listOf(48, 48), 2, msbFirst = true),
            { it[1] and 7 }, listOf(2, 0, 3, 1, 4), { it[1] shr 3 and 3 }, listOf(0, 1, 2, 3),
            { (it[2] and 0x1F) + 17 }, 17..30,
        ) { b -> (0..5).all { b[it] == b[it + 6] xor 0xFF } },
        lg("lg"), lg("lg2"),
    )

    private fun lg(id: String): Expected {
        // 28 bits: three bytes and a half.
        fun command(b: IntArray) = b[1] and 0xF shl 8 or b[2]
        return Expected(
            id, Bits(1, listOf(28), 0, msbFirst = true),
            { command(it) shr 8 }, listOf(3, 0, 4, 1, 2), { command(it) and 0xF }, listOf(5, 1, 2, 4),
            { (command(it) shr 4 and 0xF) + 15 }, 16..30,
        ) { b -> (command(b) shr 8) + (command(b) shr 4 and 0xF) + (command(b) and 0xF) and 0xF == b[3] }
    }

    private fun protocol(id: String) = AcProtocols.byId(id)!!

    @Test
    fun `every protocol is checked here or against recordings`() {
        // All the codes of Coolix are in AcVectorsTest, from a real remote.
        assertEquals(AcProtocols.all.map { it.brand.id }.toSet() - "coolix", expected.map { it.id }.toSet())
    }

    @Test
    fun `modes and fan speeds`() {
        for (e in expected) for ((i, mode) in AcMode.entries.withIndex()) for ((j, fan) in AcFan.entries.withIndex()) {
            val b = decode(protocol(e.id).encode(AcState(mode = mode, fan = fan)), e.bits)
            val where = "${e.id} $mode $fan"
            assertTrue("$where: checksum", e.intact(b))
            assertEquals(where, e.modes[i], e.mode(b))
            val fixed = when {
                e.id.startsWith("gree") && mode == AcMode.DRY -> 1
                e.id == "samsung" && mode == AcMode.AUTO -> 6
                else -> e.fans[j]
            }
            assertEquals(where, fixed, e.fan(b))
        }
    }

    @Test
    fun `both ends of the temperature range`() {
        for (e in expected) {
            assertEquals(e.id, e.range, protocol(e.id).temperatures)
            for (mode in AcMode.entries) for (asked in listOf(-10, e.range.first, 24, e.range.last, 99)) {
                val b = decode(protocol(e.id).encode(AcState(temperature = asked, mode = mode)), e.bits)
                val fixed = mode == AcMode.AUTO && (e.id.startsWith("gree") || e.id == "kelvinator") ||
                    mode == AcMode.DRY && e.id == "kelvinator"
                assertEquals("${e.id} $mode $asked", if (fixed) 25 else asked.coerceIn(e.range), e.temperature(b))
                assertTrue("${e.id} $mode $asked: checksum", e.intact(b))
            }
        }
    }

    @Test
    fun swing() {
        for (e in expected) for (swing in listOf(false, true)) for (power in listOf(false, true)) {
            if (!power && (e.id.startsWith("lg") || e.id.startsWith("fujitsu"))) continue // a fixed "off" message
            val b = decode(protocol(e.id).encode(AcState(power = power, swing = swing)), e.bits)
            assertTrue("${e.id}: checksum", e.intact(b))
            e.swing?.let { assertEquals("${e.id} $swing", e.swings[if (swing) 1 else 0], it(b)) }
        }
        // The others have a message of its own for it.
        val separate = expected.filter { it.swing == null }.map { it.id }.toSet() + "coolix"
        assertEquals(setOf("fujitsu_ardb1", "midea", "coolix", "lg", "lg2"), separate)
        for (id in separate) assertEquals(id, 2, protocol(id).encodeChange(AcState(), AcState(swing = true)).size)
    }
}
