// Reads one real name with the official package, to compare with LiveTest: node live.mjs yourname.skr
// Prints no address.
import { createSolanaRpc } from '@solana/kit'
import { getPrimarySkrDomain, resolveSkrDomain } from '@solana-mobile/skr-domain'

const rpc = createSolanaRpc('https://api.mainnet-beta.solana.com')
const domain = await resolveSkrDomain(rpc, process.argv[2])
if (!domain) console.log('official: does not resolve')
else {
  const primary = await getPrimarySkrDomain(rpc, domain.owner)
  console.log(`official: resolved. Expires: ${domain.expiresAt ?? 'never'}. Primary name of its owner: ${primary === null ? 'none' : primary === process.argv[2] ? 'this one' : 'another one'}`)
}
