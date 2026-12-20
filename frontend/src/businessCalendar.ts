export const businessTimeZone = 'Europe/Dublin'
export const euro = new Intl.NumberFormat('en-IE', {style: 'currency', currency: 'EUR'})

const businessDate = new Intl.DateTimeFormat('sv-SE', {
  timeZone: businessTimeZone, year: 'numeric', month: '2-digit', day: '2-digit',
})
const monthLabel = new Intl.DateTimeFormat('es-ES', {
  timeZone: 'UTC', month: 'long', year: 'numeric',
})

// Calendar values are ISO dates, not instants. Use UTC for arithmetic on the labels.
export function calendarDate(day: string) {
  return new Date(day + 'T12:00:00Z')
}

export function businessToday(instant = new Date()) {
  return businessDate.format(instant)
}

export function addDays(day: string, count: number) {
  const date = calendarDate(day)
  date.setUTCDate(date.getUTCDate() + count)
  return date.toISOString().slice(0, 10)
}

export function startOfWeek(day: string) {
  return addDays(day, -((calendarDate(day).getUTCDay() + 6) % 7))
}

export function startOfMonth(day: string) {
  return day.slice(0, 7) + '-01'
}

export function endOfMonth(day: string) {
  const date = calendarDate(startOfMonth(day))
  date.setUTCMonth(date.getUTCMonth() + 1, 0)
  return date.toISOString().slice(0, 10)
}

export function formatMonth(day: string) {
  return monthLabel.format(calendarDate(day))
}

export function laborTotals(
  shifts: ReadonlyArray<{day: string; employeeId: number; hours: number}>,
  rates: ReadonlyMap<number, number | null | undefined>,
  from: string,
  through: string,
) {
  let hours = 0, cost = 0
  const missingRates = new Set<number>()
  for (const shift of shifts) {
    if (shift.day < from || shift.day > through || shift.hours === 0) continue
    hours += shift.hours
    const rate = rates.get(shift.employeeId)
    if (rate == null) missingRates.add(shift.employeeId)
    else cost += shift.hours * rate
  }
  return {hours, cost, missingRateCount: missingRates.size}
}

export function reviewTarget(hours: number, expected: number | undefined) {
  if (expected === undefined) return {difference: undefined, progress: undefined}
  return {
    difference: hours - expected,
    progress: expected === 0 ? undefined : Math.min(100, 100 * hours / expected),
  }
}
