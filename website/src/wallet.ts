// Isolated browser exercise. All values are integer paise, never provider obligations.
export const limit = 50_000
export const recipients = ['Hill Café', 'Fresh Mart', 'Metro', 'Bookshop'] as const
export type Channel = 'Online' | 'Bluetooth' | 'QR'
type Phase = 'uncertain' | 'pending' | 'settled'
export type Entry = {
  id: string
  at: number
  amount: number
  recipient: string
  channel: Channel | 'Deposit'
  phase: Phase
  recoveredVia?: Channel
}
export type Wallet = { online: boolean; entries: Entry[]; revision: number }
export type Command =
  | { type: 'send'; id: string; amount: number; recipient: string; channel: Channel; interrupt: boolean }
  | { type: 'fund'; id: string; amount: number }
  | { type: 'recover'; id: string }
  | { type: 'connect'; online: boolean }

export function format(n: number, fractions = false) {
  const whole = Math.floor(n / 100).toLocaleString('en-IN')
  return '₹' + whole + (fractions || n % 100 ? '.' + String(n % 100).padStart(2, '0') : '')
}

export function paise(input: string) {
  if (!/^\d{1,6}(?:\.\d{0,2})?$/.test(input)) return 0
  const [whole, part = ''] = input.split('.')
  return Number(whole) * 100 + Number(part.padEnd(2, '0'))
}

export function openWallet(): Wallet {
  return { online: true, revision: 0, entries: [{
    id: crypto.randomUUID(), at: Date.now(), amount: 500_000, recipient: 'Demo wallet funded',
    phase: 'settled', channel: 'Deposit'
  }] }
}

export function available(wallet: Wallet) {
  return wallet.entries.reduce((sum, e) => sum + (e.channel === 'Deposit' ? e.amount : -e.amount), 0)
}

export function remaining(wallet: Wallet) {
  const held = wallet.entries.reduce((sum, e) => e.phase === 'settled' ? sum : sum + e.amount, 0)
  return Math.min(available(wallet), limit - held)
}

export function transition(wallet: Wallet, action: Command): Wallet {
  const { entries } = wallet
  const revision = wallet.revision + 1
  if (action.type === 'connect') {
    return {
      online: action.online, revision,
      entries: entries.map(e => action.online && e.phase === 'pending' ? {...e, phase:'settled'} : e)
    }
  }
  const prior = entries.find(e => e.id === action.id)
  if (action.type === 'recover') {
    if (!prior) throw Error('Receipt unavailable.')
    if (prior.phase !== 'uncertain') return wallet
    return { ...wallet, revision, entries: entries.map(e => e.id !== prior.id ? e : {
      ...e, phase: wallet.online ? 'settled' : 'pending',
      recoveredVia: e.channel === 'Bluetooth' ? 'QR' : 'Bluetooth'
    }) }
  }
  const deposit = action.type === 'fund'
  const channel = deposit ? 'Deposit' : action.channel
  const recipient = deposit ? 'Demo funds added' : action.recipient.trim()
  if (prior) {
    if (prior.amount !== action.amount || prior.channel !== channel || prior.recipient !== recipient)
      throw Error('This purchase ID was already used.')
    return wallet
  }
  if (!Number.isSafeInteger(action.amount) || action.amount < 1) throw Error('Enter a positive rupee amount.')
  if (deposit) {
    if (!wallet.online) throw Error('Reconnect to add demo funds.')
    if (available(wallet) + action.amount > 1_000_000) throw Error('Demo balance cannot exceed ₹10,000.')
  } else {
    if (!recipient || recipient.length > 28) throw Error('Choose a recipient.')
    if (entries.some(e => e.phase === 'uncertain')) throw Error('Recover your previous receipt first.')
    if (wallet.online !== (channel === 'Online')) throw Error('Connection changed. Check the payment method.')
    if (action.amount > available(wallet)) throw Error('Insufficient balance.')
    if (!wallet.online && action.amount > remaining(wallet)) throw Error('Exceeds your offline allowance.')
  }
  const phase = wallet.online ? 'settled' : !deposit && action.interrupt ? 'uncertain' : 'pending'
  return { ...wallet, revision, entries: [
    { id:action.id, at:Date.now(), amount:action.amount, recipient, channel, phase }, ...entries
  ] }
}
