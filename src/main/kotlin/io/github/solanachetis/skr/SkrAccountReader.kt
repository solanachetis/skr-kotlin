package io.github.solanachetis.skr

import com.solana.publickey.SolanaPublicKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import kotlin.io.encoding.Base64

/** An account as the server describes it: the program it belongs to, and its bytes. */
public class SkrAccount(
    public val owner: SolanaPublicKey,
    public val executable: Boolean,
    public val data: ByteArray,
)

/**
 * Reads one account of Solana **mainnet**, the only network where `.skr` names exist. Use [HttpSkrAccountReader], or
 * write your own on top of the Solana client your app already has.
 *
 * [read] returns null only when the server says that the account does not exist. For every other problem it has to throw,
 * best a [SkrReadException]: a null would tell the user that the name is free or gone.
 */
public fun interface SkrAccountReader {
    public suspend fun read(address: SolanaPublicKey): SkrAccount?
}

/**
 * The server could not be reached, refused, or answered something unexpected: whether the name exists is unknown.
 * [rateLimited]: it asked to slow down (HTTP 429). The message never holds the server's address, which may carry a key.
 */
public class SkrReadException(message: String, public val rateLimited: Boolean = false) : Exception(message)

/**
 * Reads accounts from the Solana RPC server at [rpcUrl], which has to serve mainnet. It must be `https`: over plain
 * `http`, anyone on the network could answer with their own address. (`http` to this same machine is allowed, for tests.)
 *
 * Each read asks for "confirmed" data and gives up after [timeoutMillis]. Cancelling the coroutine stops the wait at once.
 * Solana's public server limits how often an app may ask: use your own server in a published app, and keep secret keys
 * out of the app, where anyone can read them.
 */
public class HttpSkrAccountReader(rpcUrl: String, private val timeoutMillis: Long = 10_000) : SkrAccountReader {
    private val url = runCatching { URI(rpcUrl) }.getOrNull()
        ?.takeIf { it.host != null && (it.port == -1 || it.port in 1..65535) }
        ?.takeIf { it.scheme.equals("https", ignoreCase = true) || it.scheme.equals("http", ignoreCase = true) && it.host in THIS_MACHINE }
        ?.let { runCatching { it.toURL() }.getOrNull() }
        ?: throw IllegalArgumentException("rpcUrl must be an https address")

    init {
        require(timeoutMillis in 1..MAX_TIMEOUT_MILLIS) { "timeoutMillis must be between 1 and $MAX_TIMEOUT_MILLIS" }
    }

    override suspend fun read(address: SolanaPublicKey): SkrAccount? {
        val question = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "getAccountInfo")
            putJsonArray("params") {
                add(address.base58())
                add(buildJsonObject { put("encoding", "base64"); put("commitment", "confirmed") })
            }
        }.toString()
        val (status, body) = withTimeoutOrNull(timeoutMillis) { post(question) } ?: throw SkrReadException(TOO_LONG)
        return parse(status, body)
    }

    /**
     * Nothing can interrupt a blocked HttpURLConnection for sure: even disconnect() may wait for the read under way. So
     * the exchange runs on its own, and the caller stops waiting for it at once when time is up or it is cancelled. What
     * is left behind ends by itself, at its next byte or at its own time limit.
     */
    private suspend fun post(question: String): Pair<Int, String> {
        val connection = url.openConnection() as HttpURLConnection
        val exchange = background.async { exchange(connection, question) }
        try {
            return exchange.await()
        } catch (e: CancellationException) {
            exchange.cancel()
            background.launch { connection.disconnect() }
            throw e
        }
    }

    private fun CoroutineScope.exchange(connection: HttpURLConnection, question: String): Pair<Int, String> {
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.instanceFollowRedirects = false
            connection.connectTimeout = timeoutMillis.toInt()
            connection.readTimeout = timeoutMillis.toInt()
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(question.encodeToByteArray()) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val body = ByteArrayOutputStream()
            stream?.use {
                val buffer = ByteArray(4096)
                while (true) {
                    val count = it.read(buffer)
                    ensureActive()
                    if (count < 0) break
                    body.write(buffer, 0, count)
                    if (body.size() > MAX_REPLY_BYTES) throw SkrReadException("the server's reply is too large")
                }
            }
            return status to body.toByteArray().decodeToString()
        } catch (e: SocketTimeoutException) {
            throw SkrReadException(TOO_LONG)
        } catch (e: IOException) { // its message can hold the whole URL: neither copied nor kept as the cause
            throw SkrReadException("network error (${e.javaClass.simpleName})")
        }
    }

    private companion object {
        val background = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        const val TOO_LONG = "the server took too long"
        val THIS_MACHINE = setOf("localhost", "127.0.0.1", "[::1]")
        const val MAX_TIMEOUT_MILLIS = 120_000L

        // A name account is under 1 KB.
        const val MAX_REPLY_BYTES = 256 * 1024

        fun parse(status: Int, body: String): SkrAccount? {
            if (status == 429) throw SkrReadException("the server asks to slow down (HTTP 429)", rateLimited = true)
            // runCatching also holds back the StackOverflowError of absurdly nested JSON.
            val reply = runCatching { Json.parseToJsonElement(body) }.getOrNull() as? JsonObject
                ?: throw SkrReadException("the server did not answer with JSON (HTTP $status)")
            val error = reply["error"]
            if (error != null && error !is JsonNull) {
                val code = ((error as? JsonObject)?.get("code") as? JsonPrimitive)?.intOrNull
                throw SkrReadException("the server answered with error $code", rateLimited = code == 429)
            }
            if (status !in 200..299) throw SkrReadException("the server answered HTTP $status")
            // An account that does not exist is an explicit null. A missing "value" is a broken reply, not an answer.
            val value = (reply["result"] as? JsonObject)?.get("value") ?: unexpected()
            if (value is JsonNull) return null
            return runCatching {
                val account = value as JsonObject
                val data = account["data"] as JsonArray
                require((data[1] as JsonPrimitive).content == "base64")
                SkrAccount(
                    owner = SolanaPublicKey.from((account["owner"] as JsonPrimitive).content),
                    executable = (account["executable"] as JsonPrimitive).booleanOrNull!!,
                    data = Base64.decode((data[0] as JsonPrimitive).content),
                )
            }.getOrNull() ?: unexpected()
        }

        fun unexpected(): Nothing = throw SkrReadException("the server's reply is not the one expected")
    }
}
