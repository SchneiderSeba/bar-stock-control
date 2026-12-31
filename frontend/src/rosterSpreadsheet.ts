import {addDays} from './businessCalendar.ts'
import type {PlannedShift, RosterPerson} from './weeklyRoster'

export type PlanDraft = {employeeId:number;day:string;start:string;end:string;overnight:boolean;note:string;existing?:PlannedShift}

export function planDraft(employeeId:number,day:string,existing?:PlannedShift):PlanDraft {
  return {employeeId,day,start:existing?.startsAt.slice(11,16)??'',end:existing?.endsAt.slice(11,16)??'',
    overnight:existing!==undefined&&existing.endsAt.slice(0,10)!==day,note:existing?.note??'',existing}
}

export function samePlanSlot(a:PlanDraft| null,b:PlanDraft){
  return a!==null&&a.employeeId===b.employeeId&&a.day===b.day&&a.existing?.id===b.existing?.id
}

/** Every date has independent start/end pairs; multiple intervals are never collapsed into one. */
export function spreadsheetRows(person:RosterPerson,days:string[],draft:PlanDraft|null){
  const extraDay=draft?.employeeId===person.id&&!draft.existing?draft.day:undefined
  const count=Math.max(1,...days.map(day=>(person.plans.get(day)?.length??0)+(day===extraDay?1:0)))
  return Array.from({length:count},(_,index)=>days.map(day=>{
    const plans=person.plans.get(day)??[]
    const existing=plans[index]
    return {day,index,existing,showPair:!!existing||(index===0&&plans.length===0)||(day===extraDay&&index===plans.length),
      canAdd:!!existing&&index===plans.length-1&&extraDay!==day}
  }))
}

/** Render a locale-independent 24-hour clock; numeric mobile keyboards can enter HHmm. */
export function clockInput(raw:string){
  const digits=raw.replace(/\D/g,'').slice(0,4)
  return digits.length>2?digits.slice(0,2)+':'+digits.slice(2):digits
}

/** The server remains authoritative for Dublin DST, conflicts and versions. Never infer +1. */
export function validatePlanDraft(draft:PlanDraft):string|undefined {
  const time=/^(?:[01]\d|2[0-3]):[0-5]\d$/
  if(!time.test(draft.start)||!time.test(draft.end))return 'Completa ambas horas (inicio y fin).'
  if((!draft.overnight&&draft.end<=draft.start)||(draft.overnight&&draft.end>draft.start))
    return draft.overnight?'La duración máxima es 24 horas.':'La hora de fin debe ser posterior al inicio o marcar +1.'
  if(draft.note.length>250)return 'La nota admite hasta 250 caracteres.'
}

export function planInput(draft:PlanDraft){
  return {employeeId:draft.employeeId,startsAt:draft.day+'T'+draft.start,
    endsAt:(draft.overnight?addDays(draft.day,1):draft.day)+'T'+draft.end,note:draft.note,version:draft.existing?.version}
}
