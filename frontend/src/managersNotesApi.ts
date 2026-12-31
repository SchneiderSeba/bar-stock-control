import {request} from './api'

export type ManagersNoteState='DRAFT'|'FINALIZED'
export type SectionKey='OPENING'|'CLOSING'|'KITCHEN'
export type ManagerNote={id:string;text:string;author:string;initials:string;updatedAt:string}
export type ManagerSection={key:SectionKey;responsible:string;notes:ManagerNote[]}
export type ManagerCheck={key:string;label:string;category:'DAILY'|'CLOSING';completed:boolean;author:string|null;initials:string|null;completedAt:string|null;managerId?:number;managerName?:string;managerInitials?:string;recordedById?:number}
export type ManagersReport={id:number|null;locationId:number;locationName:string;date:string;revision:number;state:ManagersNoteState;sections:ManagerSection[];checklist:ManagerCheck[];finalizedBy:string|null;finalizedAt:string|null}
export type ManagersNoteLocation={id:number;name:string}
export type DaySummary={id:number;date:string;state:ManagersNoteState;revision:number;completedTasks:number}
export type ManagersPeriod={locationId:number;startDate:string;today:string;days:DaySummary[]}
export type ManagerOption={id:number;name:string;initials:string}
export type TaskAssignment={key:string;managerId:number}
export type ManagersNoteInput={revision:number;sections:{key:SectionKey;responsible:string;notes:{id:string;text:string}[]}[];completedTasks:string[];taskAssignments:TaskAssignment[]}
const base='/general/managers-notes'
const reportPath=(locationId:number,date:string)=>`${base}/${locationId}/${date}`
export const managersNotesApi={
 managers:()=>request<ManagerOption[]>(base+'/managers',{cache:'no-store'}),
 locations:()=>request<ManagersNoteLocation[]>(base+'/locations',{cache:'no-store'}),
 period:(locationId:number,startDate:string)=>request<ManagersPeriod>(base+'?'+new URLSearchParams({locationId:String(locationId),startDate}),{cache:'no-store'}),
 get:(locationId:number,date:string)=>request<ManagersReport>(reportPath(locationId,date),{cache:'no-store'}),
 save:(locationId:number,date:string,body:ManagersNoteInput)=>request<ManagersReport>(reportPath(locationId,date),{method:'PUT',body:JSON.stringify(body)}),
 finalize:(locationId:number,date:string,revision:number)=>request<ManagersReport>(reportPath(locationId,date)+'/finalize',{method:'POST',body:JSON.stringify({revision})}),
}
