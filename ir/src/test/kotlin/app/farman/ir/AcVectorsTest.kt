package app.farman.ir

import app.farman.core.AcFan.AUTO
import app.farman.core.AcFan.HIGH
import app.farman.core.AcFan.LOW
import app.farman.core.AcFan.MEDIUM
import app.farman.core.AcMode
import app.farman.core.AcMode.COOL
import app.farman.core.AcMode.DRY
import app.farman.core.AcMode.FAN
import app.farman.core.AcMode.HEAT
import app.farman.core.AcState
import org.junit.Assert.assertEquals
import org.junit.Test

/** State bytes from IRremoteESP8266's unit tests (LGPL-2.1). "Real" ones were read from a remote; # is its issue. */
class AcVectorsTest {
    private fun hex(b: IntArray) = b.joinToString(" ") { "%02X".format(it) }

    private fun hex(message: Long) = "%X".format(message)

    @Test
    fun gree() {
        // Real, #814: the same setting on both remotes.
        val state = AcState(temperature = 23, fan = LOW, swing = true)
        assertEquals("59 07 60 50 01 20 00 C0", hex(GreeProtocol.YAW1F.bytes(state)))
        assertEquals("59 07 20 50 01 20 00 C0", hex(GreeProtocol.YBOFB.bytes(state)))
        assertEquals("51 07 20 50 01 20 00 40", hex(GreeProtocol.YBOFB.bytes(state.copy(power = false))))
    }

    @Test
    fun kelvinator() {
        val b = KelvinatorProtocol.bytes(AcState(temperature = 27, fan = LOW))
        // Upstream's state has "x-fan" on and the light off (0x80 instead of 0x20); this only moves bytes 2 and 10.
        b[2] = 0x80
        b[10] = 0x80
        assertEquals("19 0B 80 50 00 00 00 E0 19 0B 80 70 00 00 10 F0", hex(b))
    }

    @Test
    fun midea() {
        assertEquals("A18840FFFF56", hex(MideaProtocol.message(AcState(temperature = 17, fan = LOW))))
        assertEquals("A1884DFFFF5D", hex(MideaProtocol.message(AcState(temperature = 30, fan = LOW))))
    }

    @Test
    fun coolix() { // #722, real
        fun check(expected: String, state: AcState) = assertEquals(expected, hex(CoolixProtocol.message(state)))
        for ((t, code) in listOf(17 to "B21F08", 18 to "B21F18", 20 to "B21F28", 26 to "B21FD8", 27 to "B21F98", 28 to "B21F88")) {
            check(code, AcState(temperature = t, mode = AcMode.AUTO))
        }
        check("B2BF10", AcState(temperature = 18))
        check("B2BF40", AcState(temperature = 24))
        check("B21F14", AcState(temperature = 18, mode = DRY))
        check("B2BF1C", AcState(temperature = 18, mode = HEAT))
        check("B2BFCC", AcState(temperature = 25, mode = HEAT))
        check("B2BFE4", AcState(mode = FAN))
        check("B29FE4", AcState(mode = FAN, fan = LOW))
        check("B25FE4", AcState(mode = FAN, fan = MEDIUM))
        check("B23FE4", AcState(mode = FAN, fan = HIGH))
        check("B29F00", AcState(temperature = 17, fan = LOW))
        check("B27BE0", AcState(power = false))
    }

    @Test
    fun lg() {
        val lg = LgProtocol.LG2
        assertEquals("880094D", hex(lg.message(AcState(temperature = 24, fan = HIGH)))) // real, #548
        assertEquals("8800347", hex(lg.message(AcState(temperature = 18, fan = HIGH)))) // real, #1008
        assertEquals("8800A4E", hex(lg.message(AcState(temperature = 25, fan = HIGH))))
        assertEquals("8800459", hex(lg.message(AcState(temperature = 19, fan = AUTO))))
        assertEquals("88C0051", hex(lg.message(AcState(power = false))))
    }

    @Test
    fun samsung() {
        val low = AcState(temperature = 25, fan = LOW)
        assertEquals(
            "02 92 0F 00 00 00 F0 01 D2 0F 00 00 00 00 01 C2 FE 71 90 15 F0", hex(SamsungProtocol.bytes(low)),
        )
        assertEquals(
            "02 B2 0F 00 00 00 C0 01 D2 0F 00 00 00 00 01 E2 FE 71 90 15 C0",
            hex(SamsungProtocol.bytes(low.copy(power = false))),
        )
        assertEquals( // real
            "02 92 0F 00 00 00 F0 01 D2 0F 00 00 00 00 01 E2 FE 71 80 11 F0", hex(SamsungProtocol.bytes(AcState())),
        )
        assertEquals( // real, #1648
            "02 B2 0F 00 00 00 C0 01 D2 0F 00 00 00 00 01 12 AF 71 80 15 C0",
            hex(SamsungProtocol.bytes(AcState(power = false, fan = LOW, swing = true))),
        )
        val heat = SamsungProtocol.bytes(AcState(temperature = 17, mode = HEAT, swing = true)) // real, short form
        assertEquals("01 02 AF 71 10 41 F0", hex(heat.copyOfRange(14, 21)))
    }

