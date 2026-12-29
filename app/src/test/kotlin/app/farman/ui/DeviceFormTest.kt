package app.farman.ui

import app.farman.R
import app.farman.core.HomeDevice
import app.farman.core.HomeMethod
import app.farman.ui.settings.cleaned
import app.farman.ui.settings.problem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceFormTest {
    private val lamp = HomeDevice("1", "چراغ", entityId = "light.x")

    @Test fun validation() {
        assertNull(lamp.problem())
        assertEquals(R.string.device_name_missing, lamp.copy(name = " ").problem())
        assertEquals(R.string.device_entity_missing, lamp.copy(entityId = "").problem())
        val hook = lamp.copy(method = HomeMethod.WEBHOOK)
        assertEquals(R.string.device_url_missing, hook.problem())
        assertEquals(R.string.url_invalid, hook.copy(onUrl = "192.168.1.5/on").problem())
        assertNull(hook.copy(onUrl = "http://192.168.1.5/on").problem())
        assertNull(hook.copy(onUrl = "POST http://192.168.1.5/on").problem())
    }

    @Test fun cleaning() {
        val device = lamp.copy(name = " چراغ ", room = " ", onUrl = "http://old").cleaned("لامپ، چراغ, لوستر ، لامپ")
        assertEquals(lamp.copy(aliases = listOf("لامپ", "لوستر")), device)
    }
}
