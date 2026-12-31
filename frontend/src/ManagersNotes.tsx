import {useCallback,useEffect,useRef,useState} from 'react'
import {ApiError,tipsApi} from './api'
import {addDays,businessToday,calendarDate} from './businessCalendar'
import {managersNotesApi,type ManagersNoteInput,type ManagersReport,type DaySummary,type ManagersPeriod,type SectionKey} from './managersNotesApi'
import {managersPeriodDays,managersPeriodStart,managersWeekSummary} from './managersNotesCalendar'
import {initialChecklist,selectionFor,changeSelection,managerOptions,hasUnconfirmedSelection} from './managersChecklist'
import {useScopedRead} from './useScopedRead'
import ManagersNotesSales from './ManagersNotesSales'
import ManagersNotesEmail from './ManagersNotesEmail'
import './managers-notes.css'

const shortDate=new Intl.DateTimeFormat('es-ES',{weekday:'short',day:'numeric',month:'short',timeZone:'UTC'})
const fullDate=new Intl.DateTimeFormat('es-ES',{weekday:'long',day:'numeric',month:'long',year:'numeric',timeZone:'UTC'})
const dateRange=new Intl.DateTimeFormat('es-ES',{day:'numeric',month:'short',year:'numeric',timeZone:'UTC'})
const time=new Intl.DateTimeFormat('es-IE',{dateStyle:'short',timeStyle:'short',timeZone:'Europe/Dublin'})
const sectionTitle:Record<SectionKey,string>={OPENING:'Opening',CLOSING:'Closing',KITCHEN:'Kitchen'}
const roleTitle:Record<SectionKey,string>={OPENING:'MOD (Manager on Duty)',CLOSING:'MOD (Manager on Duty)',KITCHEN:'COD (Chef on Duty)'}
const reportLabel=(d?:DaySummary)=>d?.state==='FINALIZED'?'Finalizado':d?'Borrador':'Sin informe'
const original=(report:ManagersReport):ManagersNoteInput=>({revision:report.revision,sections:report.sections.map(s=>({key:s.key,responsible:s.responsible,notes:s.notes.map(n=>({id:n.id,text:n.text}))})),...initialChecklist(report.checklist)})
const errorMessage=(error:unknown)=>error instanceof Error?error.message:'No se pudo completar la operación.'

export default function ManagersNotes(){
 const locationRead=useScopedRead('managers-locations',managersNotesApi.locations)
 const [selectedLoc,setSelectedLoc]=useState<number|null>(null)
 const [date,setDate]=useState(businessToday)
 const [periodStart,setPeriodStart]=useState(()=>managersPeriodStart(businessToday()))
 const [dirty,setDirty]=useState(false)
 const [busy,setBusy]=useState(false)
 const locationId=locationRead.data?.some(l=>l.id===selectedLoc)?selectedLoc:locationRead.data?.[0]?.id
 const canLeave=()=>!busy&&(!dirty||window.confirm('Hay cambios sin guardar. ¿Descartarlos y cambiar de día/local?'))
 const move=(day:string,start=managersPeriodStart(day))=>{
  if(!day||!canLeave())return
  setDirty(false);setPeriodStart(start);setDate(day)
 }
 const chooseLocation=(id:number)=>{if(!canLeave())return;setDirty(false);setSelectedLoc(id)}
 const shiftPeriod=(direction:number)=>{const start=addDays(periodStart,direction*14);move(start,start)}
 useEffect(()=>{
  if(!dirty&&!busy)return
  const ensure=(event:BeforeUnloadEvent)=>{event.preventDefault();event.returnValue=''}
  window.addEventListener('beforeunload',ensure)
  return ()=>window.removeEventListener('beforeunload',ensure)
 },[dirty,busy])
 return <div className="general-page managers-notes">
  <section className="card managers-heading">
   <div><p className="eyebrow">Daily management</p><h2>Managers Notes</h2><p className="section-copy">Informes diarios, checklist y comparación de ventas, organizados en periodos de dos semanas.</p></div>
   <div className="managers-controls">
    <label>Local<select disabled={locationRead.status!=='ready'||busy} value={locationId??''} onChange={e=>chooseLocation(Number(e.target.value))}>
     <option value="" disabled>Selecciona un local</option>{locationRead.data?.map(l=><option key={l.id} value={l.id}>{l.name}</option>)}
    </select></label>
    <label>Ir a fecha<input type="date" min="2000-01-01" max="2100-12-31" value={date} disabled={busy} onChange={e=>move(e.target.value)}/></label>
    <button className="secondary" disabled={busy} onClick={()=>move(businessToday())}>Hoy</button>
   </div>
   {locationRead.status==='loading'&&<div className="loading" role="status">Cargando locales…</div>}
   {locationRead.status==='error'&&<div className="error" role="alert">No se pudieron cargar los locales. <button className="secondary" onClick={locationRead.retry}>Reintentar</button></div>}
   {locationRead.status==='ready'&&!locationId&&<p>No hay locales registrados. Pide a un administrador que configure una localización.</p>}
  </section>
  {locationId!=null&&<PeriodEditor key={`${locationId}/${periodStart}`} locationId={locationId} periodStart={periodStart} date={date} move={move} shiftPeriod={shiftPeriod} busy={busy} onDirty={setDirty} onBusy={setBusy} locationReady={locationRead.status==='ready'}/>}
 </div>
}

