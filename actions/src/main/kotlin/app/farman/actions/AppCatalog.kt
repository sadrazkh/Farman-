package app.farman.actions

import android.content.Intent
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings

/**
 * How Persian speakers name common apps, whose own labels are often English.
 * [packages] in order of preference; [standard] finds the phone's own app where the package depends on the maker.
 */
internal class KnownApp(
    val packages: List<String>,
    val names: List<String>,
    val standard: (() -> Intent)? = null,
)

internal object AppCatalog {
    private fun app(packages: String, vararg names: String) = KnownApp(packages.split(' '), names.toList())

    private fun standard(vararg names: String, intent: () -> Intent) = KnownApp(emptyList(), names.toList(), intent)

    private fun category(name: String) = Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, name)

    val apps: List<KnownApp> = listOf(
        app("org.telegram.messenger org.telegram.messenger.web org.thunderdog.challegram", "تلگرام"),
        app("com.instagram.android", "اینستاگرام", "اینستا"),
        app("com.whatsapp com.whatsapp.w4b", "واتساپ", "واتس اپ", "واتس آپ", "واتزاپ"),
        app("com.whatsapp.w4b", "واتساپ بیزینس", "واتساپ بیزنس", "واتساپ تجاری"),
        app("com.google.android.youtube", "یوتیوب", "یوتوب"),
        app("com.android.chrome", "کروم", "گوگل کروم"),
        app("org.mozilla.firefox", "فایرفاکس"),
        app("com.google.android.gm", "جیمیل", "جی میل"),
        app("com.google.android.googlequicksearchbox", "گوگل"),
        app("com.google.android.apps.maps", "گوگل مپ", "گوگل مپس", "نقشه گوگل"),
        app("com.waze", "ویز", "ویز مپ"),
        app("com.google.android.apps.photos", "گوگل فوتوز", "گوگل فوتو"),
        app("com.android.vending", "گوگل پلی", "پلی استور", "پلی"),
        app("com.google.android.apps.translate", "گوگل ترنسلیت", "مترجم گوگل", "مترجم", "ترنسلیت"),
        app("com.google.android.apps.docs", "گوگل درایو"),
        app("com.google.android.apps.tachyon", "گوگل میت"),
        app("com.twitter.android", "توییتر", "توئیتر", "ایکس"),
        app("com.facebook.katana", "فیسبوک", "فیس بوک"),
        app("com.linkedin.android", "لینکدین"),
        app("com.pinterest", "پینترست"),
        app("com.snapchat.android", "اسنپ چت"),
        app("com.zhiliaoapp.musically", "تیک تاک"),
        app("com.discord", "دیسکورد"),
        app("us.zoom.videomeetings", "زوم"),
        app("com.openai.chatgpt", "چت جی پی تی", "چت جی‌پی‌تی"),
        app("com.spotify.music", "اسپاتیفای"),
        app("com.soundcloud.android", "ساندکلاد", "ساوند کلاد"),
        app("com.radiojavan.androidradio", "رادیو جوان"),
        app("fm.castbox.audiobook.radio.podcast", "کست باکس"),
        app("ir.nasim", "بله", "پیام رسان بله"),
        app("ir.eitaa.messenger", "ایتا"),
        app("app.rbmain.a ir.resaneh1.iptv", "روبیکا"),
        app("mobi.mmdt.ottplus", "سروش", "سروش پلاس"),
        app("com.gapafzar.messenger", "گپ"),
        app("net.iGap", "آی گپ"),
        app("ir.medu.shad", "شاد"),
        app("cab.snapp.passenger", "اسنپ"),
        app("com.zoodfood.android", "اسنپ فود"),
        app("taxi.tap30.passenger", "تپسی", "تپ سی"),
        app("ir.divar", "دیوار"),
        app("com.sheypoor.mobile", "شیپور"),
        app("com.digikala", "دیجی کالا"),
        app("ir.torob", "ترب"),
        app("com.okala", "اکالا"),
        app("ir.alibaba", "علی بابا"),
        app("com.farsitel.bazaar", "بازار", "کافه بازار"),
        app("ir.mservices.market", "مایکت"),
        app("org.rajman.neshan.traffic.tehran.navigator", "نشان"),
        app("ir.balad", "بلد"),
        app("com.aparat", "آپارات"),
        app("com.aparat.filimo", "فیلیمو"),
        app("com.shatelland.namava.mobile", "نماوا"),
        app("com.sibche.aspardproject.app", "آپ", "آسان پرداخت"),
        app("ir.sep.sesoot", "هفتصد و بیست و چهار"),
        app("com.samanpr.blu", "بلو", "بلو بانک"),
        app("ir.mci.ecareapp", "همراه من"),
        app("com.myirancell", "ایرانسل من"),
        app("com.mobiliha.badesaba", "باد صبا"),
        standard("دوربین") { Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA) },
        standard("گالری", "عکس ها", "عکسها", "آلبوم") { category(Intent.CATEGORY_APP_GALLERY) },
        standard("ماشین حساب") { category(Intent.CATEGORY_APP_CALCULATOR) },
        standard("نقشه", "نقشه ها", "مسیریاب") { category(Intent.CATEGORY_APP_MAPS) },
        standard("تقویم") { category(Intent.CATEGORY_APP_CALENDAR) },
        standard("مخاطبین", "دفترچه تلفن") { category(Intent.CATEGORY_APP_CONTACTS) },
        standard("پیام ها", "پیامها", "پیامک", "پیامک ها", "اس ام اس") { category(Intent.CATEGORY_APP_MESSAGING) },
        standard("مرورگر", "اینترنت") { category(Intent.CATEGORY_APP_BROWSER) },
        standard("ایمیل") { category(Intent.CATEGORY_APP_EMAIL) },
        standard("موسیقی", "موزیک", "آهنگ ها") { category(Intent.CATEGORY_APP_MUSIC) },
        standard("تلفن", "شماره گیر") { Intent(Intent.ACTION_DIAL) },
        standard("ساعت", "زنگ ها", "آلارم") { Intent(AlarmClock.ACTION_SHOW_ALARMS) },
        standard("تنظیمات", "ستینگ") { Intent(Settings.ACTION_SETTINGS) },
    )

    private val byName: Map<String, KnownApp> =
        apps.flatMap { app -> app.names.map { PersianText.key(it) to app } }.toMap()

    fun find(spoken: String): KnownApp? {
        val key = PersianText.key(spoken)
        return byName[key] ?: byName[key.removePrefix("برنامه")]
    }

    fun namesOf(packageName: String): List<String> =
        apps.filter { packageName in it.packages }.flatMap { it.names }
}
