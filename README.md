# skr-kotlin

Reads `.skr` names, the names of Solana Seeker owners, from Kotlin.

- `alice.skr` → the address that owns it
- an address → its primary `.skr` name, checked in both directions

It only reads: no key, no signature, no transaction. It works on any JVM (17 or later) and on Android: tried on a Seeker
(Android 16) and on an Android 17 emulator. Older versions have not been tried.

**Unofficial.** A community library, not made or endorsed by Solana Mobile or AllDomains. The rules are ported from the
official TypeScript package [`@solana-mobile/skr-domain`](https://github.com/solana-mobile/skr-js), and the tests compare
the two.

## Install

In `settings.gradle.kts`, add JitPack to the repositories:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven("https://jitpack.io")
    }
}
```

In your module's `build.gradle.kts`:

```kotlin
dependencies {
    implementation("com.github.solanachetis:skr-kotlin:0.1.0")
}
```

## Use

`.skr` names exist on Solana **mainnet** only, so the server has to serve mainnet.

```kotlin
import com.solana.publickey.SolanaPublicKey
import io.github.solanachetis.skr.*

// Solana's public server, fine for a try. It limits how often it may be asked: use your own in a published app.
val mainnet = HttpSkrAccountReader("https://api.mainnet-beta.solana.com")

suspend fun ownerOf(name: String): String = try {
    val domain = resolveSkrDomain(mainnet, name)
    when {
        domain == null -> "Nobody has this name"
        domain.hasOnlyPlainCharacters -> "${domain.name} belongs to ${domain.owner.base58()}"
        else -> "Careful, unusual letters: ${domain.name} belongs to ${domain.owner.base58()}"
    }
} catch (e: IllegalArgumentException) {
    "This is not a .skr name"
} catch (e: WrappedSkrNameException) {
    "This name is wrapped as an NFT: its owner cannot be read here"
} catch (e: SkrReadException) {
    "Could not check. Try again" // never "nobody has this name"
}

suspend fun nameOf(address: String): String? =
    getPrimarySkrDomain(mainnet, SolanaPublicKey.from(address))?.name
```

On Android, declare the `android.permission.INTERNET` permission.

If your app already has a Solana client, implement `SkrAccountReader` on top of it (one function) instead of using
`HttpSkrAccountReader`.

## Before someone sends money to a name

- Show the **full address**, and let the user check it. A name can change hands.
- Resolve the name again right before building the transaction. Do not keep the answer for long.
- Warn when `hasOnlyPlainCharacters` is false: `аlice` with a Cyrillic `а` looks like `alice` and belongs to someone else.
- `owner` can be a program's account instead of a person's wallet, for example while a marketplace holds the name.
- Expiry uses the phone's clock unless you pass `nowSeconds`.
- The answer is as honest as the server that gives it: use one you trust.
- Do not put a secret API key in an app: anyone can read it there.

## Differences from the official package

On purpose, and only towards more caution:

| Case | Official 1.2.0 | Here |
|---|---|---|
| Account of another program, or executable | not checked | no name |
| Name account of the wrong type, with a class, or owned by the zero address | not checked | no name |
| Primary name since wrapped as an NFT, or whose text is not a valid name | error | no name |
| Primary name whose text and name account do not match, or not in its normal form | accepted | no name |
| Name typed with a Greek capital sigma `Σ` | lowercased | refused: Java and JavaScript lowercase it differently, which would lead to another owner |
| Name with half of a surrogate pair (broken text) | accepted | refused |

## Not included

Buying a name, choosing a primary name, listing all the names of a wallet, reading the owner of an NFT-wrapped name, and
checking the Seeker Genesis Token. A `.skr` name does not prove that someone owns a Seeker.

## Tests

```sh
./gradlew check                                        # offline
SKR_LIVE_NAME=yourname.skr ./gradlew test --tests '*LiveTest'   # reads mainnet
sh tools/android/run.sh                                # offline tests on a connected phone or emulator, Android 11+
sh tools/android/run.sh yourname.skr                   # the same, and reads mainnet from the phone
cd tools/parity && npm ci --ignore-scripts && npm run generate  # asks the official package again
```

The names and wallets of the tests are made up.

## License

Apache-2.0, see [LICENSE](LICENSE) and [NOTICE](NOTICE).
