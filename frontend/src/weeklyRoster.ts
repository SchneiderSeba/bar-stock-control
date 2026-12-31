import {addDays, startOfWeek} from './businessCalendar.ts'
import type {LaborEmployee, ShiftEntry} from './types'

export type PlannedShift = {id:number;version:number;employeeId:number;employeeName:string;startsAt:string;endsAt:string;plannedMinutes:number;note?:string}
export type RosterPerson = {
  id: number
  name: string
  position?: string
  active?: boolean
  entries: Map<string, ShiftEntry>
  plans: Map<string, PlannedShift[]>
  hours?: number
  plannedMinutes?: number
}

/** Every row represents one employee, including inactive employees with historical entries.
 *  Undefined shift data is unknown; it must not be interpreted as zero hours. */
export function weeklyRoster(week: string, shifts: ShiftEntry[] | undefined, employees: LaborEmployee[] | undefined, plans: PlannedShift[] | undefined, dayCount: 7|14 = 7) {
  const first = startOfWeek(week)
  const days = Array.from({length: dayCount}, (_, index) => addDays(first, index))
  const last = days[days.length-1]
  const people = new Map((employees ?? []).map(person => [person.id, person]))
  const rows = new Map<number, RosterPerson>()
  const makeRow = (id: number, fallback: string) => {
    const person = people.get(id)
    const row: RosterPerson = {
      id, name: person?.name ?? fallback, position: person?.position ?? undefined, active: person?.active,
      entries: new Map(), plans: new Map(), hours: shifts === undefined ? undefined : 0,
      plannedMinutes: plans === undefined ? undefined : 0,
    }
    rows.set(id, row)
    return row
  }
  for (const person of people.values()) {
    if (person.active) makeRow(person.id, person.name)
  }
  for (const shift of shifts ?? []) {
    if (shift.day < first || shift.day > last) continue
    const row = rows.get(shift.employeeId) ?? makeRow(shift.employeeId, shift.employeeName)
    row.entries.set(shift.day, shift)
    row.hours! += shift.hours
  }
  for (const plan of plans ?? []) {
    const day = plan.startsAt.slice(0,10)
    if(day < first || day > last) continue
    const row = rows.get(plan.employeeId) ?? makeRow(plan.employeeId, plan.employeeName)
    const group = row.plans.get(day) ?? []
    group.push(plan)
    row.plans.set(day, group)
    row.plannedMinutes! += plan.plannedMinutes
  }
  for(const row of rows.values()) for(const group of row.plans.values()) group.sort((a,b)=>a.startsAt.localeCompare(b.startsAt))
  return {
    days,
    rows: [...rows.values()].sort((a,b) => a.name.localeCompare(b.name, 'es') || a.id-b.id),
  }
}

export function rosterHours(hours: number | undefined) {
  if (hours === undefined) return '—'
  return new Intl.NumberFormat('es-ES', {maximumFractionDigits: 2}).format(hours) + ' h'
}

export function plannedHours(minutes: number | undefined) {
  if(minutes === undefined) return '—'
  return Math.floor(minutes/60)+' h'+(minutes%60 ? ' '+(minutes%60)+' min':'')
}
export function plannedRange(plan: PlannedShift) {
  return plan.startsAt.slice(11,16)+' – '+plan.endsAt.slice(11,16)+(plan.startsAt.slice(0,10)!==plan.endsAt.slice(0,10)?' +1':'')
}
