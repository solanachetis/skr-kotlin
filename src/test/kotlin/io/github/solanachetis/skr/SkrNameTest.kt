package io.github.solanachetis.skr

import com.solana.publickey.SolanaPublicKey
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class SkrNameTest {
    @Test
    fun `broken text is refused instead of being replaced`() {
        for (broken in listOf("al\uD83Dice", "alice\uD83D", "\uDE00alice", "\uDE00\uD83D")) {
            assertFailsWith<IllegalArgumentException> { normalizeSkrName(broken) }
        }
        assertEquals("\uD83D\uDE00", normalizeSkrName("\uD83D\uDE00.skr"))
    }

    @Test
    fun `capital sigma is refused small ones are kept as written`() {
        assertFailsWith<IllegalArgumentException> { normalizeSkrName("\u039F\u0394\u039F\u03A3") }
        assertEquals("\u03BF\u03B4\u03BF\u03C2", normalizeSkrName("\u03BF\u03B4\u03BF\u03C2.skr"))
        assertEquals("\u03BF\u03B4\u03BF\u03C3", normalizeSkrName("\u03BF\u03B4\u03BF\u03C3.skr"))
    }

    @Test
    fun `look-alike characters are told apart`() {
        assertTrue(isPlain("alice-2_b"))
        for (label in listOf("\u0430lice", "alic\u00e9", "ali ce", "\u200balice", "\uD83D\uDE00")) assertFalse(isPlain(label), label)
    }

    @Test
    fun `a failure to read is never an answer`() {
        val down = SkrAccountReader { throw SkrReadException("down") }
        assertFailsWith<SkrReadException> { runBlocking { resolveSkrDomain(down, "alice") } }
        assertFailsWith<SkrReadException> { runBlocking { getPrimarySkrDomain(down, SKR_PARENT) } }
    }

    @Test
    fun `bad input never reaches the server`() {
        val never = SkrAccountReader { error("asked the server") }
        assertFailsWith<IllegalArgumentException> { runBlocking { resolveSkrDomain(never, "alice.sol") } }
        assertFailsWith<IllegalArgumentException> { runBlocking { resolveSkrDomain(never, "alice", nowSeconds = -1) } }
    }

    @Test
    fun `the Solana library refuses an address of the wrong length`() {
        for (size in listOf(0, 2, 31, 33)) assertFailsWith<IllegalArgumentException> { SolanaPublicKey(ByteArray(size)) }
        for (text in listOf("abc", "1", "")) assertFailsWith<IllegalArgumentException>(text) { SolanaPublicKey.from(text) }
    }

    @Test
    fun `two equal answers are equal`() {
        fun domain(name: String = "alice.skr", owner: Byte = 1, account: Byte = 2, expiresAt: ULong? = null) =
            SkrDomain(name, SolanaPublicKey(ByteArray(32) { owner }), SolanaPublicKey(ByteArray(32) { account }), expiresAt)
        assertEquals(domain(), domain())
        assertEquals(domain().hashCode(), domain().hashCode())
        for (other in listOf(domain(name = "bob.skr"), domain(owner = 3), domain(account = 3), domain(expiresAt = 5uL))) assertNotEquals(domain(), other)
    }
}
