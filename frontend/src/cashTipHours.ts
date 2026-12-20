import type { TipPeriod } from './types'

export function indexTipHours(
  entries: TipPeriod['hours']
): Map<number, Map<string, number>> {
  const employees = new Map<number, Map<string, number>>()
  for (const { employeeId, day, hours } of entries) {
    let byDay = employees.get(employeeId)
    if (!byDay) {
      byDay = new Map()
      employees.set(employeeId, byDay)
    }
    if (!byDay.has(day)) byDay.set(day, hours)
  }
  return employees
}
