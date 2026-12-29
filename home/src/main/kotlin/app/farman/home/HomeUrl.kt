package app.farman.home

import java.net.Inet6Address
import java.net.InetAddress
import java.net.MalformedURLException
import java.net.URI
import java.net.URISyntaxException
import java.net.URL

/** Something the user can read and act on; [message] is Persian. */
internal class HomeException(override val message: String) : Exception(message)

/** Every request of this module goes through here, so that nothing is ever sent in clear text over the internet. */
internal object HomeUrl {
    /** @throws HomeException if [text] is no usable address or would expose the request. */
    fun parse(text: String): URL {
        val url = try {
            // URI is strict about the syntax, but gives no host for names with an underscore; URL does.
            URL(URI(text.trim().replace(" ", "%20")).toASCIIString())
        } catch (_: URISyntaxException) {
            throw HomeException(INVALID)
        } catch (_: MalformedURLException) {
            throw HomeException(INVALID)
        }
        if (url.protocol != "http" && url.protocol != "https" || url.host.isEmpty()) throw HomeException(INVALID)
        if (url.userInfo != null) {
            throw HomeException("نام کاربری و رمز را داخل آدرس ننویس.")
        }
        if (url.protocol == "http" && !isLocal(url.host)) {
            throw HomeException(
                "این آدرس بیرون از شبکهٔ خانه است و با http اطلاعاتش، از جمله توکن، در راه خوانده می‌شود. " +
                    "آدرس را با https وارد کنید.",
            )
        }
        return url
    }

    /** What people type: "192.168.1.5:8123", "http://homeassistant.local:8123/", with or without "/api", or copied from the browser. */
    fun homeAssistantBase(text: String): String {
        val typed = text.trim()
        val full = when {
            "://" in typed -> typed
            else -> {
                val host = try {
                    URL("http://$typed").host
                } catch (_: MalformedURLException) {
                    throw HomeException(INVALID)
                }
                (if (isLocal(host)) "http://" else "https://") + typed
            }
        }
        val url = parse(full)
        // A path is kept, because a proxy may serve Home Assistant under one, but not that of a page inside it.
        val page = url.path.trimStart('/').substringBefore('/')
        val path = if (PAGES.matches(page)) "" else url.path.trimEnd('/').removeSuffix("/api").trimEnd('/')
        return "${url.protocol.lowercase()}://${url.authority}$path"
    }

    /** Decides without a name lookup, so that nothing depends on what a foreign network's DNS answers. */
    fun isLocal(host: String): Boolean {
        val name = host.lowercase().removeSuffix(".")
        if (':' in name) return isLocalIpv6(name.removeSurrounding("[", "]"))
        ipv4(name)?.let { return isLocalIpv4(it) }
        if (name.endsWith(".local")) return true
        // "0x08080808" and "134744072" have no dot either, but are public addresses in disguise.
        return '.' !in name && name.any { it in 'a'..'z' } && !name.startsWith("0x")
    }

    private fun ipv4(name: String): List<Int>? {
        val parts = name.split('.')
        // Leading zeros are read as octal by some resolvers.
        if (parts.size != 4 || parts.any { !it.matches(Regex("0|[1-9][0-9]{0,2}")) }) return null
        return parts.map { it.toInt() }.takeIf { numbers -> numbers.all { it <= 255 } }
    }

    private fun isLocalIpv4(a: List<Int>) = when (a[0]) {
        10, 127 -> true
        172 -> a[1] in 16..31
        192 -> a[1] == 168
        169 -> a[1] == 254
        else -> false
    }

    private fun isLocalIpv6(literal: String): Boolean {
        val address = try {
            InetAddress.getByName(literal) // a literal is never looked up
        } catch (_: Exception) {
            return false
        }
        val uniqueLocal = address is Inet6Address && address.address[0].toInt() and 0xFE == 0xFC
        return uniqueLocal || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address !is Inet6Address && address.isSiteLocalAddress
    }

    private val PAGES =
        Regex("(lovelace|dashboard)(-.*)?|config|profile|energy|history|logbook|map|developer-tools")
    private const val INVALID = "آدرس درست نیست. نمونه: http://192.168.1.10:8123"
}
