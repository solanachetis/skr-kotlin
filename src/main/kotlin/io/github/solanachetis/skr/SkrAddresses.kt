package io.github.solanachetis.skr

import com.solana.publickey.ProgramDerivedAddress
import com.solana.publickey.SolanaPublicKey
import java.security.MessageDigest

// All from https://github.com/solana-mobile/skr-js/blob/main/packages/skr-domain/src/constants.ts
// The tests derive again those that can be.
internal val ANS_PROGRAM = SolanaPublicKey.from("ALTNSZ46uaAUU7XUV6awvdorLGqAsPwa9shm7h4uP2FK")
internal val ANS_ROOT = SolanaPublicKey.from("3mX9b4AZaQehNoQGfckVcmgmA6bkBoFcbLj9RMmMyNcU")
internal val NAME_HOUSE_PROGRAM = SolanaPublicKey.from("NH3uX6FtVE2fNREAioP7hm5RaozotZxeL6khU1EHx51")
internal val SKR_PARENT = SolanaPublicKey.from("F3A8kuikEiu6k2399oSJ1PWfcJYDHqpwoQ2e8psSDNuF")
internal val SKR_TLD_HOUSE = SolanaPublicKey.from("4RKP4BEMu5sXBfXSH7xN2owtQrnAJvhhwtBBmj9JEYkA")
internal val TLD_HOUSE_PROGRAM = SolanaPublicKey.from("TLDHkysf5pCnKsVA4gXpNvmy7psXLPEu4LAdDJthT9S")

/** 32 zero bytes: "no class" and "no parent" in seeds, and an address that nobody can spend from. */
internal val ZERO_ADDRESS = SolanaPublicKey(ByteArray(32))

/**
 * The account that holds the `.skr` name [name], computed without a network. Accepts `"alice"` and `"Alice.skr"` alike.
 * This is **not** the owner: never send anything to it. Throws [IllegalArgumentException] like [normalizeSkrName].
 */
public suspend fun skrNameAccount(name: String): SolanaPublicKey = nameAccount(normalizeSkrName(name), SKR_PARENT)

internal suspend fun nameAccount(name: String, parent: SolanaPublicKey): SolanaPublicKey {
    val hash = MessageDigest.getInstance("SHA-256").digest("ALT Name Service$name".encodeToByteArray())
    return derive(ANS_PROGRAM, hash, ZERO_ADDRESS.bytes, parent.bytes)
}

/** The account saying which name [wallet] picked as its primary one. */
internal suspend fun mainDomainAccount(wallet: SolanaPublicKey): SolanaPublicKey =
    derive(TLD_HOUSE_PROGRAM, "main_domain".encodeToByteArray(), wallet.bytes)

internal suspend fun skrNameHouse(): SolanaPublicKey =
    derive(NAME_HOUSE_PROGRAM, "name_house".encodeToByteArray(), SKR_TLD_HOUSE.bytes)

/** What owns the name account [nameAccount] while the name is wrapped as an NFT. */
internal suspend fun nftRecord(nameAccount: SolanaPublicKey): SolanaPublicKey =
    derive(NAME_HOUSE_PROGRAM, "nft_record".encodeToByteArray(), skrNameHouse().bytes, nameAccount.bytes)

private suspend fun derive(program: SolanaPublicKey, vararg seeds: ByteArray): SolanaPublicKey =
    SolanaPublicKey(ProgramDerivedAddress.find(seeds.toList(), program).getOrThrow().bytes)

internal infix fun SolanaPublicKey.sameAs(other: SolanaPublicKey): Boolean = bytes.contentEquals(other.bytes)
