package app.farman.home

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import app.farman.core.AcFan
import app.farman.core.AcMode
import app.farman.core.ActionResult
import app.farman.core.Command
import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.core.Preparation
import java.io.File
import java.net.InetAddress
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Every home command against a server as strict as the real one: it must be done, or be reported as not done. */
@RunWith(RobolectricTestRunner::class)
class HomeAssistantStrictTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private var home = home(PATIENT)
    private val token = "eyJ.long-lived_Token"
    private val assistant = FakeHomeAssistant(token)
    private val servers = mutableListOf<TestServer>()
    private val server by lazy { serve(assistant::answer) }

    @After
    fun closeServers() = servers.forEach { it.close() }

    private fun home(http: HttpClient) =
        HomeModule(context, testRank, FakeTransmitter(false), FakeCipher(), http, messageGapMs = 0)

    private fun serve(answer: (Request) -> Reply?) = TestServer(answer = answer).also { servers += it }

    private fun use(url: String = server.url, token: String = this.token, devices: List<HomeDevice> = emptyList()) =
        runBlocking {
            home.configStore.update {
                HomeConfig(HomeMethod.HOME_ASSISTANT, acEntityId = "climate.ac", haUrl = url, haToken = token, devices = devices)
            }
        }

    private fun run(command: Command): ActionResult = runBlocking {
        when (val ready = home.handler.prepare(command)) {
            is Preparation.Ready -> ready.action.run()
            is Preparation.Failed -> ActionResult(false, ready.message)
            else -> error("$ready")
        }
    }

    private fun ac(
        power: Boolean? = null, temp: Int? = null, delta: Int? = null, mode: AcMode? = null, fan: AcFan? = null,
        swing: Boolean? = null,
    ) = Command.AirConditioner(power, temp, delta, mode, fan, swing)

    private fun assertDone(message: String, command: Command) = assertEquals(ActionResult(true, message), run(command))

    /** Also that nothing ran, that the reason is Persian and that the token is not in it. */
    private fun assertNotDone(reason: String, command: Command) {
        val before = assistant.ran.size
        val result = run(command)
        assertFalse(result.message, result.ok)
        assertTrue(result.message, reason in result.message)
        assertFalse(token in result.message)
        assertEquals(before, assistant.ran.size)
    }

    private fun test(url: String, token: String = this.token) = runBlocking { home.controller.testHomeAssistant(url, token) }

    // --- commands

    @Test
    fun `every air conditioner command is accepted`() {
        val unit = assistant.climate(state = "off")
        use()
        assertDone("کولر روشن شد.", ac(power = true))
        for ((mode, name) in listOf(
            AcMode.COOL to "cool", AcMode.HEAT to "heat", AcMode.DRY to "dry", AcMode.FAN to "fan_only", AcMode.AUTO to "heat_cool",
        )) {
            assertTrue(run(ac(mode = mode)).ok)
            assertEquals(name, unit.state)
        }
        run(ac(mode = AcMode.COOL))
        for ((asked, set) in listOf(16 to 16, 30 to 30, 22 to 22, 5 to 16, 45 to 30)) {
            assertDone("دما روی ${set.fa()} درجه رفت.", ac(temp = asked))
            assertEquals(set, unit.attributes["temperature"])
        }
        assertDone("دما روی ۲۸ درجه رفت.", ac(delta = -2))
        for (fan in AcFan.entries) assertTrue(run(ac(fan = fan)).ok)
        assertEquals("high", unit.attributes["fan_mode"])
        assertTrue(run(ac(swing = true)).ok)
        assertEquals("vertical", unit.attributes["swing_mode"])
        assertTrue(run(ac(swing = false)).ok)
        assertEquals("off", unit.attributes["swing_mode"])
        assertDone("کولر خاموش شد.", ac(power = false))
        assertEquals("off", unit.state)
        assertDone("کولر روی حالت سرمایش رفت، دما روی ۲۱ درجه رفت، باد روی «کم» رفت، پره می‌چرخد.",
            ac(power = true, temp = 21, mode = AcMode.COOL, fan = AcFan.LOW, swing = true))
    }

    @Test
    fun `devices are switched through their own domain`() {
        val kinds = listOf("light", "switch", "fan", "input_boolean", "climate")
        for (kind in kinds) if (kind == "climate") assistant.climate("climate.x", "off") else assistant.add("$kind.x")
        use(devices = kinds.map { HomeDevice(it, it, entityId = "$it.x") })
        for (kind in kinds) {
            assertDone("$kind روشن شد.", Command.Device(kind, true))
            assertFalse(assistant.entities.getValue("$kind.x").state == "off")
            assertDone("$kind خاموش شد.", Command.Device(kind, false))
            assertEquals("off", assistant.entities.getValue("$kind.x").state)
        }
    }

    @Test
    fun `what cannot be switched is not reported as done`() {
        assistant.add("sensor.door", "on")
        assistant.add("cover.garage", "closed")
        assistant.add("light.gone", "unavailable")
        use(devices = listOf("sensor.door", "cover.garage", "light.gone", "light.never").map { HomeDevice(it, it, entityId = it) })
        assertNotDone("نپذیرفت", Command.Device("sensor.door", true))
        assertNotDone("نپذیرفت", Command.Device("cover.garage", true))
        assertNotDone("وصل نیست", Command.Device("light.gone", true))
        assertNotDone("پیدا نشد", Command.Device("light.never", true))
    }

    // --- what the unit can do

    @Test
    fun `a unit without on and off services is switched by its mode`() {
        val unit = assistant.climate(state = "off", features = FakeHomeAssistant.TARGET_TEMPERATURE)
        use()
        assertDone("کولر روشن شد.", ac(power = true))
        assertEquals("cool", unit.state)
        run(ac(mode = AcMode.HEAT))
        assertDone("کولر روشن است.", ac(power = true))
        assertEquals("the mode it runs in is kept", "heat", unit.state)
        assertDone("کولر خاموش شد.", ac(power = false))
        assertEquals("off", unit.state)
    }

    @Test
    fun `an old server that lists no features`() {
        assistant.climate(state = "off", features = null)
        use()
        assertTrue(run(ac(power = true, temp = 23, fan = AcFan.LOW, swing = true)).ok)
        assertTrue(run(ac(power = false)).ok)
    }

    @Test
    fun `settings the unit does not have`() {
        assistant.climate(features = FakeHomeAssistant.TURN_ON or FakeHomeAssistant.TURN_OFF)
        use()
        assertNotDone("تنظیم نمی‌شود", ac(temp = 20))
        assertNotDone("سرعت باد", ac(fan = AcFan.LOW))
        assertNotDone("چرخش", ac(swing = true))
        assistant.climate(more = arrayOf("hvac_modes" to listOf("off", "cool"), "fan_modes" to listOf("auto")))
        assertNotDone("گرمایش", ac(mode = AcMode.HEAT))
        assertNotDone("زیاد", ac(fan = AcFan.HIGH))
    }

    @Test
    fun `half steps and whole steps`() {
        val unit = assistant.climate(more = arrayOf("temperature" to 23.5, "target_temp_step" to 0.5))
        use()
        assertDone("دما روی ۲۱٫۵ درجه رفت.", ac(delta = -2))
        unit.attributes["target_temp_step"] = 1.0
        assertDone("دما روی ۲۴ درجه رفت.", ac(delta = 2))
        unit.attributes["temperature"] = 20.1
        unit.attributes["target_temp_step"] = 0.1
        assertDone("دما روی ۲۱٫۱ درجه رفت.", ac(delta = 1))
    }

    @Test
    fun `a unit that wants a range of temperatures`() {
        val range = FakeHomeAssistant.TARGET_TEMPERATURE or FakeHomeAssistant.TARGET_RANGE or FakeHomeAssistant.TURN_ON
        assistant.climate(
            state = "heat_cool", features = range,
            more = arrayOf("temperature" to null, "target_temp_low" to 20, "target_temp_high" to 25),
        )
        use()
        assertNotDone("بازهٔ دما", ac(temp = 22))
        assertTrue(run(ac(temp = 22, mode = AcMode.COOL)).ok)
    }

    @Test
    fun `Fahrenheit is not mistaken for Celsius`() {
        assistant.climate(more = arrayOf("min_temp" to 60, "max_temp" to 86, "temperature" to 75))
        use()
        assertNotDone("فارنهایت", ac(temp = 24))
        assertNotDone("فارنهایت", ac(delta = 1))
    }

    @Test
    fun `not connected, unknown and missing units`() {
        val unit = assistant.climate(state = "unavailable")
        use()
        for (command in listOf(ac(power = true), ac(power = false), ac(temp = 22))) assertNotDone("وصل نیست", command)
        unit.state = "unknown"
        unit.attributes["temperature"] = null
        assertDone("کولر روشن شد، دما روی ۲۲ درجه رفت.", ac(temp = 22))
        assistant.entities.clear()
        assertNotDone("پیدا نشد", ac(power = false))
    }

    @Test
    fun `what was done before a failure is told`() {
        assistant.climate(state = "off")
        val broken = serve { if ("set_temperature" in it.path) Reply(500, "500 Internal Server Error") else assistant.answer(it) }
        use(broken.url)
        val result = run(ac(power = true, temp = 20))
        assertFalse(result.ok)
        assertTrue(result.message, result.message.startsWith("کولر روشن شد؛ ولی بقیه نشد: هوم اسیستنت نتوانست"))
    }

    // --- the connection

    @Test
    fun `address as copied from anywhere`() {
        assistant.climate()
        for (tail in listOf("", "/", "/api", "/api/", "/lovelace/0", "/lovelace-home/default_view", "/config/dashboard", "/profile")) {
            assertTrue(tail, test(server.url + tail).ok)
            use(server.url + tail)
            assertTrue(tail, run(ac(temp = 22)).ok)
        }
        assertTrue(test("127.0.0.1:${server.port}/").ok)
        assertEquals(1, runBlocking { home.controller.listEntities("${server.url}/", token) }.size)
    }

    @Test
    fun `behind a proxy with a path`() {
        val inside = FakeHomeAssistant(token, path = "/ha").apply { climate() }
        val proxy = serve(inside::answer)
        use("${proxy.url}/ha/")
        assertTrue(test("${proxy.url}/ha/").ok)
        assertTrue(run(ac(power = false)).ok)
        assertFalse(test(proxy.url).ok)
    }

    @Test
    fun `wrong token`() {
        assistant.climate()
        use(token = "old")
        assertNotDone("توکن", ac(power = true))
        assertTrue("توکن" in test(server.url, "old").message)
    }

    @Test
    fun `refusals and errors of the server or a proxy before it`() {
        assistant.climate()
        val expected = mapOf(
            400 to "trusted_proxies", 403 to "مسدود", 404 to "پیدا نشد", 500 to "نتوانست", 502 to "در دسترس نیست",
            503 to "در دسترس نیست", 504 to "در دسترس نیست", 429 to "نپذیرفت",
        )
        for ((status, reason) in expected) {
            val refusing = serve { Reply(status, "<h1>$status</h1>", type = "text/html") }
            use(refusing.url)
            assertNotDone(reason, ac(power = true))
            assertTrue(reason in test(refusing.url).message)
            assertEquals("nothing is sent blindly", 0, refusing.requests.count { it.method == "POST" })
        }
        val gateway = serve { if (it.method == "POST") Reply(504) else assistant.answer(it) }
        use(gateway.url)
        assertNotDone("معلوم نیست", ac(power = true))
    }

    @Test
    fun `answers that are not from Home Assistant`() {
        for (body in listOf("", "<html>login</html>", "null", "[]", "{}", """{"state":"on"}""", """{"entity_id":"climate.b","state":"on"}""")) {
            val other = serve { Reply(body = body) }
            use(other.url)
            assertNotDone("هوم اسیستنت پیدا نشد", ac(power = true))
            assertFalse(test(other.url).ok)
        }
        assistant.climate()
        for (body in listOf("", "<html>login</html>", "{}")) {
            val captive = serve { if (it.method == "POST") Reply(body = body) else assistant.answer(it) }
            use(captive.url)
            assertNotDone("معلوم نیست", ac(power = true))
        }
    }

    @Test
    fun `slow and broken answers`() {
        home = home(IMPATIENT)
        assistant.climate()
        fun failing(method: String, how: () -> Reply?) = serve { if (it.method == method) how() else assistant.answer(it) }
        val unsure = "شاید دستور انجام شده باشد"
        for (how in listOf<() -> Reply?>({ null }, { throw HangUp() })) {
            val reading = failing("GET", how)
            use(reading.url)
            val result = run(ac(power = true))
            assertFalse(result.ok)
            assertFalse("nothing was sent yet: ${result.message}", unsure in result.message)
            assertFalse(test(reading.url).ok)
            val acting = failing("POST", how)
            use(acting.url)
            assertNotDone(unsure, ac(power = true))
            assertEquals("not repeated", 1, acting.requests.count { it.method == "POST" })
        }
    }

    @Test
    fun `self-signed certificate`() {
        val secure = TestServer(selfSigned(), assistant::answer).also { servers += it }
        val address = "https://127.0.0.1:${secure.port}"
        val result = test(address)
        assertFalse(result.ok)
        assertTrue(result.message, "گواهی" in result.message)
        use(address)
        assertNotDone("گواهی", ac(power = true))
        assertTrue("the token was not sent", secure.requests.isEmpty())
        val mixedUp = test("http://127.0.0.1:${secure.port}")
        assertFalse(mixedUp.ok)
        assertTrue(mixedUp.message, "https" in mixedUp.message)
    }

    @Test
    fun `https to a server that only speaks http`() {
        val result = test("https://127.0.0.1:${server.port}")
        assertFalse(result.ok)
        assertTrue(result.message, "http امتحان" in result.message)
        assertFalse("گواهی" in result.message)
    }

    /** Made by the JDK's own tool, so that no private key lies in the repository. */
    private fun selfSigned() = File.createTempFile("farman", ".p12").let { file ->
        file.delete()
        val made = ProcessBuilder(
            File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "ha", "-keyalg", "EC",
            "-dname", "CN=homeassistant.local", "-ext", "san=ip:127.0.0.1", "-validity", "2",
            "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "secret",
        ).redirectErrorStream(true).start()
        val output = made.inputStream.bufferedReader().readText()
        assertTrue(output, made.waitFor(30, TimeUnit.SECONDS) && made.exitValue() == 0)
        val password = "secret".toCharArray()
        val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password) } }
        file.delete()
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, password) }
        SSLContext.getInstance("TLS").apply { init(keys.keyManagers, null, null) }
            .serverSocketFactory.createServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    }
}
