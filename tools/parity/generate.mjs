// Writes src/test/resources/parity.json: inputs, and what the official package answers to them.
// Every name, wallet and account is made up from a fixed seed. No network, no real person's address.
import { createHash } from 'node:crypto'
import { readFileSync, writeFileSync } from 'node:fs'
import {
  createSolanaRpcFromTransport, getAddressDecoder, getAddressEncoder, getProgramDerivedAddress,
} from '@solana/kit'
import {
  ANS_PROGRAM_ADDRESS, ANS_ROOT, NAME_HOUSE_PROGRAM_ADDRESS, SKR_PARENT, SKR_TLD_HOUSE, TLD_HOUSE_PROGRAM_ADDRESS,
  getPrimarySkrDomain, getSkrNameAddress, normalizeSkrName, resolveSkrDomain,
} from '@solana-mobile/skr-domain'

const NOW = 1_800_000_000
Date.now = () => NOW * 1000

const encode = (a) => Buffer.from(getAddressEncoder().encode(a))
const sha = (text) => createHash('sha256').update(text).digest()
const wallet = (n) => getAddressDecoder().decode(sha(`skr-kotlin made-up wallet ${n}`))
const ZERO = '11111111111111111111111111111111'
const NAME_TAG = Buffer.from([68, 72, 88, 44, 15, 167, 103, 243])
const MAIN_TAG = Buffer.from([109, 239, 227, 199, 98, 226, 66, 175])
const u64 = (v) => { const b = Buffer.alloc(8); b.writeBigUInt64LE(BigInt(v)); return b }
const str = (s) => { const t = Buffer.isBuffer(s) ? s : Buffer.from(s); const b = Buffer.alloc(4); b.writeUInt32LE(t.length); return Buffer.concat([b, t]) }

const nameData = ({ tag = NAME_TAG, parent = SKR_PARENT, owner, cls = ZERO, expires = 0, size = 200 }) => {
  const head = Buffer.concat([tag, encode(parent), encode(owner), encode(cls), u64(expires), u64(1_760_000_000), Buffer.from([0])])
  return Buffer.concat([head, Buffer.alloc(200)]).subarray(0, size)
}
const mainData = ({ tag = MAIN_TAG, nameAccount, tld = '.skr', domain }) =>
  Buffer.concat([tag, encode(nameAccount), str(tld), str(domain)])
const account = (data, owner, executable = false) => ({ owner, executable, data: data.toString('base64') })
const nameAccount = (o, program = ANS_PROGRAM_ADDRESS, executable = false) => account(nameData(o), program, executable)
const mainAccount = (o, program = TLD_HOUSE_PROGRAM_ADDRESS, executable = false) => account(mainData(o), program, executable)

function fakeRpc(accounts, asked = []) {
  return createSolanaRpcFromTransport(async ({ payload }) => {
    if (payload.method !== 'getAccountInfo') throw new Error(`unexpected ${payload.method}`)
    const [address] = payload.params
    asked.push(address)
    const a = accounts[address]
    const value = a ? { data: [a.data, 'base64'], executable: a.executable, lamports: 1, owner: a.owner, rentEpoch: 0, space: 1 } : null
    return { id: payload.id, jsonrpc: '2.0', result: { context: { slot: 1 }, value } }
  })
}
const answer = async (f) => {
  try {
    const v = await f()
    if (v === null) return { kind: 'none' }
    if (typeof v === 'string') return { kind: 'name', name: v }
    return { kind: 'domain', owner: v.owner, nameAccount: v.nameAccount, expiresAt: v.expiresAt === null ? null : v.expiresAt.toString() }
  } catch (e) {
    return { kind: e.message.startsWith('NFT-wrapped') ? 'wrapped' : 'error' }
  }
}
async function pda(program, seeds) { return (await getProgramDerivedAddress({ programAddress: program, seeds }))[0] }
const enc = getAddressEncoder()
const nameHouse = await pda(NAME_HOUSE_PROGRAM_ADDRESS, ['name_house', enc.encode(SKR_TLD_HOUSE)])
const nftRecord = (n) => pda(NAME_HOUSE_PROGRAM_ADDRESS, ['nft_record', enc.encode(nameHouse), enc.encode(n)])
async function mainDomainAddress(w) { const asked = []; await getPrimarySkrDomain(fakeRpc({}, asked), w); return asked[0] }

