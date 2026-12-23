package io.github.solanachetis.skr

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Reads mainnet, only when asked: `SKR_LIVE_NAME=yourname.skr ./gradlew test --tests '*LiveTest'`. Signs nothing. */
class LiveTest {
    @Test
    fun `a real name resolves both ways`() {
        val name = System.getenv("SKR_LIVE_NAME")
        if (name.isNullOrBlank()) return println("LiveTest: not run, SKR_LIVE_NAME is not set")
        runBlocking {
            val mainnet = HttpSkrAccountReader("https://api.mainnet-beta.solana.com")
            val domain = assertNotNull(resolveSkrDomain(mainnet, name), "the name does not resolve")
            val primary = getPrimarySkrDomain(mainnet, domain.owner)
            println("LiveTest: resolved. Expires: ${domain.expiresAt ?: "never"}. Primary name of its owner: ${if (primary == null) "none" else if (primary.name == domain.name) "this one" else "another one"}")
            assertTrue(primary == null || primary.owner sameAs domain.owner)
            assertNull(resolveSkrDomain(mainnet, "skr-kotlin-test-not-registered-7f3a9c"))
        }
    }
}
