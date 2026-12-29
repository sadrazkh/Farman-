package app.farman.home

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.SSLException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class HttpResponse(val status: Int, val body: String)

internal class HttpClient(private val connectTimeoutMs: Int = 4_000, private val readTimeoutMs: Int = 12_000) {
    /**
     * Redirects are followed only for a GET without [token], and only within the same server; every other redirect is
     * returned as an error, so a token can never travel to another host.
     *
     * @throws HomeException with a Persian explanation if there is no answer.
     */
    suspend fun send(url: URL, method: String, token: String? = null, json: String? = null): HttpResponse =
        withContext(Dispatchers.IO) {
            var target = url
            repeat(MAX_REDIRECTS + 1) {
                val (response, location) = exchange(target, method, token, json)
                if (response.status !in REDIRECTS || location == null) return@withContext response
                val next = try {
                    HomeUrl.parse(target.toURI().resolve(location).toString())
                } catch (_: IllegalArgumentException) {
                    throw HomeException(REDIRECTED)
                }
                if (method != "GET" || token != null || !sameServer(target, next)) throw HomeException(REDIRECTED)
                target = next
            }
            throw HomeException(REDIRECTED)
        }

    private fun exchange(url: URL, method: String, token: String?, json: String?): Pair<HttpResponse, String?> {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = connectTimeoutMs
            connection.readTimeout = readTimeoutMs
            connection.useCaches = false
            connection.requestMethod = method
            // A reused connection may turn out dead, and the platform then silently sends the request twice.
            connection.setRequestProperty("Connection", "close")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            try {
                connection.doOutput = method == "POST"
                if (json != null) connection.setRequestProperty("Content-Type", "application/json")
                connection.connect()
            } catch (_: SSLException) {
                throw HomeException("گواهی امنیتی این آدرس معتبر نیست، برای همین وصل نشدم.")
            } catch (_: IOException) {
                throw HomeException(unreachable(url))
            }
            try {
                if (method == "POST") connection.outputStream.use { it.write(json.orEmpty().toByteArray()) }
                val status = connection.responseCode
                val stream = if (status >= 400) connection.errorStream else connection.inputStream
                val body = stream?.use(::readLimited).orEmpty()
                return HttpResponse(status, body) to connection.getHeaderField("Location")
            } catch (_: SocketTimeoutException) {
                throw HomeException("دستگاه وصل شد ولی به‌موقع جواب نداد؛ شاید دستور انجام شده باشد.")
            } catch (_: IOException) {
                throw HomeException("ارتباط با دستگاه وسط کار قطع شد؛ شاید دستور انجام شده باشد.")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun readLimited(stream: InputStream): String {
        val bytes = stream.readAtMost(MAX_BODY_BYTES + 1)
        if (bytes.size > MAX_BODY_BYTES) throw HomeException("جواب دستگاه بیش از اندازه بزرگ بود.")
        return String(bytes, Charsets.UTF_8)
    }

    /** InputStream.readNBytes needs Android 13. */
    private fun InputStream.readAtMost(limit: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val count = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    private fun sameServer(a: URL, b: URL) =
        a.protocol == b.protocol && a.host.equals(b.host, ignoreCase = true) && a.portOrDefault == b.portOrDefault

    private val URL.portOrDefault get() = if (port == -1) defaultPort else port

    private fun unreachable(url: URL) = if (HomeUrl.isLocal(url.host)) {
        "به دستگاه خانه وصل نشدم. گوشی باید به وای‌فای خانه وصل باشد و دستگاه روشن باشد."
    } else {
        "به آدرس خانه وصل نشدم. اینترنت گوشی و آدرس را در تنظیمات > خانه بررسی کنید."
    }

    private companion object {
        const val MAX_REDIRECTS = 3
        const val MAX_BODY_BYTES = 8 * 1024 * 1024
        val REDIRECTS = setOf(301, 302, 303, 307, 308)
        const val REDIRECTED =
            "این آدرس به جای دیگری هدایت می‌شود. آدرس نهایی را در تنظیمات > خانه وارد کنید."
    }
}
