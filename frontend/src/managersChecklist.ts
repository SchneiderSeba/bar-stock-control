import type {ManagerCheck,ManagerOption,TaskAssignment} from './managersNotesApi'
type ChecklistInput={completedTasks:string[];taskAssignments:TaskAssignment[]}
export const LEGACY_SELECTION='legacy'
export function initialChecklist(checklist:ManagerCheck[]):ChecklistInput{
 return {completedTasks:checklist.filter(c=>c.completed).map(c=>c.key).sort(),
  taskAssignments:checklist.filter(c=>c.completed&&c.managerId!=null).map(c=>({key:c.key,managerId:c.managerId!})).sort((a,b)=>a.key.localeCompare(b.key))}
}
export function selectionFor(state:ChecklistInput,key:string):string{
 if(!state.completedTasks.includes(key))return ''
 const assigned=state.taskAssignments.find(a=>a.key===key)
 return assigned?String(assigned.managerId):LEGACY_SELECTION
}
export function changeSelection(state:ChecklistInput,key:string,selection:string):ChecklistInput{
 const completed=state.completedTasks.filter(k=>k!==key),assignments=state.taskAssignments.filter(a=>a.key!==key)
 if(selection!==''){
  completed.push(key)
  if(selection!==LEGACY_SELECTION){const id=Number(selection);if(!Number.isSafeInteger(id)||id<=0)return state;assignments.push({key,managerId:id})}
 }
 return {completedTasks:completed.sort(),taskAssignments:assignments.sort((a,b)=>a.key.localeCompare(b.key))}
}
/** An existing snapshot remains the displayed option, even if the manager is renamed/deactivated. */
export function managerOptions(saved:ManagerCheck,managers:ManagerOption[]):{value:string;label:string}[]{
 const options=[{value:'',label:'Sin completar'}]
 if(saved.completed&&saved.managerId==null)options.push({value:LEGACY_SELECTION,label:`${saved.initials??'—'} — ${saved.author??'Registro anterior'} (histórico)`})
 if(saved.completed&&saved.managerId!=null){
  const current=managers.find(m=>m.id===saved.managerId)
  const historical=!current||current.name!==saved.managerName||current.initials!==saved.managerInitials
  const duplicate=managers.some(m=>m.id!==saved.managerId&&m.name===saved.managerName&&m.initials===saved.managerInitials)
  options.push({value:String(saved.managerId),label:`${saved.managerInitials??'—'} — ${saved.managerName??'Empleado'}${duplicate?' (#'+saved.managerId+')':''}${historical?' (guardado)':''}`})
 }
 for(const m of managers){
  if(saved.completed&&m.id===saved.managerId)continue
  const duplicate=managers.some(other=>other.id!==m.id&&other.name===m.name&&other.initials===m.initials)
  options.push({value:String(m.id),label:`${m.initials} — ${m.name}${duplicate?' (#'+m.id+')':''}`})
 }
 return options
}

/** Saved assignments do not require a live employee; a replacement must still be in the confirmed directory. */
export function hasUnconfirmedSelection(state:ChecklistInput,saved:ManagerCheck[],managers:ManagerOption[]|undefined):boolean{
 return state.taskAssignments.some(a=>saved.find(c=>c.key===a.key&&c.completed)?.managerId!==a.managerId&&
  !managers?.some(m=>m.id===a.managerId))
}
