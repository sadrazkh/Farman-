package app.farman.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.AcState
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.core.IrFrame
import app.farman.core.Preparation
import app.farman.ir.AcProtocols
import java.io.File
import java.net.ServerSocket
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HomeModuleTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val transmitter = FakeTransmitter()
    private val cipher = FakeCipher()
    private var home = home(PATIENT)
    private val servers = mutableListOf<TestServer>()

    @After
    fun closeServers() = servers.forEach { it.close() }

    private fun home(http: HttpClient) = HomeModule(context, testRank, transmitter, cipher, http, messageGapMs = 0)

    private fun server(answer: (Request) -> Reply?) = TestServer(answer = answer).also { servers += it }

    private fun configure(config: HomeConfig) = runBlocking { home.configStore.update { config } }

    private fun prepare(command: Command) = runBlocking { home.handler.prepare(command) }

    private fun failure(command: Command) = (prepare(command) as Preparation.Failed).message

    private fun run(command: Command): ActionResult {
        val action = (prepare(command) as Preparation.Ready).action
        assertFalse(action.needsConfirmation)
        return runBlocking { action.run() }
    }

    private fun summary(command: Command) = (prepare(command) as Preparation.Ready).action.summary

    private fun ac(
        power: Boolean? = null, temp: Int? = null, delta: Int? = null, mode: AcMode? = null, fan: AcFan? = null,
        swing: Boolean? = null, room: String? = null,
    ) = Command.AirConditioner(power, temp, delta, mode, fan, swing, room)

    private fun frame(state: AcState, brand: String = "gree"): IrFrame = AcProtocols.byId(brand)!!.encode(state)

    // --- infrared

    private fun useInfrared(brand: String? = "gree") = configure(HomeConfig(HomeMethod.INFRARED, acBrandId = brand))

    @Test
    fun `infrared remembers what it sent`() {
        useInfrared()
        val result = run(ac(temp = 22)) // a temperature alone switches on
        assertEquals(ActionResult(true, "فرستاده شد"), result)
        run(ac(delta = -2))
        run(ac(fan = AcFan.HIGH, swing = true))
        run(ac(power = false))
        run(ac(power = true))
        val last = AcState(temperature = 20, fan = AcFan.HIGH, swing = true)
        assertEquals(
            listOf(
                AcState(temperature = 22), AcState(temperature = 20), last, last.copy(power = false), last,
            ).map { frame(it) },
            transmitter.sent,
        )
    }

    @Test
    fun `infrared stays within the range of the unit`() {
        useInfrared()
        run(ac(temp = 40))
        assertEquals("کولر: دمای ۲۹ درجه", summary(ac(delta = -1)))
        run(ac(delta = -1))
        assertEquals(listOf(30, 29).map { frame(AcState(temperature = it)) }, transmitter.sent)
    }

    @Test
    fun `nothing is sent by preparing`() {
        useInfrared()
        prepare(ac(power = true))
        assertTrue(transmitter.sent.isEmpty())
    }

    @Test
    fun `swing key is sent only when the swing changes`() {
        useInfrared("midea")
        run(ac(swing = true))
        assertEquals(2, transmitter.sent.size)
        run(ac(temp = 20))
        assertEquals(3, transmitter.sent.size)
        run(ac(swing = false))
        assertEquals(5, transmitter.sent.size)
    }

    @Test
    fun `a failed transmission is reported and not remembered`() {
        useInfrared()
        transmitter.works = false
        assertFalse(run(ac(temp = 18)).ok)
        transmitter.works = true
        run(ac(delta = 1))
        assertEquals(listOf(frame(AcState(temperature = 25))), transmitter.sent)
    }

    @Test
    fun `infrared test sends 24 degrees, cool`() = runBlocking {
        assertTrue(home.controller.hasInfrared)
        assertEquals(AcProtocols.all.size, home.controller.acBrands.size)
        assertEquals(ActionResult(true, "فرستاده شد"), home.controller.testInfrared("samsung", true))
        home.controller.testInfrared("samsung", false)
        assertEquals(listOf(true, false).map { frame(AcState(power = it), "samsung") }, transmitter.sent)
        assertFalse(home.controller.testInfrared("nope", true).ok)
        transmitter.available = false
        assertFalse(home.controller.testInfrared("samsung", true).ok)
    }

    @Test
    fun `a phone without infrared, or with another frequency, says what to do instead`() {
        useInfrared()
        val reasons = mutableListOf<String>()
        transmitter.carriers = 30_000..36_000
        reasons += failure(ac(power = true))
        reasons += runBlocking { home.controller.testInfrared("gree", true) }.also { assertFalse(it.ok) }.message
        transmitter.available = false
        reasons += failure(ac(power = true))
        reasons += runBlocking { home.controller.testInfrared("gree", true) }.also { assertFalse(it.ok) }.message
        for (reason in reasons) for (way in listOf("وای‌فای", "هوم اسیستنت", "وب‌هوک", "کلید هوشمند")) {
            assertTrue(reason, way in reason)
        }
        assertEquals(2, reasons.distinct().size)
        assertTrue(transmitter.sent.isEmpty())
    }

    @Test
    fun `frequencies a phone lists`() {
        assertTrue(38_000 inRanges listOf(36_000..36_000, 38_000..38_000))
        assertTrue(38_000 inRanges listOf(30_000..60_000))
        assertFalse(38_000 inRanges listOf(36_000..36_000, 40_000..40_000))
        assertTrue("says nothing", 38_000 inRanges null)
        assertTrue(38_000 inRanges emptyList())
    }

    // --- Home Assistant

    private val token = "secret.Token-1"

    private fun climate(state: String = "cool", attributes: String = "\"temperature\":24") =
        Reply(body = """{"entity_id":"climate.ac","state":"$state","attributes":{$attributes}}""")

    private fun useHomeAssistant(server: TestServer, devices: List<HomeDevice> = emptyList()) = configure(
        HomeConfig(
            HomeMethod.HOME_ASSISTANT, acEntityId = "climate.ac", haUrl = server.url, haToken = token, devices = devices,
        ),
    )

    private fun TestServer.calls() = requests.filter { it.method == "POST" }
        .map { it.path.removePrefix("/api/services/") + " " + it.body }

    private val entity = "\"entity_id\":\"climate.ac\""

    @Test
    fun `Home Assistant service calls`() {
        val server = server { if (it.method == "GET") climate() else Reply(body = "[]") }
        useHomeAssistant(server)
        assertEquals(ActionResult(true, "کولر روشن شد."), run(ac(power = true)))
        assertEquals(ActionResult(true, "کولر خاموش شد."), run(ac(power = false)))
        assertEquals(ActionResult(true, "دما روی ۲۲ درجه رفت."), run(ac(temp = 22)))
        assertTrue(run(ac(mode = AcMode.FAN, fan = AcFan.HIGH, swing = true)).ok)
        assertEquals(
            listOf(
                "climate/turn_on {$entity}",
                "climate/turn_off {$entity}",
                "climate/set_temperature {$entity,\"temperature\":22}",
                "climate/set_hvac_mode {$entity,\"hvac_mode\":\"fan_only\"}",
                "climate/set_fan_mode {$entity,\"fan_mode\":\"high\"}",
                "climate/set_swing_mode {$entity,\"swing_mode\":\"on\"}",
            ),
            server.calls(),
        )
        assertTrue(server.requests.all { it.token == "Bearer $token" })
        assertTrue(server.requests.filter { it.method == "POST" }.all { it.headers["content-type"] == "application/json" })
    }

    @Test
    fun `relative temperature starts from the entity's target`() {
        val server = server {
            if (it.method == "GET") climate(attributes = "\"temperature\":23.5,\"min_temp\":16,\"max_temp\":25") else Reply(body = "[]")
        }
        useHomeAssistant(server)
        assertEquals("کولر: ۲ درجه کمتر", summary(ac(delta = -2)))
        run(ac(delta = -2))
        run(ac(delta = 5))
        assertEquals(
            listOf("climate/set_temperature {$entity,\"temperature\":21.5}", "climate/set_temperature {$entity,\"temperature\":25}"),
            server.calls(),
        )
    }

    @Test
    fun `a temperature switches the unit on when it is off`() {
        var on = false
        val server = server {
            if ("turn_on" in it.path) on = true
            if (it.method == "GET") climate(if (on) "cool" else "off", if (on) "\"temperature\":26" else "\"temperature\":null") else Reply(body = "[]")
        }
        useHomeAssistant(server)
        assertEquals("کولر روشن شد، دما روی ۲۵ درجه رفت.", run(ac(delta = -1)).message)
        assertEquals(
            listOf("climate/turn_on {$entity}", "climate/set_temperature {$entity,\"temperature\":25}"), server.calls(),
        )
    }

    @Test
    fun `an unknown target temperature is not guessed`() {
        val server = server { if (it.method == "GET") climate(attributes = "") else Reply(body = "[]") }
        useHomeAssistant(server)
        val result = run(ac(delta = -1))
        assertFalse(result.ok)
        assertTrue(result.message, "چند درجه" in result.message)
        assertTrue(server.calls().isEmpty())
    }

    @Test
    fun `the entity's own names for modes are used`() {
        val attributes = "\"hvac_modes\":[\"off\",\"heat_cool\",\"cool\"],\"fan_modes\":[\"Quiet\",\"Mid\",\"Turbo\"],\"swing_modes\":[\"Off\",\"Vertical\"]"
        val server = server { if (it.method == "GET") climate(attributes = attributes) else Reply(body = "[]") }
        useHomeAssistant(server)
        assertTrue(run(ac(mode = AcMode.AUTO, fan = AcFan.LOW, swing = true)).ok)
        assertEquals(
            listOf(
                "climate/set_hvac_mode {$entity,\"hvac_mode\":\"heat_cool\"}",
                "climate/set_fan_mode {$entity,\"fan_mode\":\"Quiet\"}",
                "climate/set_swing_mode {$entity,\"swing_mode\":\"Vertical\"}",
            ),
            server.calls(),
        )
        assertFalse(run(ac(mode = AcMode.HEAT)).ok)
        val half = run(ac(power = true, fan = AcFan.AUTO))
        assertFalse(half.ok)
        assertTrue(half.message, half.message.startsWith("کولر روشن شد؛ ولی"))
    }

    @Test
    fun `wrong token`() {
        val server = server { Reply(401, "401: Unauthorized") }
        useHomeAssistant(server)
        val result = run(ac(power = true))
        assertFalse(result.ok)
        assertTrue(result.message, "توکن" in result.message)
        assertFalse(token in result.message)
        assertFalse(runBlocking { home.controller.testHomeAssistant(server.url, token) }.ok)
        assertTrue(runBlocking { home.controller.listEntities(server.url, token) }.isEmpty())
    }

    @Test
    fun `a token that cannot be a header is refused without quoting it`() = runBlocking {
        val result = home.controller.testHomeAssistant("192.168.1.5", "abc\ndef")
        assertFalse(result.ok)
        assertFalse("abc" in result.message)
    }

    @Test
    fun `no answer in time`() {
        home = home(IMPATIENT)
        val server = server { if (it.method == "GET") climate() else null }
        useHomeAssistant(server)
        val result = run(ac(power = true))
        assertFalse(result.ok)
        assertTrue(result.message, "شاید" in result.message) // it may have happened
        assertEquals("not repeated", 1, server.calls().size)
    }

    @Test
    fun `nobody there`() {
        val free = ServerSocket(0).use { it.localPort }
        val result = runBlocking { home.controller.testHomeAssistant("127.0.0.1:$free", token) }
        assertFalse(result.ok)
        assertTrue(result.message, "وای‌فای" in result.message)
    }

    @Test
    fun `a redirect does not carry the token away`() {
        val other = server { Reply(body = """{"message":"API running."}""") }
        for (status in listOf(301, 302, 303, 307, 308)) {
            val server = server { Reply(status, location = "http://localhost:${other.port}/api/") }
            useHomeAssistant(server)
            assertFalse(runBlocking { home.controller.testHomeAssistant(server.url, token) }.ok)
            assertFalse(run(ac(power = true)).ok)
            assertEquals(2, server.requests.size)
        }
        assertTrue(other.requests.isEmpty())
    }

    @Test
    fun `public http is refused before anything is sent`() {
        configure(HomeConfig(HomeMethod.HOME_ASSISTANT, acEntityId = "climate.ac", haUrl = "http://ha.example.com", haToken = token))
        assertTrue("https" in failure(ac(power = true)))
        val result = runBlocking { home.controller.testHomeAssistant("http://ha.example.com", token) }
        assertFalse(result.ok)
        assertTrue("https" in result.message)
    }

    @Test
    fun `connection test and entity list`() = runBlocking {
        val server = server {
            when (it.path) {
                "/api/" -> Reply(body = """{"message":"API running."}""")
                "/api/states" -> Reply(
                    body = """[{"entity_id":"sensor.t","state":"1","attributes":{}},
                        {"entity_id":"light.b","state":"on","attributes":{"friendly_name":"لامپ"}},
                        {"entity_id":"climate.ac","state":"off","attributes":{}}]""",
                )
                else -> Reply(404)
            }
        }
        assertTrue(home.controller.testHomeAssistant(server.url, " $token\n").ok)
        assertEquals(
            listOf("climate.ac" to "climate.ac", "light.b" to "لامپ"),
            home.controller.listEntities("127.0.0.1:${server.port}/", token).map { it.id to it.name },
        )
        val router = server { Reply(body = "<html>router</html>") }
        assertFalse(home.controller.testHomeAssistant(router.url, token).ok)
    }

    @Test
    fun `Home Assistant devices`() {
        val server = server {
            when {
                it.method == "POST" -> Reply(body = "[]")
                it.path.endsWith("light.hall") -> Reply(body = """{"entity_id":"light.hall","state":"off","attributes":{}}""")
                it.path.endsWith("light.tv") -> Reply(body = """{"entity_id":"light.tv","state":"unavailable"}""")
                else -> Reply(404)
            }
        }
        useHomeAssistant(
            server,
            listOf(
                HomeDevice("1", "لامپ هال", entityId = "light.hall"), HomeDevice("2", "تلویزیون", entityId = "light.tv"),
                HomeDevice("3", "پمپ", entityId = "switch.gone"), HomeDevice("4", "پنکه", entityId = "../config"),
            ),
        )
        assertEquals(ActionResult(true, "لامپ هال روشن شد."), run(Command.Device("لامپ هال", true)))
        assertEquals(ActionResult(true, "لامپ هال خاموش شد."), run(Command.Device("لامپ هال", false)))
        for (name in listOf("تلویزیون", "پمپ", "پنکه")) assertFalse(name, run(Command.Device(name, true)).ok)
        assertEquals(
            listOf(
                "light/turn_on {\"entity_id\":\"light.hall\"}", "light/turn_off {\"entity_id\":\"light.hall\"}",
            ),
            server.calls(),
        )
    }

    // --- webhooks

    private fun relay(id: String, name: String, server: TestServer, room: String? = null, aliases: List<String> = emptyList()) =
        HomeDevice(id, name, aliases, room, HomeMethod.WEBHOOK, onUrl = "${server.url}/$id?cmnd=Power On", offUrl = "POST ${server.url}/$id/off")

    @Test
    fun `webhook devices with GET and POST`() {
        val server = server { Reply() }
        configure(HomeConfig(devices = listOf(relay("lamp", "لامپ", server))))
        assertEquals(ActionResult(true, "لامپ روشن شد."), run(Command.Device("لامپ", true)))
        assertEquals(ActionResult(true, "لامپ خاموش شد."), run(Command.Device("لامپ", false)))
        assertEquals(listOf("GET /lamp?cmnd=Power%20On", "POST /lamp/off"), server.requests.map { it.toString() })
    }

    @Test
    fun `webhook errors and redirects`() {
        val other = server { Reply() }
        val server = server {
            when {
                it.path.startsWith("/broken") -> Reply(500)
                it.path.startsWith("/back") -> Reply(303, location = "/")
                it.path.startsWith("/away") -> Reply(302, location = "http://localhost:${other.port}/")
                it.path.startsWith("/loop") -> Reply(302, location = "/loop")
                else -> Reply()
            }
        }
        val public = HomeDevice("p", "بیرونی", method = HomeMethod.WEBHOOK, onUrl = "http://example.com/on")
        configure(HomeConfig(devices = listOf("broken", "back", "away", "loop").map { relay(it, it, server) } + public))
        assertFalse(run(Command.Device("broken", true)).ok)
        assertTrue("many ESP sketches answer like this", run(Command.Device("back", true)).ok)
        assertFalse(run(Command.Device("away", true)).ok)
        assertFalse(run(Command.Device("loop", true)).ok)
        assertTrue(other.requests.isEmpty())
        val result = run(Command.Device("بیرونی", true))
        assertFalse(result.ok)
        assertTrue("https" in result.message)
    }

    @Test
    fun `air conditioner webhook`() {
        val server = server { Reply() }
        val url = "${server.url}/ac?p={power}&t={temp}&m={mode}&f={fan}&s={swing}"
        configure(HomeConfig(HomeMethod.WEBHOOK, acWebhookUrl = url))
        assertTrue(run(ac(temp = 22, mode = AcMode.HEAT)).ok)
        assertTrue(run(ac(delta = 1, fan = AcFan.LOW, swing = true)).ok)
        assertTrue(run(ac(power = false)).ok)
        assertEquals(
            listOf(
                "GET /ac?p=on&t=22&m=heat&f=auto&s=off", "GET /ac?p=on&t=23&m=heat&f=low&s=on",
                "GET /ac?p=off&t=23&m=heat&f=low&s=on",
            ),
            server.requests.map { it.toString() },
        )
        configure(HomeConfig(HomeMethod.WEBHOOK, acWebhookUrl = "${server.url}/ac?p={power}"))
        assertTrue("{temp}" in failure(ac(temp = 22)))
    }

    // --- which device

    @Test
    fun `an evaporative cooler answers as the air conditioner`() {
        val server = server { Reply() }
        configure(HomeConfig(devices = listOf(relay("c", "کولر آبی", server), relay("l", "لامپ", server))))
        assertEquals("کولر آبی روشن شد.", run(ac(power = true)).message)
        assertTrue("روشن و خاموش" in failure(ac(temp = 20)))
        configure(HomeConfig(devices = listOf(relay("c", "آبی", server, aliases = listOf("كولر")))))
        assertEquals("آبی خاموش شد.", run(ac(power = false)).message)
    }

    @Test
    fun `a cooler in the named room comes before the air conditioner`() {
        val server = server { Reply() }
        configure(HomeConfig(HomeMethod.INFRARED, "gree", devices = listOf(relay("c", "کولر", server, room = "پذیرایی"))))
        run(ac(power = true, room = "پذیرایی"))
        assertEquals(1, server.requests.size)
        run(ac(power = true, room = "خواب"))
        run(ac(power = true))
        assertEquals(1, server.requests.size)
        assertEquals(2, transmitter.sent.size)
    }

    @Test
    fun `ambiguous names are asked about`() {
        val server = server { Reply() }
        val devices = listOf(
            relay("a", "لامپ", server, room = "هال"), relay("b", "لامپ", server, room = "خواب"),
            relay("k", "کولر", server, room = "هال"), relay("m", "کولر", server, room = "خواب"),
            relay("t", "چراغ آشپزخانه", server),
        )
        configure(HomeConfig(devices = devices))
        val choice = prepare(Command.Device("لامپ", true)) as Preparation.Choose
        assertEquals(listOf("لامپ" to "هال", "لامپ" to "خواب"), choice.options.map { it.label to it.detail })
        assertEquals("لامپ خواب روشن شد.", run(choice.options[1].command).message)
        assertEquals("لامپ هال روشن شد.", run(Command.Device("لامپ", true, room = "هال")).message)
        assertEquals("چراغ آشپزخانه روشن شد.", run(Command.Device("چراغ", true, room = "آشپزخانه")).message)
        assertEquals(2, (prepare(ac(power = true)) as Preparation.Choose).options.size)
        assertEquals("a weak match is asked about", 1, (prepare(Command.Device("آشپزخانه بزرگ", true)) as Preparation.Choose).options.size)
        assertTrue("پیدا نکردم" in failure(Command.Device("ماشین", true)))
    }

    // --- configuration

    @Test
    fun `not configured`() {
        val settings = "تنظیمات > خانه"
        assertTrue(settings in failure(ac(power = true)))
        assertTrue(settings in failure(Command.Device("لامپ", true)))
        useInfrared(brand = null)
        assertTrue(settings in failure(ac(power = true)))
        transmitter.available = false
        assertTrue(settings in failure(ac(power = true)))
        configure(HomeConfig(HomeMethod.WEBHOOK))
        assertTrue(settings in failure(ac(power = true)))
        val steps = listOf(
            HomeConfig(HomeMethod.HOME_ASSISTANT),
            HomeConfig(HomeMethod.HOME_ASSISTANT, haUrl = "192.168.1.5"),
            HomeConfig(HomeMethod.HOME_ASSISTANT, haUrl = "192.168.1.5", haToken = token),
            HomeConfig(devices = listOf(HomeDevice("1", "لامپ"))),
            HomeConfig(devices = listOf(HomeDevice("1", "لامپ", method = HomeMethod.WEBHOOK))),
            HomeConfig(devices = listOf(HomeDevice("1", "لامپ", method = HomeMethod.NONE))),
        )
        for (config in steps) {
            configure(config)
            val command = if (config.devices.isEmpty()) ac(power = true) else Command.Device("لامپ", true)
            assertTrue(failure(command), settings in failure(command))
        }
    }

    private val full = HomeConfig(
        HomeMethod.HOME_ASSISTANT, "gree", "climate.ac", "http://10.0.0.2/{power}", "http://10.0.0.3:8123", token,
        listOf(
            HomeDevice("1", "لامپ", listOf("چراغ", "مهتابی"), "هال", HomeMethod.WEBHOOK, null, "http://10.0.0.4/on", null),
            HomeDevice("2", "پنکه", entityId = "fan.x"),
        ),
    )

    @Test
    fun `configuration round trip with the token encrypted`() = runBlocking {
        assertEquals(HomeConfig(), home.configStore.config.first())
        configure(full)
        val again = HomeModule(context, testRank, transmitter, cipher, HttpClient(), 0)
        assertEquals(full, again.configStore.config.first())
        val file = File(context.noBackupFilesDir, "home.preferences_pb").readBytes().toString(Charsets.ISO_8859_1)
        assertTrue("enc:" in file)
        assertFalse(token in file)
        again.configStore.update { it.copy(haToken = null) }
        assertEquals(full.copy(haToken = null), home.configStore.config.first())
    }

    @Test
    fun `a lost key means no token, and other changes do not erase it`() = runBlocking {
        configure(full)
        cipher.keyLost = true
        val module = HomeModule(context, testRank, transmitter, cipher, HttpClient(), 0)
        assertNull(module.configStore.config.first().haToken)
        assertTrue("توکن" in failure(ac(power = true)))
        module.configStore.update { it.copy(acEntityId = "climate.b") }
        cipher.keyLost = false
        assertEquals(full.copy(acEntityId = "climate.b"), home.configStore.config.first())
    }

    @Test
    fun `without a working Keystore or infrared emitter the real module does not crash`() = runBlocking {
        val real = HomeModule(context, testRank)
        real.configStore.update { full }
        assertEquals(full.copy(haToken = null), real.configStore.config.first())
        assertFalse(real.controller.hasInfrared)
    }
}
