package io.github.solanachetis.skr

import com.solana.publickey.SolanaPublicKey

/** A `.skr` name that is registered and has not expired. */
public class SkrDomain internal constructor(
    /** The name in its normal form, such as `alice.skr`. */
    public val name: String,
    /**
     * Who owns the name now. Usually a person's wallet, but it can be a program's account (a marketplace holding the name
     * for a sale, for example): show this address in full before anyone sends money to it.
     */
    public val owner: SolanaPublicKey,
    /** The account that holds the name. Not a wallet: never send anything to it. */
    public val nameAccount: SolanaPublicKey,
    /** Unix time in seconds at which the name expires, or null when it never does. */
    public val expiresAt: ULong?,
) {
    /**
     * False when the name has characters other than `a` to `z`, `0` to `9`, `-` and `_`. Another name may then look the
     * same on screen and belong to someone else: warn the user.
     */
    public val hasOnlyPlainCharacters: Boolean get() = isPlain(name.removeSuffix(SKR_SUFFIX))

    override fun equals(other: Any?): Boolean =
        other is SkrDomain && name == other.name && owner sameAs other.owner && nameAccount sameAs other.nameAccount && expiresAt == other.expiresAt

    override fun hashCode(): Int = 31 * name.hashCode() + owner.bytes.contentHashCode()

    override fun toString(): String = "SkrDomain($name, owner=${owner.base58()}, expiresAt=$expiresAt)"
}

/** The name is wrapped as an NFT: its account no longer says who owns it, and this library does not look further. */
public class WrappedSkrNameException : Exception("this .skr name is wrapped as an NFT, which is not supported")

/**
 * Finds who owns the `.skr` name [name], with one read. Accepts `"alice"` and `"Alice.skr"` alike.
 *
 * Returns null when the name is not registered, has expired, or when its account is not one to trust.
 * A null is an answer. "Could not find out" is not: it is an exception.
 *
 * [nowSeconds] is the Unix time used for expiry. By default it is the phone's clock, which the user can set: pass a
 * server's time when you have one.
 *
 * @throws IllegalArgumentException when [name] is not one single `.skr` label
 * @throws WrappedSkrNameException when the name is wrapped as an NFT
 * @throws SkrReadException when the server could not be read
 */
public suspend fun resolveSkrDomain(
    accounts: SkrAccountReader,
    name: String,
    nowSeconds: Long = System.currentTimeMillis() / 1000,
): SkrDomain? {
    require(nowSeconds >= 0) { "nowSeconds must not be negative" }
    val label = normalizeSkrName(name)
    val nameAccount = nameAccount(label, SKR_PARENT)
    val record = accounts.read(nameAccount)?.let(::readNameRecord) ?: return null
    if (!(record.parent sameAs SKR_PARENT) || !(record.nameClass sameAs ZERO_ADDRESS)) return null
    if (record.expiresAt != 0uL && record.expiresAt < nowSeconds.toULong()) return null
    if (record.owner sameAs ZERO_ADDRESS) return null
    if (record.owner sameAs nftRecord(nameAccount)) throw WrappedSkrNameException()
    return SkrDomain(label + SKR_SUFFIX, record.owner, nameAccount, record.expiresAt.takeIf { it != 0uL })
}

/**
 * Finds the primary `.skr` name of [wallet], such as `alice.skr`, with two reads at most.
 *
 * Returns null when the wallet has not picked one, picked a name of another kind, or no longer owns the name it picked.
 * The wallet's choice stays written when the name is given away or expires, so the name is always resolved again and its
 * owner compared with [wallet]. A wallet can own `.skr` names without having picked one: null does not mean "no names".
 *
 * [nowSeconds]: see [resolveSkrDomain].
 *
 * @throws SkrReadException when the server could not be read
 */
public suspend fun getPrimarySkrDomain(
    accounts: SkrAccountReader,
    wallet: SolanaPublicKey,
    nowSeconds: Long = System.currentTimeMillis() / 1000,
): SkrDomain? {
    require(nowSeconds >= 0) { "nowSeconds must not be negative" }
    val picked = accounts.read(mainDomainAccount(wallet))?.let(::readMainDomain) ?: return null
    if (picked.tld != SKR_SUFFIX) return null
    // The text comes from the network: only a name already in its normal form is one.
    if (runCatching { normalizeSkrName(picked.label) }.getOrNull() != picked.label) return null
    val domain = try {
        resolveSkrDomain(accounts, picked.label, nowSeconds)
    } catch (e: WrappedSkrNameException) {
        null // the wallet's name account is now the NFT's, so the wallet is not its owner
    } ?: return null
    return domain.takeIf { it.owner sameAs wallet && it.nameAccount sameAs picked.nameAccount }
}
