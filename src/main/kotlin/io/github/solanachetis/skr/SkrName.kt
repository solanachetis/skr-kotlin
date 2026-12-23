package io.github.solanachetis.skr

internal const val SKR_SUFFIX = ".skr"

/**
 * The bare lowercase label of a `.skr` name: `"Alice.skr"` and `" alice "` both give `"alice"`.
 *
 * Throws [IllegalArgumentException] for anything that is not one single `.skr` label: nothing at all, subdomains, other
 * endings such as `.sol`, doubled ones such as `"alice.skr.skr"`, and broken text (half of a surrogate pair).
 *
 * The Greek capital sigma is refused too. Its lowercase depends on the letters around it, by rules that Java, Android and
 * JavaScript do not share, so the same input could lead to different owners. In lowercase, `σ` and `ς` are both fine.
 */
public fun normalizeSkrName(input: String): String {
    require(CAPITAL_SIGMA !in input) { "write the Greek letter sigma of a .skr name in lowercase" }
    // String.lowercase() does not depend on the phone's language: "IRIS" gives "iris" on a Turkish phone too.
    val label = input.trim { it in JS_WHITESPACE }.lowercase().removeSuffix(SKR_SUFFIX)
    require(label.isNotEmpty()) { "a .skr name must not be empty" }
    require('.' !in label) { "a .skr name must be one single label, without other dots" }
    require(label.isWellFormed()) { "a .skr name must be valid Unicode text" }
    return label
}

/**
 * Whether [label] holds only `a` to `z`, `0` to `9`, `-` and `_`.
 *
 * When it does not, another name can look the same on screen: the Cyrillic `а` and the Latin `a` make two different
 * names, with two different owners. Show a warning before anyone sends money to such a name.
 */
internal fun isPlain(label: String): Boolean = label.all { it in 'a'..'z' || it in '0'..'9' || it == '-' || it == '_' }

private const val CAPITAL_SIGMA = '\u03A3'

// What JavaScript's trim() removes. Kotlin's own trim() has a slightly different list, which would give other names.
private const val JS_WHITESPACE =
    "\t\n\u000B\u000C\r \u00A0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF"

private fun String.isWellFormed(): Boolean {
    var i = 0
    while (i < length) {
        if (this[i].isLowSurrogate()) return false
        if (this[i].isHighSurrogate() && !(++i < length && this[i].isLowSurrogate())) return false
        i++
    }
    return true
}
