import {addDays,calendarDate} from './businessCalendar.ts'

// The report book is anchored to the reference fortnight ending 20 December 2026.
// Periods are ISO date labels, not elapsed local instants (DST must not shift them).
const anchor='2026-12-07'
export function managersPeriodStart(day:string){
 const difference=Math.round((calendarDate(day).getTime()-calendarDate(anchor).getTime())/86400000)
 return addDays(anchor,Math.floor(difference/14)*14)
}
export function managersPeriodDays(start:string){return Array.from({length:14},(_,index)=>addDays(start,index))}
export function managersWeekSummary(days:ReadonlyArray<{date:string;state:string;completedTasks:number}>,start:string){
 const dates=new Set(managersPeriodDays(start).slice(0,7))
 const saved=days.filter(day=>dates.has(day.date))
 return {saved:saved.length,finalized:saved.filter(day=>day.state==='FINALIZED').length,completedTasks:saved.reduce((n,day)=>n+day.completedTasks,0)}
}
