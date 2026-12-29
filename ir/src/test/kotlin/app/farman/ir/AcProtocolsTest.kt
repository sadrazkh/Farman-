package app.farman.ir

import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.IrFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcProtocolsTest {
    private val states = buildList {
        for (power in listOf(true, false)) for (mode in AcMode.entries) for (fan in AcFan.entries)
            for (swing in listOf(true, false)) for (temperature in listOf(0, 16, 17, 24, 30, 32, 99))
                add(AcState(power, temperature, mode, fan, swing))
    }

    @Test
    fun `ids are unique and found`() {
        assertEquals(AcProtocols.all.size, AcProtocols.all.map { it.brand.id }.toSet().size)
        assertEquals(AcProtocols.all.size, AcProtocols.all.map { it.brand.nameFa }.toSet().size)
        for (protocol in AcProtocols.all) assertEquals(protocol, AcProtocols.byId(protocol.brand.id))
        assertNull(AcProtocols.byId("nope"))
    }

    @Test
    fun `every message can be sent by Android`() {
        for (protocol in AcProtocols.all) for (state in states) for (frame in protocol.encodeChange(null, state)) {
            val where = "${protocol.brand.id} $state"
            assertEquals(where, 38_000, frame.carrierHz)
            assertTrue(where, frame.pattern.sum() < 2_000_000)
            assertEquals("$where must end with a mark", 1, frame.pattern.size % 2)
            assertTrue(where, frame.pattern.all { it > 0 })
        }
    }

    @Test
    fun `out of range temperatures are clamped`() {
        for (protocol in AcProtocols.all) {
            val id = protocol.brand.id
            val range = protocol.temperatures
            fun at(t: Int) = protocol.encode(AcState(temperature = t))
            assertEquals(id, at(range.first), at(-5))
            assertEquals(id, at(range.last), at(60))
            val distinct = range.map(::at).toSet()
            assertEquals("$id: every degree differs", range.count(), distinct.size)
        }
    }

    @Test
    fun `on, off, modes and fan speeds all differ`() {
        for (protocol in AcProtocols.all) {
            val id = protocol.brand.id
            val on = AcState()
            assertTrue(id, protocol.encode(on) != protocol.encode(on.copy(power = false)))
            assertEquals(id, AcMode.entries.size, AcMode.entries.map { protocol.encode(on.copy(mode = it)) }.toSet().size)
            assertEquals(id, AcFan.entries.size, AcFan.entries.map { protocol.encode(on.copy(fan = it)) }.toSet().size)
        }
    }

    @Test
    fun `swing reaches the unit either in the state or as a message of its own`() {
        val still = AcState()
        val swinging = still.copy(swing = true)
        for (protocol in AcProtocols.all) {
            val id = protocol.brand.id
            assertEquals(id, 1, protocol.encodeChange(still, still).size)
            assertEquals(id, 1, protocol.encodeChange(swinging, swinging).size)
            assertEquals(id, 1, protocol.encodeChange(null, still).size)
            assertEquals(id, 1, protocol.encodeChange(still, swinging.copy(power = false)).size)
            assertTrue(id, protocol.encodeChange(still, swinging) != protocol.encodeChange(still, still))
            assertTrue(id, protocol.encodeChange(swinging, still) != protocol.encodeChange(swinging, swinging))
            val separate = protocol.encode(still) == protocol.encode(swinging)
            assertEquals(id, if (separate) 2 else 1, protocol.encodeChange(still, swinging).size)
        }
    }

    /** The recordings check timings and bit order; the encoder tests check what the bits mean. */
    @Test
    fun `frames match recordings of real remotes`() {
        val seen = HashSet<String>()
        for (capture in captures("real")) {
            val frame = frame(capture)
            val expected = if (capture.timings.size % 2 == 0) capture.timings.dropLast(1) else capture.timings
            assertEquals(capture.name, expected.size, frame.pattern.size)
            frame.pattern.zip(expected).forEachIndexed { i, (ours, real) ->
                // Same width of tolerance as the receiving side of IRremoteESP8266: 25 % plus 100 us of excess mark.
                assertTrue("${capture.name} #$i: $ours, recorded $real", kotlin.math.abs(ours - real) <= real / 4 + 100)
            }
            seen += capture.id
        }
        val unrecorded = AcProtocols.all.map { it.brand.id }.toSet() - seen
        // Same frame code as "gree" and "tcl"; for Kelvinator only the library's own output exists.
        assertEquals(setOf("gree_ybofb", "tcl_gz055", "kelvinator"), unrecorded)
    }

    @Test
    fun `frames equal what IRremoteESP8266 sends`() {
        val sent = captures("sent")
        assertEquals(3, sent.size)
        for (capture in sent) {
            val frame = if (capture.hex.isEmpty()) {
                // Upstream has the horizontal swing on (byte 25), which the app does not offer.
                val b = DaikinProtocol.bytes(AcState(temperature = 27, fan = AcFan.LOW))
                b[25] = 0x0F
                b[34] = b[34] + 0x0F and 0xFF
                DaikinProtocol.frame(b)
            } else {
                frame(capture)
            }
            assertEquals(capture.name, capture.timings.dropLast(1), frame.pattern)
        }
    }

    private class Capture(val kind: String, val id: String, val hex: String, val timings: List<Int>) {
        val name get() = "$id $hex"
        val bytes get() = hex.chunked(2).map { it.toInt(16) }.toIntArray()
        val number get() = hex.toLong(16)
    }

    private fun captures(kind: String): List<Capture> {
        val file = javaClass.getResource("/captures.txt")!!
        return file.readText().lines().filter { it.startsWith("$kind|") }.map { line ->
            val (k, id, hex, timings) = line.split('|')
            Capture(k, id, hex, timings.split(',').map(String::toInt))
        }
    }

    private fun frame(c: Capture): IrFrame = when (val p = AcProtocols.byId(c.id)!!) {
        is GreeProtocol -> p.frame(c.bytes)
        is KelvinatorProtocol -> p.frame(c.bytes)
        is MideaProtocol -> p.frame(c.number)
        is CoolixProtocol -> p.frame(c.number)
        is LgProtocol -> p.frame(c.number)
        is SamsungProtocol -> p.frame(c.bytes)
        is FujitsuProtocol -> p.frame(c.bytes)
        is MitsubishiElectricProtocol -> p.frame(c.bytes)
        is HaierShortProtocol -> p.frame(c.bytes)
        is HaierLongProtocol -> p.frame(c.bytes)
        is TclProtocol -> p.frame(c.bytes)
        is DaikinProtocol -> p.frame(c.bytes)
        is ElectraProtocol -> p.frame(c.bytes)
        else -> error(c.id)
    }
}