// --- names ---
const inputs = [
  'Alice.skr', ' alice ', 'alice', 'ALICE.SKR', 'a', '0', 'a-b', 'a_b', '-', 'my name', 'alice.SKR ', '\talice.skr\n',
  '\u00a0alice\u3000', '\ufeffalice', '\u0085alice', '\u001calice', '\u200balice', '\u180ealice', 'IRIS.skr', 'İris', 'ΟΔΟΣ', 'ΣΑΣ.skr', 'ẞ', 'éLÈVE', 'e\u0301', '\u0430lice',
  'ＡＬＩＣＥ', '😀', '𐐀', 'l\u0130', 'K', 'Å', 'x'.repeat(200), 'alice .skr', 'skr', 'skr.skr', 'askr',
  '', ' ', '.skr', ' .SKR ', '.', '..', 'a.b', 'a.b.skr', 'alice.skr.skr', 'alice.sol', 'alice.', '.alice', 'alice.skr.',
]
let seed = 1
const rnd = (n) => { seed = (seed * 48271) % 2147483647; return seed % n }
const alphabet = [...'abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_éÉñßøçıİσΣжЖ日本語😀']
for (let i = 0; i < 400; i++) {
  const label = Array.from({ length: 1 + rnd(24) }, () => alphabet[rnd(alphabet.length)]).join('')
  inputs.push(rnd(2) ? label : `${label}.skr`)
}
const names = []
for (const input of inputs) {
  let label = null
  try { label = normalizeSkrName(input) } catch {}
  const kotlinRefuses = label !== null && input.includes('\u03a3') // see normalizeSkrName
  names.push({ input, label, address: label === null ? null : await getSkrNameAddress(input), ...(kotlinRefuses && { kotlinRefuses }) })
}
// Every character whose lowercase is not itself, as "code point in hexadecimal: lowercase".
const lowercase = {}
for (let cp = 0; cp <= 0x10ffff; cp++) {
  if (cp >= 0xd800 && cp <= 0xdfff) continue
  const c = String.fromCodePoint(cp), low = c.toLowerCase()
  if (low !== c) lowercase[cp.toString(16)] = low
}

// --- wallets and wrapped names ---
const wallets = []
for (let i = 0; i < 100; i++) wallets.push({ wallet: wallet(i), mainDomain: await mainDomainAddress(wallet(i)) })
const wrapped = []
for (let i = 0; i < 50; i++) { const a = await getSkrNameAddress(`wrapped${i}`); wrapped.push({ nameAccount: a, nftRecord: await nftRecord(a) }) }

// --- reads. `kotlin` is set only where skr-kotlin is stricter on purpose ---
const W = wallet('owner'), OTHER = wallet('other'), N = await getSkrNameAddress('madeup'), M = await mainDomainAddress(W)
const none = { kind: 'none' }
const resolve = [], primary = []
const addResolve = async (title, name, accounts, kotlin) =>
  resolve.push({ title, name, accounts, official: await answer(() => resolveSkrDomain(fakeRpc(accounts), name)), ...(kotlin && { kotlin }) })
const addPrimary = async (title, accounts, kotlin) =>
  primary.push({ title, wallet: W, accounts, official: await answer(() => getPrimarySkrDomain(fakeRpc(accounts), W)), ...(kotlin && { kotlin }) })

await addResolve('never expires', 'madeup', { [N]: nameAccount({ owner: W }) })
await addResolve('capitals and suffix', ' MadeUp.SKR ', { [N]: nameAccount({ owner: W }) })
await addResolve('longer data', 'madeup', { [N]: nameAccount({ owner: W, size: 260 }) })
for (const [t, e] of [['expires later', NOW + 1], ['expires this second', NOW], ['expired a second ago', NOW - 1], ['expired long ago', 1],
  ['above the signed 64-bit range', 2n ** 63n], ['largest expiry', 2n ** 64n - 1n]]) await addResolve(t, 'madeup', { [N]: nameAccount({ owner: W, expires: e }) })
