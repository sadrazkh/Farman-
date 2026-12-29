package app.farman.home

import app.farman.core.AcBrand
import app.farman.core.AcState
import app.farman.core.ActionResult
import app.farman.core.HaEntity
import app.farman.core.HomeController
import app.farman.ir.AcProtocols

internal class DefaultHomeController(private val infrared: Infrared, private val http: HttpClient) : HomeController {
    override val hasInfrared: Boolean get() = infrared.available
    override val acBrands: List<AcBrand> = AcProtocols.all.map { it.brand }

    override suspend fun testInfrared(brandId: String, power: Boolean): ActionResult {
        infrared.problem?.let { return ActionResult(false, it) }
        val protocol = AcProtocols.byId(brandId) ?: return ActionResult(false, "این مدل کولر را نمی‌شناسم.")
        // Swing stays as it was: some units can only toggle it.
        val sent = infrared.send(protocol) { last -> AcState(power = power, swing = last?.swing ?: false) }
        return if (sent) ActionResult(true, SENT) else ActionResult(false, SEND_FAILED)
    }

    override suspend fun testHomeAssistant(url: String, token: String): ActionResult = attempt {
        HomeAssistant(http, url, token).check()
        "به هوم اسیستنت وصل شدم."
    }

    override suspend fun listEntities(url: String, token: String): List<HaEntity> = try {
        HomeAssistant(http, url, token).switchable()
    } catch (_: HomeException) {
        emptyList()
    }
}

internal const val SENT = "فرستاده شد"
internal const val SEND_FAILED = "گوشی نتوانست فرمان فروسرخ را بفرستد. دوباره امتحان کنید."
private const val INFRARED_ALTERNATIVES =
    "یک فرستندهٔ فروسرخ وای‌فای کنار کولر بگذارید و در تنظیمات > خانه، از راه هوم اسیستنت یا وب‌هوک به آن وصل شوید. " +
        "کولر بدون کنترل، کلید هوشمند لازم دارد."
internal const val NO_INFRARED = "این گوشی فرستندهٔ فروسرخ ندارد. $INFRARED_ALTERNATIVES"
internal const val WRONG_INFRARED =
    "فرستندهٔ فروسرخ این گوشی با کولرها جور نیست (۳۸ کیلوهرتز را نمی‌فرستد). $INFRARED_ALTERNATIVES"

/** [work] returns the message for success. */
internal suspend fun attempt(work: suspend () -> String): ActionResult = try {
    ActionResult(true, work())
} catch (e: HomeException) {
    ActionResult(false, e.message)
}
