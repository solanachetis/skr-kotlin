package io.github.solanachetis.skr

import com.solana.publickey.SolanaPublicKey

// Layouts: https://github.com/solana-mobile/skr-js/blob/main/packages/skr-domain/src/decode.ts

private val NAME_RECORD_TAG = byteArrayOf(68, 72, 88, 44, 15, 167.toByte(), 103, 243.toByte())
private val MAIN_DOMAIN_TAG = byteArrayOf(109, 239.toByte(), 227.toByte(), 199.toByte(), 98, 226.toByte(), 66, 175.toByte())
private const val NAME_RECORD_SIZE = 200

internal class NameRecord(
    val parent: SolanaPublicKey,
    val owner: SolanaPublicKey,
    val nameClass: SolanaPublicKey,
    /** Unix time in seconds. 0: never. */
    val expiresAt: ULong,
)

internal class MainDomain(val nameAccount: SolanaPublicKey, val tld: String, val label: String)

/** Null when [account] is not a name record of the name service. */
internal fun readNameRecord(account: SkrAccount): NameRecord? {
    val data = account.data
    if (!account.isDataOf(ANS_PROGRAM) || data.size < NAME_RECORD_SIZE || !data.startsWith(NAME_RECORD_TAG)) return null
    return NameRecord(
        parent = data.address(8),
        owner = data.address(40),
        nameClass = data.address(72),
        expiresAt = data.littleEndian(104, 8),
    )
}

/** Null when [account] is not a primary name account, or ends before its two texts do. */
internal fun readMainDomain(account: SkrAccount): MainDomain? {
    val data = account.data
    if (!account.isDataOf(TLD_HOUSE_PROGRAM) || data.size < 40 || !data.startsWith(MAIN_DOMAIN_TAG)) return null
    val (tld, end) = data.text(40) ?: return null
    val (label) = data.text(end) ?: return null
    return MainDomain(data.address(8), tld, label)
}

private fun SkrAccount.isDataOf(program: SolanaPublicKey): Boolean = !executable && owner sameAs program

private fun ByteArray.startsWith(tag: ByteArray): Boolean = copyOf(tag.size).contentEquals(tag)

private fun ByteArray.address(offset: Int): SolanaPublicKey = SolanaPublicKey(copyOfRange(offset, offset + 32))

// By hand rather than with ByteBuffer, some methods of which are missing from older Android versions.
private fun ByteArray.littleEndian(offset: Int, size: Int): ULong =
    (size - 1 downTo 0).fold(0uL) { value, i -> (value shl 8) or this[offset + i].toUByte().toULong() }

/**
 * The text at [offset], a length on 4 bytes then that many bytes of UTF-8, and the offset after it. The length comes
 * from the network: it can be anything.
 */
private fun ByteArray.text(offset: Int): Pair<String, Int>? {
    if (size - offset < 4) return null
    val start = offset + 4
    val length = littleEndian(offset, 4)
    if (length > (size - start).toULong()) return null
    val end = start + length.toInt()
    return decodeToString(start, end) to end
}
