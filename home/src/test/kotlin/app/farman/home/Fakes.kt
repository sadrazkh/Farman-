package app.farman.home

import app.farman.core.IrFrame
import java.io.Closeable
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

internal class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String) {
    val token get() = headers["authorization"]
    override fun toString() = "$method $path $body".trim()
}

internal class Reply(
    val status: Int = 200,
    val body: String = "",
    val location: String? = null,
    val type: String = "application/json",
)

/** For tests in which every request is answered, however busy the computer is. */
internal val PATIENT = HttpClient(10_000, 20_000)

/** For tests in which the answer never comes. */
internal val IMPATIENT = HttpClient(10_000, 700)

/** Ends the connection without an answer. */
internal class HangUp : RuntimeException()

/** A tiny HTTP server on 127.0.0.1; https with a server socket made for it. */
internal class TestServer(
    private val socket: ServerSocket = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1")),
    private val answer: (Request) -> Reply?,
) : Closeable {
    val requests = CopyOnWriteArrayList<Request>()
    val port get() = socket.localPort
    val url get() = "http://127.0.0.1:$port"

    private val open = CopyOnWriteArrayList<Socket>()

    init {
        thread(isDaemon = true) {
            while (!socket.isClosed) {
                val client = try { socket.accept() } catch (_: Exception) { break }
                open += client
                thread(isDaemon = true) {
                    try {
                        serve(client)
                    } catch (_: IOException) { // the client left, or refused our certificate
                        client.close()
                    }
                }
            }
        }
    }

    private fun serve(client: Socket) {
        val input = client.getInputStream()
        fun line(): String {
            val text = StringBuilder()
            while (true) {
                val c = input.read()
                if (c < 0 || c == '\n'.code) return text.toString().trimEnd('\r')
                text.append(c.toChar())
            }
        }
        val first = input.read()
        if (first !in 'A'.code..'Z'.code) { // not HTTP, e.g. the beginning of a TLS handshake
            client.getOutputStream().write("HTTP/1.1 400 Bad Request\r\nConnection: close\r\n\r\n".toByteArray())
            return client.close()
        }
        val (method, path) = (first.toChar() + line()).split(' ').also { if (it.size < 2) return client.close() }
        val headers = generateSequence { line().ifEmpty { null } }
            .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
        val body = ByteArray(headers["content-length"]?.toInt() ?: 0).also { java.io.DataInputStream(input).readFully(it) }
        val request = Request(method, path, headers, String(body))
        requests += request
        val reply = try {
            answer(request) ?: return // never answers
        } catch (_: HangUp) {
            return client.close()
        }
        val bytes = reply.body.toByteArray()
        val location = reply.location?.let { "Location: $it\r\n" }.orEmpty()
        client.getOutputStream().apply {
            write("HTTP/1.1 ${reply.status} X\r\n${location}Content-Type: ${reply.type}\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes)
            flush()
        }
        client.close()
    }

    override fun close() {
        socket.close()
        open.forEach { it.close() }
    }
}

internal class FakeTransmitter(override var available: Boolean = true) : IrTransmitter {
    val sent = mutableListOf<IrFrame>()
    var works = true
    var carriers = 30_000..60_000

    override fun accepts(carrierHz: Int) = carrierHz in carriers

    override fun transmit(frame: IrFrame): Boolean {
        if (works) sent += frame
        return works
    }
}

/** Reversible and recognisable; [keyLost] is what happens after a restore on another phone. */
internal class FakeCipher : TokenCipher {
    var keyLost = false
    override fun encrypt(plain: String) = "enc:" + plain.reversed()
    override fun decrypt(encrypted: String) = if (keyLost) null else encrypted.removePrefix("enc:").reversed()
}

/** Exact 1.0, one containing the other 0.85, sharing a word 0.7. */
internal val testRank: NameRanker = { query, names ->
    names.mapIndexedNotNull { i, name ->
        when {
            name == query -> i to 1.0
            name.contains(query) || query.contains(name) -> i to 0.85
            name.split(' ').any { it in query.split(' ') } -> i to 0.7
            else -> null
        }
    }.sortedByDescending { it.second }
}
