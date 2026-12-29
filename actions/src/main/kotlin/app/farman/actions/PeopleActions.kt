package app.farman.actions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.telephony.TelephonyManager
import app.farman.core.Channel
import app.farman.core.Command
import app.farman.core.Option
import app.farman.core.Preparation
import app.farman.core.Recipient

/** Calls and messages. */
internal class PeopleActions(
    private val context: Context,
    private val rank: NameRanker,
    private val options: suspend () -> PhoneOptions,
    private val phoneBook: PhoneBook,
    private val sms: SmsGateway,
) {
    private val screens = Screens(context)
    private val permissions = PermissionGate(context)

    fun permissionNotAnswered() = permissions.notAnswered()

    suspend fun call(command: Command.Call): Preparation {
        val who = command.who
        if (who.isBlank()) return askWho("با چه کسی تماس بگیرم؟") { command.copy(who = it) }
        // Emergency calls must not wait for a permission dialog.
        val dialerOnly = who is Recipient.Number && onlyInDialer(who.digits)
        if (!dialerOnly) {
            permissions.check(
                command,
                required = contactsPermission(who),
                optional = listOf(Manifest.permission.CALL_PHONE),
                rationale =
                    if (who is Recipient.Name) "برای پیدا کردن مخاطب و گرفتن تماس، این اجازه‌ها لازم است."
                    else "برای گرفتن تماس، اجازهٔ تلفن لازم است.",
                refused = NO_CONTACTS_ACCESS,
            )?.let { return it }
        }
        return withTarget(who, forMessage = false, { command.copy(who = it) }) { target, weak -> dial(target, weak) }
    }

    private suspend fun dial(target: Target, weak: Boolean): Preparation {
        val emergency = isEmergency(target.number)
        val uri = Uri.fromParts("tel", target.number, null)
        val dialer = Intent(Intent.ACTION_DIAL, uri)
        val direct = !onlyInDialer(target.number) && permissions.has(Manifest.permission.CALL_PHONE)
        val name = target.name ?: "این شماره"
        val confirm = weak || (options().confirmCalls && !emergency)
        val summary = if (direct) "تماس با ${target.display}" else "باز کردن شماره‌گیر برای ${target.display}"
        return ready(summary, confirm) {
            when {
                direct && screens.open(Intent(Intent.ACTION_CALL, uri)) -> done("در حال تماس با $name.")
                screens.open(dialer) -> done("شماره آماده است؛ برای تماس دکمهٔ سبز را بزنید.")
                else -> failed("این دستگاه امکان تماس تلفنی ندارد.")
            }
        }
    }

    private fun onlyInDialer(number: String) = isEmergency(number) || PhoneNumbers.isServiceCode(number)

    fun isEmergency(who: Recipient) = who is Recipient.Number && isEmergency(PhoneNumbers.dialable(who.digits))

    private fun isEmergency(number: String): Boolean {
        if (PhoneNumbers.isEmergency(number)) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        return try {
            context.getSystemService(TelephonyManager::class.java)?.isEmergencyNumber(number) == true
        } catch (_: RuntimeException) {
            false // no telephony on this device
        }
    }

    suspend fun message(command: Command.SendMessage): Preparation {
        val who = command.who
        if (who.isBlank()) return askWho("پیام را برای چه کسی بفرستم؟") { command.copy(who = it) }
        val isSms = command.channel == Channel.SMS
        permissions.check(
            command,
            required = contactsPermission(who),
            optional = if (isSms) listOf(Manifest.permission.SEND_SMS) else emptyList(),
            rationale = when {
                !isSms -> "برای پیدا کردن شمارهٔ مخاطب، اجازهٔ خواندن مخاطبین لازم است."
                who is Recipient.Name -> "برای پیدا کردن مخاطب و فرستادن پیامک، این اجازه‌ها لازم است."
                else -> "برای فرستادن پیامک، اجازهٔ پیامک لازم است."
            },
            refused = NO_CONTACTS_ACCESS,
        )?.let { return it }
        return withTarget(who, forMessage = true, { command.copy(who = it) }) { target, weak ->
            val body = command.body?.trim().orEmpty()
            when {
                body.isEmpty() -> Preparation.NeedsInput("متن پیام برای ${target.name ?: target.display} چیست؟") {
                    command.copy(body = it)
                }
                isSms -> sendSms(target, body)
                else -> openChat(target, body, command.channel, weak)
            }
        }
    }

    private fun sendSms(target: Target, body: String): Preparation {
        val name = target.name ?: target.display
        if (!permissions.has(Manifest.permission.SEND_SMS)) {
            val compose = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", target.number, null))
                .putExtra("sms_body", body)
            return ready("باز کردن برنامهٔ پیامک برای ${target.display}: «$body»", needsConfirmation = true) {
                if (screens.open(compose)) done("پیامک آماده است؛ خودتان دکمهٔ ارسال را بزنید.")
                else failed("برنامه‌ای برای پیامک پیدا نشد.")
            }
        }
        return ready("پیامک به ${target.display}: «$body»", needsConfirmation = true) {
            when (sms.send(target.number, body)) {
                SmsOutcome.SENT -> done("پیامک برای $name فرستاده شد.")
                SmsOutcome.NO_SIM -> failed("پیامک فرستاده نشد؛ سیم‌کارتی در گوشی نیست.")
                SmsOutcome.NO_SERVICE -> failed("پیامک فرستاده نشد؛ گوشی آنتن ندارد.")
                SmsOutcome.RADIO_OFF -> failed("پیامک فرستاده نشد؛ حالت هواپیما را خاموش کنید.")
                SmsOutcome.BLOCKED -> failed("گوشی اجازهٔ فرستادن این پیامک را نداد.")
                SmsOutcome.FAILED -> failed("پیامک فرستاده نشد؛ آنتن و اعتبار سیم‌کارت را بررسی کنید.")
                SmsOutcome.PARTLY_SENT ->
                    failed("فقط بخشی از پیامک فرستاده شد؛ پیش از فرستادن دوباره، برنامهٔ پیام‌ها را ببینید.")
                SmsOutcome.NO_ANSWER ->
                    failed("معلوم نشد پیامک رفته یا نه؛ پیش از فرستادن دوباره، برنامهٔ پیام‌ها را ببینید.")
            }
        }
    }

    private fun openChat(target: Target, body: String, channel: Channel, weak: Boolean): Preparation {
        val app = if (channel == Channel.WHATSAPP) "واتساپ" else "تلگرام"
        val number = PhoneNumbers.international(target.number)
            ?: return Preparation.Failed("این شماره برای $app کامل نیست؛ شماره را با کد کشور بگویید.")
        val chat = chatIntent(channel, number, body)
            ?: return Preparation.Failed("$app روی این گوشی نصب نیست.")
        return ready("باز کردن گفت‌وگوی $app با ${target.display}: «$body»", needsConfirmation = weak) {
            if (screens.open(chat)) done("متن در $app آماده است؛ خودتان دکمهٔ ارسال را بزنید.")
            else failed("$app باز نشد.")
        }
    }

    private fun chatIntent(channel: Channel, number: String, body: String): Intent? {
        val text = Uri.encode(body)
        if (channel == Channel.WHATSAPP) {
            val app = WHATSAPP_PACKAGES.firstOrNull(screens::isInstalled) ?: return null
            return Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$number?text=$text")).setPackage(app)
        }
        // Telegram has several official and unofficial apps; all of them answer to tg: links.
        val link = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?phone=$number&text=$text"))
        return link.takeIf(screens::canOpen)
    }

    private suspend fun withTarget(
        who: Recipient,
        forMessage: Boolean,
        withRecipient: (Recipient) -> Command,
        next: suspend (Target, weak: Boolean) -> Preparation,
    ): Preparation {
        if (who is Recipient.Number) {
            if (!PhoneNumbers.isPlausible(who.digits)) return Preparation.Failed("این شماره درست نیست؛ دوباره بگویید.")
            val number = PhoneNumbers.dialable(who.digits)
            return next(Target(nameOf(number, phoneBook.people()), number), false)
        }
        val query = (who as Recipient.Name).query
        val match = matchPeople(query, phoneBook.people(), forMessage, rank)
        return when (match.targets.size) {
            0 -> Preparation.Failed("کسی به نام «$query» با شمارهٔ تلفن در مخاطبین نیست. نام دیگری یا خود شماره را بگویید.")
            1 -> next(match.targets.single(), match.weak)
            else -> {
                val names = match.targets.map { it.name }.distinct()
                val prompt = if (names.size == 1) "کدام شمارهٔ ${names.single()}؟" else "منظورتان کدام مخاطب است؟"
                val more = " همه در این فهرست جا نشدند؛ اگر نیست، لغو کنید و نام کاملش را بگویید."
                Preparation.Choose(
                    if (match.targets.size > MAX_OPTIONS) prompt + more else prompt,
                    match.targets.take(MAX_OPTIONS).map { target ->
                        Option(
                            label = target.name.orEmpty(),
                            detail = listOfNotNull(target.kind, PhoneNumbers.display(target.number)).joinToString("، "),
                            command = withRecipient(Recipient.Number(target.number)),
                        )
                    },
                )
            }
        }
    }

    private fun askWho(prompt: String, command: (Recipient) -> Command) = Preparation.NeedsInput(prompt, aboutPerson = true) { answer ->
        val isNumber = answer.none(Char::isLetter) && PhoneNumbers.isPlausible(answer)
        command(if (isNumber) Recipient.Number(PhoneNumbers.dialable(answer)) else Recipient.Name(answer.trim()))
    }

    private fun contactsPermission(who: Recipient) =
        if (who is Recipient.Name) listOf(Manifest.permission.READ_CONTACTS) else emptyList()

    private fun Recipient.isBlank() = when (this) {
        is Recipient.Name -> query.isBlank()
        is Recipient.Number -> digits.isBlank()
    }

    private companion object {
        const val MAX_OPTIONS = 8
        const val NO_CONTACTS_ACCESS =
            "بدون دسترسی به مخاطبین نمی‌توانم نام را پیدا کنم. در تنظیمات گوشی اجازه بدهید یا شماره را بگویید."
        val WHATSAPP_PACKAGES = listOf("com.whatsapp", "com.whatsapp.w4b")
    }
}
