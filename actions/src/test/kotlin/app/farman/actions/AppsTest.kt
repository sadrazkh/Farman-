package app.farman.actions

import android.provider.MediaStore
import app.farman.core.Command
import app.farman.core.Preparation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AppsTest {
    @Test fun table() {
        val expected = mapOf(
            "تلگرام" to "org.telegram.messenger", "اینستاگرام" to "com.instagram.android",
            "واتس‌اپ" to "com.whatsapp", "یوتیوب" to "com.google.android.youtube", "کروم" to "com.android.chrome",
            "بله" to "ir.nasim", "ایتا" to "ir.eitaa.messenger", "روبیکا" to "app.rbmain.a",
            "اسنپ" to "cab.snapp.passenger", "ديوار" to "ir.divar", "برنامه نشان" to "org.rajman.neshan.traffic.tehran.navigator",
        )
        expected.forEach { (name, id) -> assertEquals(name, id, AppCatalog.find(name)?.packages?.first()) }
        listOf("دوربین", "گالری", "ماشین حساب", "نقشه").forEach { assertNotNull(it, AppCatalog.find(it)?.standard) }
        assertNull(AppCatalog.find("چیزی دیگر"))
    }

    @Test fun noSpokenNameMeansTwoApps() {
        val names = AppCatalog.apps.flatMap { app -> app.names.map(PersianText::key).distinct() }
        assertEquals(emptyList<String>(), names.groupBy { it }.filter { it.value.size > 1 }.keys.toList())
    }

    @Test fun persianNameOpensAppWithEnglishLabel() = runTest {
        install("org.telegram.messenger", "Telegram")
        val action = handler().prepare(Command.OpenApp("تلگرام")).action()
        assertNull(nextIntent())
        assertTrue(action.run().ok)
        assertEquals("org.telegram.messenger", nextIntent()!!.component!!.packageName)
    }

    @Test fun matchesLauncherLabels() = runTest {
        install("com.example.notes", "یادداشت من")
        handler().prepare(Command.OpenApp("یادداشت")).action().run()
        assertEquals("com.example.notes", nextIntent()!!.component!!.packageName)
    }

    @Test fun sameLabelTwiceIsAChoiceThatEnds() = runTest {
        install("com.example.one", "یادداشت")
        install("com.example.two", "یادداشت")
        val handler = handler()
        val choice = handler.prepare(Command.OpenApp("یادداشت")) as Preparation.Choose
        val second = choice.options.first { (it.command as Command.OpenApp).name == "com.example.two" }
        handler.prepare(second.command).action().run()
        assertEquals("com.example.two", nextIntent()!!.component!!.packageName)
    }

    @Test fun knownButMissingAppIsNotReplacedBySimilarOne() = runTest {
        install("com.example.x", "دیوان")
        assertContains(handler().prepare(Command.OpenApp("دیوار")).failure(), "نصب نیست")
        assertContains(handler().prepare(Command.OpenApp("ناشناس")).failure(), "پیدا نشد")
    }

    @Test fun cameraUsesTheStandardIntent() = runTest {
        handler().prepare(Command.OpenApp("دوربین")).action().run()
        assertEquals(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA, nextIntent()!!.action)
    }

    @Test fun ownAppIsNotListed() = runTest {
        install(app.packageName, "فرمان")
        handler().prepare(Command.OpenApp("فرمان")).failure()
    }
}
