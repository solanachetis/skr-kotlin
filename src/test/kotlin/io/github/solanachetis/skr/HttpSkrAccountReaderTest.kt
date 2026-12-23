package io.github.solanachetis.skr

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class HttpSkrAccountReaderTest {
    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply { executor = threads; start() }
    private val url = "http://127.0.0.1:${server.address.port}/?api-key=SECRET"
    private var asked = ""

    @AfterTest
    fun stop() {
        server.stop(0)
        threads.shutdownNow()
    }

    private fun answer(handler: (HttpExchange) -> Unit) {
        server.createContext("/") { exchange ->
            asked = exchange.requestBody.readBytes().decodeToString()
            runCatching { handler(exchange) }
            exchange.close()
        }
    }

    private fun answer(status: Int, body: String) = answer {
        it.sendResponseHeaders(status, body.length.toLong().takeIf { n -> n > 0 } ?: -1)
        it.responseBody.write(body.encodeToByteArray())
    }

    private fun read(timeoutMillis: Long = 5_000) = runBlocking { HttpSkrAccountReader(url, timeoutMillis).read(SKR_PARENT) }

    private fun value(json: String) = """{"jsonrpc":"2.0","id":1,"result":{"context":{"slot":1},"value":$json}}"""

    private val good = """{"data":["AQID","base64"],"executable":false,"lamports":1,"owner":"${ANS_PROGRAM.base58()}","space":3}"""

    @Test
    fun `reads an account and asks for confirmed data`() {
        answer(200, value(good))
        val account = assertNotNull(read())
        assertContentEquals(byteArrayOf(1, 2, 3), account.data)
        assertEquals(ANS_PROGRAM.base58(), account.owner.base58())
        assertFalse(account.executable)
        for (part in listOf("\"getAccountInfo\"", SKR_PARENT.base58(), "\"base64\"", "\"confirmed\"")) assertTrue(part in asked, asked)
    }

    @Test
    fun `an account that does not exist is null`() {
        answer(200, value("null"))
        assertNull(read())
    }

    @Test
    fun `everything else is an exception never null and never shows the key`() {
        val replies = listOf(
            200 to "", 200 to "null", 200 to "[]", 200 to "<html>", 200 to "{}", 200 to """{"result":null}""", 200 to """{"result":{}}""",
            200 to """{"error":{"code":-32005,"message":"SECRET"}}""", 200 to """{"error":"SECRET"}""", 200 to "[".repeat(100_000),
            200 to value("{}"), 200 to value("[]"), 200 to value(good.replace("base64", "base58")), 200 to value(good.replace("AQID", "%%")),
            200 to value(good.replace(ANS_PROGRAM.base58(), "abc")), 200 to value(good.replace("\"executable\":false,", "")),
            200 to value(good) + " ".repeat(300_000),
            301 to value("null"), 403 to "SECRET", 429 to "", 500 to value("null"), 503 to "",
        )
        var current = 0 to ""
        answer { exchange ->
            exchange.responseHeaders.add("Location", url)
            exchange.sendResponseHeaders(current.first, 0)
            exchange.responseBody.write(current.second.encodeToByteArray())
        }
        for (reply in replies) {
            current = reply
            val e = assertFailsWith<SkrReadException>("${reply.first} ${reply.second.take(60)}") { read() }
            assertFalse("SECRET" in e.stackTraceToString(), e.stackTraceToString())
            assertEquals(reply.first == 429, e.rateLimited)
        }
    }

    @Test
    fun `a closed server is an exception without the address`() {
        server.stop(0)
        assertFalse("SECRET" in assertFailsWith<SkrReadException> { read() }.stackTraceToString())
    }

    @Test
    fun `a silent server and one that trickles are given up on`() {
        var trickle = false
        answer {
            if (trickle) {
                it.sendResponseHeaders(200, 0)
                repeat(100) { _ -> it.responseBody.write(32); it.responseBody.flush(); Thread.sleep(100) }
            } else Thread.sleep(10_000)
        }
        for (mode in listOf(false, true)) {
            trickle = mode
            val start = System.nanoTime()
            assertFailsWith<SkrReadException> { read(timeoutMillis = 500) }
            val millis = (System.nanoTime() - start) / 1_000_000
            assertTrue(millis < 3_000, "trickle=$mode: $millis ms")
        }
    }

    @Test
    fun `cancelling stops the wait and stays a cancellation`() = runBlocking {
        answer { Thread.sleep(10_000) }
        val reading = async(Dispatchers.Default) { HttpSkrAccountReader(url).read(SKR_PARENT) }
        delay(500)
        val start = System.nanoTime()
        reading.cancelAndJoin()
        assertTrue((System.nanoTime() - start) / 1_000_000 < 3_000)
        assertFailsWith<CancellationException> { reading.await() }
        Unit
    }

    /** Headers and a few bytes, then nothing. */
    private fun answerThenFreeze() = answer {
        it.sendResponseHeaders(200, 0)
        it.responseBody.write("{".encodeToByteArray())
        it.responseBody.flush()
        Thread.sleep(10_000)
    }

    @Test
    fun `cancelling in the middle of a reply does not wait for the server`() = runBlocking {
        answerThenFreeze()
        val reading = async(Dispatchers.Default) { HttpSkrAccountReader(url, timeoutMillis = 5_000).read(SKR_PARENT) }
        delay(500)
        val start = System.nanoTime()
        reading.cancelAndJoin()
        val millis = (System.nanoTime() - start) / 1_000_000
        assertTrue(millis < 1_000, "$millis ms")
    }

    @Test
    fun `the time limit holds when the reply freezes in the middle`() {
        answer {
            Thread.sleep(1_500)
            it.sendResponseHeaders(200, 0)
            it.responseBody.write("{".encodeToByteArray())
            it.responseBody.flush()
            Thread.sleep(10_000)
        }
        val start = System.nanoTime()
        assertFailsWith<SkrReadException> { read(timeoutMillis = 2_000) }
        val millis = (System.nanoTime() - start) / 1_000_000
        assertTrue(millis < 2_900, "$millis ms")
    }

    @Test
    fun `the limit of the caller is a cancellation and not a read failure`() {
        answerThenFreeze()
        assertFailsWith<CancellationException> {
            runBlocking { withTimeout(300) { HttpSkrAccountReader(url).read(SKR_PARENT) } }
        }
    }

    @Test
    fun `only https is accepted except on this machine`() {
        for (bad in listOf("http://example.com", "ftp://example.com", "example.com", "", "https://", "not a url", "http://localhost.example.com", "https://example.com:99999", "https://example.com:0")) {
            assertFailsWith<IllegalArgumentException>(bad) { HttpSkrAccountReader(bad) }
        }
        HttpSkrAccountReader("https://example.com/?api-key=1")
        HttpSkrAccountReader("HTTPS://example.com:8899")
        assertFailsWith<IllegalArgumentException> { HttpSkrAccountReader("https://example.com", timeoutMillis = 0) }
    }
}
