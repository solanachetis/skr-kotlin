package io.github.solanachetis.skr

import kotlinx.coroutines.runBlocking

/**
 * Runs the tests that need no server with Android's own Java classes, whose text rules differ from a computer's.
 * With a name as argument, also reads it on mainnet. See tools/android/run.sh.
 */
internal object OnAndroid {
    @JvmStatic
    fun main(args: Array<String>) {
        var failed = 0
        for (test in listOf(ParityTest(), SkrNameTest())) {
            for (method in test.javaClass.declaredMethods.filter { m -> m.annotations.any { it.annotationClass.java.simpleName == "Test" } }) {
                val problem = runCatching { method.invoke(test) }.exceptionOrNull()
                if (problem != null) failed++
                println("${if (problem == null) "ok    " else "FAILED"} ${method.name} ${problem?.cause ?: problem ?: ""}".take(600))
            }
        }
        args.firstOrNull()?.let { name ->
            val problem = runCatching { runBlocking { readOnline(name) } }.exceptionOrNull()
            if (problem != null) failed++
            println(if (problem == null) "ok     online read" else "FAILED online read $problem")
        }
        println(if (failed == 0) "ON ANDROID: ALL OK" else "ON ANDROID: $failed FAILED")
    }

    /** Prints no address. */
    private suspend fun readOnline(name: String) {
        val mainnet = HttpSkrAccountReader("https://api.mainnet-beta.solana.com")
        val start = System.nanoTime()
        val domain = checkNotNull(resolveSkrDomain(mainnet, name)) { "the name does not resolve" }
        val primary = getPrimarySkrDomain(mainnet, domain.owner)
        check(resolveSkrDomain(mainnet, "skr-kotlin-test-not-registered-7f3a9c") == null) { "an unknown name resolves" }
        val answer = if (primary == null) "none" else if (primary.name == domain.name) "this one" else "another one"
        println("online: expires ${domain.expiresAt ?: "never"}, primary name of its owner: $answer, ${(System.nanoTime() - start) / 1_000_000} ms")
    }
}
