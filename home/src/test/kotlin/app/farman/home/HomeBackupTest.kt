package app.farman.home

import app.farman.core.HomeConfig
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class HomeBackupTest {
    private val config = HomeConfig(
        HomeMethod.WEBHOOK, "gree", "climate.ac", "http://10.0.0.2/{power}?key=1", "http://10.0.0.3:8123", "the-token",
        listOf(
            HomeDevice("1", "لامپ", listOf("چراغ"), "هال", HomeMethod.WEBHOOK, null, "http://10.0.0.4/on", null),
            HomeDevice("2", "پنکه", entityId = "fan.x"),
        ),
    )

    @Test
    fun `everything but the token comes back`() {
        val text = HomeBackup.write(config)
        assertFalse("the-token" in text)
        assertFalse("oken" in text)
        assertEquals(config.copy(haToken = null), HomeBackup.read(text))
        assertEquals(HomeConfig(), HomeBackup.read(HomeBackup.write(HomeConfig())))
    }

    @Test
    fun `other files are refused`() {
        val text = HomeBackup.write(config)
        for (other in listOf("", "null", "[]", "{}", "\u0000\u0001", text.dropLast(5), text.replace("farman-home", "x"),
            text.replace("\"version\": 1", "\"version\": 2"), """{"kind":"farman-home","version":1}""")
        ) assertNull(other, HomeBackup.read(other))
        val many = config.copy(devices = List(501) { HomeDevice("$it", "x") })
        assertNull(HomeBackup.read(HomeBackup.write(many)))
    }

    @Test
    fun `the token never follows a file to another address`() {
        val saved = config.copy(haToken = null)
        assertEquals(config, HomeBackup.restore(config, saved))
        for (url in listOf("http://10.0.0.9:8123", null, "")) {
            assertNull(HomeBackup.restore(config, saved.copy(haUrl = url)).haToken)
        }
        assertNull(HomeBackup.restore(config.copy(haUrl = null), saved.copy(haUrl = null)).haToken)
        assertNull(HomeBackup.restore(HomeConfig(), saved).haToken)
        assertNull("not from the file either", HomeBackup.restore(HomeConfig(), config).haToken)
    }
}