    @Test
    fun fujitsu() {
        val long = FujitsuProtocol.ARRAH2E
        val header = "14 63 00 10 10 FE 09 30"
        assertEquals("$header 81 04 00 00 00 00 20 2B", hex(long.bytes(AcState(mode = HEAT)))) // real, #414
        assertEquals("$header 81 00 00 00 00 00 20 2F", hex(long.bytes(AcState(mode = AcMode.AUTO)))) // real, #726
        val swinging = long.bytes(AcState(fan = HIGH, swing = true))
        swinging[10] += 0x20 // upstream's vector swings sideways too
        swinging[15] = swinging[15] - 0x20 and 0xFF
        assertEquals("$header 81 01 31 00 00 00 20 FD", hex(swinging))
        assertEquals("14 63 00 10 10 02 FD", hex(long.bytes(AcState(power = false))))

        val short = FujitsuProtocol.ARDB1
        assertEquals("14 63 00 10 10 FC 08 30 81 01 01 00 00 00 4D", hex(short.bytes(AcState(fan = HIGH))))
        assertEquals("14 63 00 10 10 02", hex(short.bytes(AcState(power = false)))) // real
    }

    @Test
    fun mitsubishiElectric() { // real
        val low = AcState(power = false, temperature = 26, fan = LOW, swing = true)
        assertEquals("23 CB 26 01 00 00 18 0A 36 79 00 00 00 00 00 00 00 E6", hex(MitsubishiElectricProtocol.bytes(low)))

        // Real, #891. This remote says "fan auto" with speed 0 alone; upstream, like this app, adds the "auto" bit 0x80.
        val auto = MitsubishiElectricProtocol.bytes(AcState(power = false))
        auto[9] -= 0x80
        auto[17] = auto[17] - 0x80 and 0xFF
        assertEquals("23 CB 26 01 00 00 18 08 36 40 00 00 00 00 00 00 00 AB", hex(auto))
    }

    @Test
    fun haier() {
        val cool = AcState(temperature = 25, fan = LOW)
        assertEquals("A5 91 20 00 0C C0 20 00 42", hex(HaierShortProtocol.bytes(cool))) // real, #668

        // Upstream lists this state with a checksum (75) that does not add up, so only the settings are compared. The
        // checksum rule is confirmed by the AC160 vector below and by the YR-W02 recording in captures.txt.
        val heat = HaierLongProtocol.YRW02.bytes(AcState(false, temperature = 30, mode = HEAT, fan = HIGH))
        assertEquals("A6 E0 00 00 00 20 00 80 00 00 00 00 05", hex(heat.copyOf(13)))
        val recorded = "A6 12 00 02 40 20 00 20 00 00 00 00 05 3F".split(" ").map { it.toInt(16) }
        assertEquals(recorded.last(), recorded.dropLast(1).sum() and 0xFF)

        assertEquals( // real, #1804
            "A6 AC 00 00 40 60 00 20 00 00 00 00 05 17 B5 00 60 00 00 15",
            hex(HaierLongProtocol.AC160.bytes(AcState(temperature = 26, fan = LOW, swing = true))),
        )
    }

    @Test
    fun tcl() {
        val header = "23 CB 26 01 00 24"
        val tcl = TclProtocol.TAC09CHSD
        assertEquals("$header 03 08 00 00 00 00 80 C4", hex(tcl.bytes(AcState(temperature = 23)))) // real, #744
        assertEquals("$header 03 0F 00 00 00 00 80 CB", hex(tcl.bytes(AcState(temperature = 16))))
        assertEquals("$header 03 00 00 00 00 00 80 BC", hex(tcl.bytes(AcState(temperature = 31))))
        // Upstream's checksum for this one (48) is a typo; the settings are compared without it.
        assertEquals("$header 08 07 00 00 00 00 80", hex(tcl.bytes(AcState(mode = AcMode.AUTO)).copyOf(13)))
        assertEquals(
            "$header 03 0F 38 00 00 00 00 83", hex(TclProtocol.GZ055BE1.bytes(AcState(temperature = 16, swing = true))),
        )
    }

    @Test
    fun electra() {
        // Real, #778. Byte 11 (light key) differs in these recordings; this app leaves the light alone.
        fun check(expected: String, state: AcState) {
            val b = ElectraProtocol.bytes(state)
            val real = expected.split(" ").map { it.toInt(16) }.toIntArray()
            b[12] = b[12] + real[11] - b[11] and 0xFF
            b[11] = real[11]
            assertEquals(expected, hex(b))
        }
        check("C3 C7 E0 00 A0 00 20 00 00 20 00 40 8A", AcState(temperature = 32))
        check("C3 47 E0 00 A0 00 20 00 00 20 00 41 0B", AcState(temperature = 16))
        check("C3 47 E0 00 60 00 20 00 00 20 00 41 CB", AcState(temperature = 16, fan = LOW))
    }
}
