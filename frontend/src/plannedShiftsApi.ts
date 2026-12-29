import type {PlannedShift} from './weeklyRoster'
import {request} from './api'

type PlanInput = Pick<PlannedShift,'employeeId'|'startsAt'|'endsAt'|'note'> & {version?:number}
export const plannedShiftsApi = {
  list:(startDate:string,endDate:string)=>request<PlannedShift[]>(`/general/planned-shifts?startDate=${startDate}&endDate=${endDate}`),
  create:(body:PlanInput)=>request<PlannedShift>('/general/planned-shifts',{method:'POST',body:JSON.stringify(body)}),
  update:(id:number,body:PlanInput)=>request<PlannedShift>(`/general/planned-shifts/${id}`,{method:'PUT',body:JSON.stringify(body)}),
  remove:(plan:PlannedShift)=>request<PlannedShift>(`/general/planned-shifts/${plan.id}?employeeId=${plan.employeeId}&version=${plan.version}`,{method:'DELETE'}),
}