await addResolve('not registered', 'madeup', {})
await addResolve('other parent', 'madeup', { [N]: nameAccount({ owner: W, parent: ANS_ROOT }) })
await addResolve('data too short', 'madeup', { [N]: nameAccount({ owner: W, size: 199 }) })
await addResolve('empty data', 'madeup', { [N]: nameAccount({ owner: W, size: 0 }) })
await addResolve('wrapped as an NFT', 'madeup', { [N]: nameAccount({ owner: await nftRecord(N) }) })
await addResolve('wrapped and expired', 'madeup', { [N]: nameAccount({ owner: await nftRecord(N), expires: 5 }) })
await addResolve('bad input', 'a.b', {})
await addResolve('account of another program', 'madeup', { [N]: nameAccount({ owner: W }, TLD_HOUSE_PROGRAM_ADDRESS) }, none)
await addResolve('executable account', 'madeup', { [N]: nameAccount({ owner: W }, ANS_PROGRAM_ADDRESS, true) }, none)
await addResolve('wrong account type', 'madeup', { [N]: nameAccount({ owner: W, tag: MAIN_TAG }) }, none)
await addResolve('name with a class', 'madeup', { [N]: nameAccount({ owner: W, cls: OTHER }) }, none)
await addResolve('owned by the zero address', 'madeup', { [N]: nameAccount({ owner: ZERO }) }, none)

const good = nameAccount({ owner: W }), main = (o = {}) => mainAccount({ nameAccount: N, domain: 'madeup', ...o })
await addPrimary('picked and still owned', { [M]: main(), [N]: good })
await addPrimary('no primary name', { [N]: good })
await addPrimary('name given away', { [M]: main(), [N]: nameAccount({ owner: OTHER }) })
await addPrimary('name expired', { [M]: main(), [N]: nameAccount({ owner: W, expires: NOW - 1 }) })
await addPrimary('name gone', { [M]: main() })
await addPrimary('other TLD', { [M]: main({ tld: '.sol' }), [N]: good })
await addPrimary('TLD without its dot', { [M]: main({ tld: 'skr' }), [N]: good })
await addPrimary('wrong account type', { [M]: main({ tag: NAME_TAG }), [N]: good })
const cut = Buffer.from(main().data, 'base64')
for (const size of [0, 7, 39, 43, 46, 51, cut.length - 1]) await addPrimary(`cut at ${size} bytes`, { [M]: account(cut.subarray(0, size), TLD_HOUSE_PROGRAM_ADDRESS), [N]: good })
const huge = Buffer.from(cut); huge.writeUInt32LE(0xffffffff, 40)
await addPrimary('impossible length', { [M]: account(huge, TLD_HOUSE_PROGRAM_ADDRESS), [N]: good })
await addPrimary('primary name wrapped since', { [M]: main(), [N]: nameAccount({ owner: await nftRecord(N) }) }, none)
await addPrimary('primary name that is no name', { [M]: main({ domain: 'a.b' }), [N]: good }, none)
await addPrimary('empty primary name', { [M]: main({ domain: '' }), [N]: good }, none)
await addPrimary('text and name account differ', { [M]: main({ nameAccount: OTHER }), [N]: good }, none)
await addPrimary('text not in its normal form', { [M]: main({ domain: 'MadeUp' }), [N]: good }, none)
await addPrimary('text with a zero byte', { [M]: main({ domain: 'made\0up' }), [N]: good }, none)
await addPrimary('main account of another program', { [M]: mainAccount({ nameAccount: N, domain: 'madeup' }, ANS_PROGRAM_ADDRESS), [N]: good }, none)
await addPrimary('executable main account', { [M]: mainAccount({ nameAccount: N, domain: 'madeup' }, TLD_HOUSE_PROGRAM_ADDRESS, true), [N]: good }, none)

const version = JSON.parse(readFileSync(new URL('./node_modules/@solana-mobile/skr-domain/package.json', import.meta.url))).version
const out = { source: `@solana-mobile/skr-domain ${version}`, nowSeconds: NOW, nameHouse, unicode: process.versions.unicode, lowercase, names, wallets, wrapped, resolve, primary }
writeFileSync(new URL('../../src/test/resources/parity.json', import.meta.url), JSON.stringify(out, null, 1).replace(/[\u007f-\uffff]/g, (c) => `\\u${c.charCodeAt(0).toString(16).padStart(4, '0')}`) + '\n')
console.log(out.source, { names: names.length, wallets: wallets.length, wrapped: wrapped.length, resolve: resolve.length, primary: primary.length })
for (const c of [...resolve, ...primary]) console.log((c.official.kind + (c.kotlin ? ` -> ${c.kotlin.kind}` : '')).padEnd(18), c.title)
