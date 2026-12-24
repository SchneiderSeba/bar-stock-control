// Match the persisted scale, without floating-point multiplication at half-cent boundaries.
const MAX_CENTS = 99_999_999_999_999n
function scaled(value: string, integer: number, fraction: number): bigint | null {
  const match = /^(\d*)(?:\.(\d*))?$/.exec(value.trim())
  if (!match || (!match[1] && !match[2])) return null
  const whole = match[1].replace(/^0+(?=\d)/, '')
  const decimals = match[2] ?? ''
  if (whole.length > integer || decimals.length > fraction) return null
  return BigInt(whole + decimals.padEnd(fraction, '0'))
}
export function invoiceLineCents(quantity: string, unitCost: string): bigint | null {
  const milli = scaled(quantity, 9, 3)
  const cents = scaled(unitCost, 10, 2)
  if (milli === null || milli <= 0n || cents === null) return null
  const rounded = (milli * cents + 500n) / 1000n
  return rounded > MAX_CENTS ? null : rounded
}
export function invoiceTotalCents(lines: {quantity: string; unitCost: string}[]): bigint | null {
  let total = 0n
  for (const line of lines) {
    const cents = invoiceLineCents(line.quantity, line.unitCost)
    if (cents === null) return null
    total += cents
    if (total > MAX_CENTS) return null
  }
  return total
}
export const centsToEuros = (cents: bigint) => Number(cents) / 100
