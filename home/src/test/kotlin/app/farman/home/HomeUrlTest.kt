package app.farman.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeUrlTest {
    @Test
    fun `local addresses`() {
        for (host in listOf(
            "192.168.1.5", "10.0.0.1", "172.16.0.1", "172.31.255.255", "127.0.0.1", "169.254.3.4", "localhost",
            "homeassistant", "home_assistant", "HomeAssistant.local", "ha.local.", "[::1]", "[fe80::1]", "[fd12:3456::1]",
            "[::ffff:192.168.1.5]",
        )) assertTrue(host, HomeUrl.isLocal(host))
    }

    @Test
    fun `public addresses, also in disguise`() {
        for (host in listOf(
            "8.8.8.8", "172.32.0.1", "172.15.0.1", "192.169.1.1", "100.64.0.1", "169.253.1.1", "0.0.0.0", "example.com",
            "192.168.1.5.example.com", "home.local.example.com", "10.example.com", "134744072", "0x08080808", "8.525320",
            "010.0.0.1", "[2001:db8::1]", "[::ffff:8.8.8.8]", "",
        )) assertFalse(host, HomeUrl.isLocal(host))
    }

    @Test
    fun `http is refused for public hosts and https is not`() {
        val error = assertThrows(HomeException::class.java) { HomeUrl.parse("http://ha.example.com:8123/x") }
        assertTrue(error.message, "https" in error.message && "توکن" in error.message)
        assertEquals("ha.example.com", HomeUrl.parse("https://ha.example.com/x").host)
        assertEquals("192.168.1.5", HomeUrl.parse("HTTP://192.168.1.5/x").host)
    }

    @Test
    fun `tricky or broken addresses are refused`() {
        for (text in listOf(
            "", "http://", "192.168.1.5", "ftp://192.168.1.5", "file:///etc/hosts", "javascript:alert(1)",
            "http://192.168.1.5\\@example.com", "http://192.168.1.5@example.com/", "http://user:pass@192.168.1.5/",
            "http://example.com#@192.168.1.5", "http://example.com?@192.168.1.5",
        )) assertThrows(text, HomeException::class.java) { HomeUrl.parse(text) }
    }

    @Test
    fun `spaces as in Tasmota commands are encoded`() {
        assertEquals("cmnd=Power%20On", HomeUrl.parse("http://192.168.1.5/cm?cmnd=Power On").query)
        assertEquals("cmnd=Power%20On", HomeUrl.parse("http://192.168.1.5/cm?cmnd=Power%20On").query)
    }

    @Test
    fun `Home Assistant address as people type it`() {
        assertEquals("http://192.168.1.5:8123", HomeUrl.homeAssistantBase(" 192.168.1.5:8123 "))
        assertEquals("http://homeassistant.local:8123", HomeUrl.homeAssistantBase("http://homeassistant.local:8123/"))
        assertEquals("http://ha:8123", HomeUrl.homeAssistantBase("ha:8123/api/"))
        assertEquals("https://ha.example.com", HomeUrl.homeAssistantBase("ha.example.com"))
        assertEquals("https://example.com/ha", HomeUrl.homeAssistantBase("https://example.com/ha/"))
        assertThrows(HomeException::class.java) { HomeUrl.homeAssistantBase("http://ha.example.com") }
    }
}
