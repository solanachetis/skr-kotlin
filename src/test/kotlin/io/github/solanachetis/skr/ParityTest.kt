package io.github.solanachetis.skr

import com.solana.publickey.SolanaPublicKey
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import java.util.Base64
import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The answers of the official package, written by tools/parity/generate.mjs, have to be ours too. */
class ParityTest {
    private val parity = Json.parseToJsonElement(javaClass.getResource("/parity.json")!!.readText()).jsonObject
    private val now = parity.getValue("nowSeconds").jsonPrimitive.long

    private fun JsonElement.text(key: String) = jsonObject.getValue(key).jsonPrimitive.contentOrNull

    private fun cases(key: String) = parity.getValue(key).jsonArray.also { assertTrue(it.isNotEmpty()) }

    @Test
    fun `constants derive from their seeds`() = runBlocking {
        assertEquals(ANS_ROOT.base58(), nameAccount("ANS", ZERO_ADDRESS).base58())
        assertEquals(SKR_PARENT.base58(), nameAccount(".skr", ANS_ROOT).base58())
        assertEquals(parity.text("nameHouse"), skrNameHouse().base58())
    }

    @Test
    fun `names give the same label and the same account`() = runBlocking {
        for (case in cases("names")) {
            val input = case.text("input")!!
            val refused = "kotlinRefuses" in case.jsonObject
            assertEquals(case.text("label").takeUnless { refused }, runCatching { normalizeSkrName(input) }.getOrNull(), "label of '$input'")
            assertEquals(case.text("address").takeUnless { refused }, runCatching { skrNameAccount(input) }.getOrNull()?.base58(), "account of '$input'")
        }
    }

    @Test
    fun `every character has the same lowercase`() {
        val official = parity.getValue("lowercase").jsonObject
        val differences = (0..0x10FFFF).filter { it !in 0xD800..0xDFFF && it != 0x3A3 }.mapNotNull { code ->
            val char = String(Character.toChars(code))
            val expected = official[code.toString(16)]?.jsonPrimitive?.contentOrNull ?: char
            // A letter newer than this Java is left as it is.
            if (char.lowercase() == expected || Character.getType(code) == Character.UNASSIGNED.toInt()) null else code.toString(16)
        }
        assertEquals(emptyList(), differences)
    }

    @Test
    fun `the phone language changes nothing`() {
        val before = Locale.getDefault()
        try {
            for (language in listOf("tr-TR", "az-AZ", "lt-LT", "ar-SA")) {
                Locale.setDefault(Locale.forLanguageTag(language))
                assertEquals("iris", normalizeSkrName("IRIS.SKR"))
                for (case in cases("names")) {
                    val label = case.text("label").takeUnless { "kotlinRefuses" in case.jsonObject }
                    assertEquals(label, runCatching { normalizeSkrName(case.text("input")!!) }.getOrNull())
                }
            }
        } finally {
            Locale.setDefault(before)
        }
    }

    @Test
    fun `wallets and wrapped names give the same accounts`() = runBlocking {
        for (case in cases("wallets")) {
            assertEquals(case.text("mainDomain"), mainDomainAccount(SolanaPublicKey.from(case.text("wallet")!!)).base58())
        }
        for (case in cases("wrapped")) {
            assertEquals(case.text("nftRecord"), nftRecord(SolanaPublicKey.from(case.text("nameAccount")!!)).base58())
        }
    }

    @Test
    fun `resolving gives the same answer or the stricter one listed`() = compare("resolve") { accounts, case ->
        resolveSkrDomain(accounts, case.text("name")!!, now)?.let {
            mapOf("kind" to "domain", "owner" to it.owner.base58(), "nameAccount" to it.nameAccount.base58(), "expiresAt" to it.expiresAt?.toString())
        }
    }

    @Test
    fun `the primary name is the same or the stricter answer listed`() = compare("primary") { accounts, case ->
        getPrimarySkrDomain(accounts, SolanaPublicKey.from(case.text("wallet")!!), now)?.let { mapOf("kind" to "name", "name" to it.name) }
    }

    private fun compare(key: String, ask: suspend (SkrAccountReader, JsonElement) -> Map<String, String?>?) = runBlocking {
        for (case in cases(key)) {
            val answer = try {
                ask(reader(case.jsonObject.getValue("accounts").jsonObject), case) ?: mapOf("kind" to "none")
            } catch (e: WrappedSkrNameException) {
                mapOf("kind" to "wrapped")
            } catch (e: IllegalArgumentException) {
                mapOf("kind" to "error")
            }
            val expected = (case.jsonObject["kotlin"] ?: case.jsonObject.getValue("official")).jsonObject
            assertEquals(expected.mapValues { it.value.jsonPrimitive.contentOrNull }, answer, case.text("title"))
        }
    }

    private fun reader(accounts: JsonObject) = SkrAccountReader { address ->
        accounts[address.base58()]?.takeIf { it !is JsonNull }?.let {
            SkrAccount(SolanaPublicKey.from(it.text("owner")!!), it.jsonObject.getValue("executable").jsonPrimitive.boolean, Base64.getDecoder().decode(it.text("data")))
        }
    }
}