type PeriodProps={locationId:number;periodStart:string;date:string;move:(date:string,start?:string)=>void;shiftPeriod:(n:number)=>void;busy:boolean;onDirty:(value:boolean)=>void;onBusy:(value:boolean)=>void;locationReady:boolean}
function PeriodEditor({locationId,periodStart,date,move,shiftPeriod,busy,onDirty,onBusy,locationReady}:PeriodProps){
 const fetchPeriod=useCallback(()=>managersNotesApi.period(locationId,periodStart),[locationId,periodStart])
 const periodRead=useScopedRead(`${locationId}/${periodStart}`,fetchPeriod)
 const period=periodRead.data
 const days=managersPeriodDays(periodStart)
 const summaryByDate=new Map(period?.days.map(d=>[d.date,d])??[])
 function onSaved(){void periodRead.reload().catch(()=>{})}
 return <>
  <section className="card managers-period" aria-label="Período quincenal">
   <div className="managers-row"><div><p className="eyebrow">Período</p><h3>{dateRange.format(calendarDate(periodStart))} — {dateRange.format(calendarDate(days[13]))}</h3></div>
    <div className="managers-actions"><button className="secondary" onClick={()=>shiftPeriod(-1)} disabled={busy||periodStart<'2000-01-15'} aria-label="Período anterior">← Anterior</button><button className="secondary" onClick={()=>shiftPeriod(1)} disabled={busy||periodStart>'2100-12-01'} aria-label="Período siguiente">Siguiente →</button></div></div>
   {periodRead.status==='loading'&&<div className="loading" role="status">Actualizando periodo…</div>}
   {periodRead.status==='error'&&<div className="error" role="alert">Resumen no actualizado. <button className="secondary" onClick={periodRead.retry}>Reintentar</button></div>}
   {[0,1].map(week=>{
    const first=addDays(periodStart,week*7),stats=period?managersWeekSummary(period.days,first):null
    return <div className="managers-week" key={week}>
     <div className="managers-row"><strong>Semana {week+1}</strong><small>{stats?`${stats.saved}/7 guardados · ${stats.finalized}/7 finalizados`: 'Sin resumen confirmado'}{periodRead.status!=='ready'&&stats?' · Anterior':''}</small></div>
     <div className="managers-days">{days.slice(week*7,week*7+7).map(day=>{
      const summary=summaryByDate.get(day);return <button key={day} type="button" className={`managers-day ${day===date?'selected':''}`} aria-pressed={day===date} disabled={busy} onClick={()=>move(day,periodStart)}>
       <strong>{shortDate.format(calendarDate(day))}</strong><span>{period?reportLabel(summary):'—'}</span>{summary&&<small>{summary.completedTasks}/14</small>}
      </button>
     })}</div>
    </div>
   })}
  </section>
  <ReportLoader key={`${locationId}/${date}`} locationId={locationId} date={date} periodStart={periodStart} period={period} editableScope={locationReady&&periodRead.status==='ready'} onDirty={onDirty} onBusy={onBusy} onSaved={onSaved}/>
 </>
}

function ReportLoader({locationId,date,periodStart,period,editableScope,onDirty,onBusy,onSaved}:{locationId:number;date:string;periodStart:string;period?:ManagersPeriod;editableScope:boolean;onDirty:(v:boolean)=>void;onBusy:(v:boolean)=>void;onSaved:()=>void}){
 const fetchReport=useCallback(()=>managersNotesApi.get(locationId,date),[locationId,date])
 const reportRead=useScopedRead(`${locationId}/${date}`,fetchReport)
 return <>
  {reportRead.status==='loading'&&<div className="loading" role="status">Cargando informe del día…</div>}
  {reportRead.status==='error'&&<div className="error" role="alert">No se pudo cargar el informe. <button className="secondary" onClick={reportRead.retry}>Reintentar</button></div>}
  {reportRead.data&&<ReportEditor key={`${reportRead.data.id}/${reportRead.data.revision}`} initial={reportRead.data} periodStart={periodStart} editableScope={editableScope&&reportRead.status==='ready'&&!!period&&date<=period.today} onDirty={onDirty} onBusy={onBusy} onSaved={onSaved} onReload={()=>void reportRead.reload().catch(()=>{})}/>}
 </>
}

