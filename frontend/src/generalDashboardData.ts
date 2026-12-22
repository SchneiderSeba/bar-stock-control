import {addDays,laborTotals} from './businessCalendar.ts'
import type {LaborEmployee,LaborTarget,ShiftEntry} from './types'

// Only confirmed inputs contribute to each series. Undefined means unavailable;
// a confirmed empty response can still contribute a legitimate zero.
export function dashboardWeeks(first:string, shifts:ShiftEntry[]|undefined, people:LaborEmployee[]|undefined, targets:LaborTarget[]|undefined){
 const rates=people && new Map(people.map(person=>[person.id,person.hourlyCost]))
 return Array.from({length:4},(_,i)=>{
   const start=addDays(first,i*7), end=addDays(start,6)
   const totals=shifts && laborTotals(shifts,rates ?? new Map(),start,end)
   return {
     semana:start.slice(5),
     horas:totals === undefined ? undefined : +totals.hours.toFixed(2),
     costo:totals === undefined || rates === undefined ? undefined : +totals.cost.toFixed(2),
     missingRateCount:rates === undefined ? undefined : totals?.missingRateCount,
     esperadas:targets?.find(target=>target.periodType==='WEEK'&&target.startDate===start)?.expectedHours,
   }
 })
}