function ReportEditor({initial,periodStart,editableScope,onDirty,onBusy,onSaved,onReload}:{initial:ManagersReport;periodStart:string;editableScope:boolean;onDirty:(v:boolean)=>void;onBusy:(v:boolean)=>void;onSaved:()=>void;onReload:()=>void}){
 const [report,setReport]=useState(initial)
 const [draft,setDraft]=useState(()=>original(initial))
 const [error,setError]=useState('')
 const [conflict,setConflict]=useState(false)
 const [message,setMessage]=useState('')
 const [busy,setBusy]=useState(false)
 const writing=useRef(false)
 const employees=useScopedRead('managers-note-employee-options',tipsApi.employees)
 const managerRead=useScopedRead('managers-checklist-options',managersNotesApi.managers)
 const dirty=JSON.stringify(draft)!==JSON.stringify(original(report))
 const editable=editableScope&&report.state==='DRAFT'&&!conflict&&!busy
 const invalidAssignments=hasUnconfirmedSelection(draft,report.checklist,managerRead.status==='ready'?managerRead.data:undefined)
 const invalid=draft.sections.some(s=>s.notes.some(n=>!n.text.trim()))||invalidAssignments
 useEffect(()=>{onDirty(dirty)},[dirty,onDirty])
 useEffect(()=>()=>{onDirty(false);onBusy(false)},[onDirty,onBusy])
 function modifySection(key:SectionKey,action:(section:ManagersNoteInput['sections'][number])=>ManagersNoteInput['sections'][number]){
  setMessage('');setDraft(old=>({...old,sections:old.sections.map(section=>section.key===key?action(section):section)}))
 }
 function check(key:string,selection:string){setMessage('');setDraft(old=>({...old,...changeSelection(old,key,selection)}))}
 async function write(finalize:boolean){
  if(writing.current||!editable||(!finalize&&invalid))return
  if(finalize&&(!report.id||dirty||!window.confirm(`¿Finalizar el informe? No se podrá seguir editando. ${draft.completedTasks.length<report.checklist.length?'Quedan tareas sin marcar.':''}`)))return
  writing.current=true;setBusy(true);onBusy(true);setError('');setMessage('')
  try{
   const next=finalize?await managersNotesApi.finalize(report.locationId,report.date,report.revision):await managersNotesApi.save(report.locationId,report.date,draft)
   setReport(next);setDraft(original(next));onDirty(false);setMessage(finalize?'Informe finalizado.':'Borrador guardado.');onSaved()
  }catch(e){setError(errorMessage(e));if(e instanceof ApiError&&e.status===409)setConflict(true)}
  finally{writing.current=false;setBusy(false);onBusy(false)}
 }
 const reload=()=>{if(dirty&&!window.confirm('¿Descartar los cambios locales para cargar la versión guardada?'))return;setDraft(original(report));setError('');setConflict(false);setMessage('');onDirty(false);onReload()}
 return <>
  <section className="card managers-date-header">
   <div className="managers-row"><div><p className="eyebrow">{report.locationName}</p><h2>{fullDate.format(calendarDate(report.date))}</h2></div><strong className={`managers-status ${report.state.toLowerCase()}`}>{report.state==='FINALIZED'?'Finalizado':report.id?'Borrador':'Sin guardar'}</strong></div>
   {report.finalizedAt&&<p>Finalizado por {report.finalizedBy} · {time.format(new Date(report.finalizedAt))}</p>}
   {!editableScope&&report.state==='DRAFT'&&<p className="section-copy">La edición está deshabilitada para fechas futuras o mientras los datos no estén confirmados.</p>}
   {error&&<div className="error" role="alert">{error} {conflict&&<button className="secondary" onClick={reload}>Recargar versión guardada</button>}</div>}
   {message&&<p className="managers-success" role="status">{message}</p>}
   <div className="managers-row"><small>{dirty?'Cambios sin guardar':report.id?`Revisión ${report.revision}`:'Crea un borrador para guardar las notas.'}</small><div className="managers-actions">
    <button className="secondary" onClick={reload} disabled={busy}>Recargar</button>
    {report.state==='DRAFT'&&<><button className="primary" disabled={!editable||invalid||(!dirty&&!!report.id)} onClick={()=>void write(false)}>Guardar borrador</button><button className="secondary" disabled={!editable||!report.id||dirty} onClick={()=>void write(true)}>Finalizar informe</button></>}
   </div></div>
  </section>
  <div className="managers-section-grid">
   {draft.sections.map(section=><section className="card managers-section" key={section.key}>
    <div className="managers-row"><h3>{sectionTitle[section.key]}</h3><span className="managers-count">{section.notes.length} notas</span></div>
    <label>{roleTitle[section.key]}<input maxLength={120} list={`managers-employees-${section.key}`} value={section.responsible} disabled={!editable} onChange={e=>modifySection(section.key,s=>({...s,responsible:e.target.value}))}/></label>
    <datalist id={`managers-employees-${section.key}`}>{employees.data?.filter(p=>p.active).map(p=><option key={p.id} value={p.name}/>)}</datalist>
    {!section.notes.length&&<p className="section-copy">No hay notas registradas.</p>}
    {section.notes.map((note,index)=>{
     const saved=report.sections.find(s=>s.key===section.key)?.notes.find(n=>n.id===note.id)
     return <div className="managers-note" key={note.id}><label>{`Nota ${index+1}`}<textarea rows={3} maxLength={1000} value={note.text} disabled={!editable} onChange={e=>modifySection(section.key,s=>({...s,notes:s.notes.map(n=>n.id===note.id?{...n,text:e.target.value}:n)}))}/></label>
      <div className="managers-row"><small>{saved&&saved.text===note.text?`${saved.initials} · ${saved.author} · ${time.format(new Date(saved.updatedAt))}`:'Pendiente de guardar'}</small>{editable&&<button className="ghost" onClick={()=>modifySection(section.key,s=>({...s,notes:s.notes.filter(n=>n.id!==note.id)}))} aria-label={`Eliminar nota ${index+1} de ${sectionTitle[section.key]}`}>Eliminar</button>}</div>
     </div>
    })}
    {editable&&<button className="secondary" disabled={section.notes.length>=20} onClick={()=>modifySection(section.key,s=>({...s,notes:[...s.notes,{id:crypto.randomUUID(),text:''}]}))}>+ Añadir nota</button>}
   </section>)}
  </div>
  {invalidAssignments&&<div className="error" role="alert">Revisa las iniciales pendientes antes de guardar: algún empleado ya no está disponible o el listado aún no está confirmado.</div>}
  {report.state==='DRAFT'&&managerRead.status==='error'&&<div className="error" role="alert">No se pudieron cargar las iniciales de Management. <button className="secondary" onClick={managerRead.retry}>Reintentar</button></div>}
  {report.state==='DRAFT'&&managerRead.status==='loading'&&<div className="loading" role="status">Cargando iniciales de Management…</div>}
  {report.state==='DRAFT'&&managerRead.status==='ready'&&managerRead.data?.length===0&&<p className="section-copy">No hay empleados activos en Management. Registra uno para completar tareas.</p>}
  <div className="managers-check-grid">
   {(['DAILY','CLOSING'] as const).map(category=>{
    const checks=report.checklist.filter(c=>c.category===category),done=checks.filter(c=>draft.completedTasks.includes(c.key)).length
    return <section className="card managers-checklist" key={category}><div className="managers-row"><h3>{category==='DAILY'?'Daily Manager Tasks':'Closing Check List'}</h3><strong>{done}/{checks.length}</strong></div>
     {checks.map(item=>{
      const selection=selectionFor(draft,item.key),savedSelection=selectionFor(initialChecklist([item]),item.key)
      const options=managerOptions(item,managerRead.data??[])
      if(selection&&!options.some(o=>o.value===selection))options.push({value:selection,label:`Empleado #${selection} (no disponible)`})
      return <div className="managers-check" key={item.key}><label><span>{item.label}</span>
       <select aria-label={`Iniciales: ${item.label}`} value={selection} disabled={!editable||managerRead.status!=='ready'} onChange={e=>check(item.key,e.target.value)}>
        {options.map(o=><option key={o.value} value={o.value}>{o.label}</option>)}
       </select></label>
       {selection!==''&&<small>{selection===savedSelection&&item.completedAt?item.managerId!=null?`${item.managerInitials} · ${item.managerName} · Registrado por ${item.author} · ${time.format(new Date(item.completedAt))}`:`Registro histórico: ${item.initials} · ${item.author} · ${time.format(new Date(item.completedAt))}`:'Pendiente de guardar'}</small>}
      </div>
     })}
    </section>
   })}
  </div>
  <ManagersNotesSales locationId={report.locationId} date={report.date} periodStart={periodStart}/>
  <ManagersNotesEmail locationId={report.locationId} date={report.date} reportId={report.id} revision={report.revision} state={report.state}/>
 </>
}
