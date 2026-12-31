import {Fragment, useEffect, useState, useRef} from 'react'
import {calendarDate} from './businessCalendar'
import {plannedHours, type RosterPerson} from './weeklyRoster'
import {clockInput, planDraft, samePlanSlot, spreadsheetRows, validatePlanDraft, type PlanDraft} from './rosterSpreadsheet'
import type {ShiftWriteResult} from './shiftSave'
import {cellAddress,guideKind,resolveGuide,type SheetCell} from './rosterSheetGuide'
import RosterSheetExport from './RosterSheetExport'
import './roster-spreadsheet.css'

const dateLabel = new Intl.DateTimeFormat('es-ES',{weekday:'short',day:'numeric',month:'short',timeZone:'UTC'})
const longDate = new Intl.DateTimeFormat('es-ES',{weekday:'long',day:'numeric',month:'long',year:'numeric',timeZone:'UTC'})

type Props={days:string[];rows:RosterPerson[];today:string;totals:(day:string)=>number|undefined;known:boolean;ready:boolean;
 busy:boolean;loading:boolean;filter:string;exportReady:boolean;draft:PlanDraft|null;result:ShiftWriteResult|null;confirmRemoval:boolean;emptyMessage:string;
 open:(value:PlanDraft|null)=>void;requestRemoval:(value:PlanDraft)=>void;change:(value:PlanDraft)=>void;save:()=>void;remove:()=>void;
 confirm:(value:boolean)=>void;refresh:()=>void;cancelAndReload:()=>void}

export default function RosterSpreadsheet(p:Props){
  const additionalStart=useRef<HTMLInputElement|null>(null)
  const focusNew=useRef(false)
  // Adding a split shift creates a new pair, then places keyboard focus in its start cell.
  useEffect(()=>{if(focusNew.current){additionalStart.current?.focus();focusNew.current=false}},[p.draft])
  const [hover,setHover]=useState<SheetCell|null>(null)
  const [focused,setFocused]=useState<SheetCell|null>(null)
  const slotsByPerson=p.rows.map(person=>spreadsheetRows(person,p.days,p.draft))
  const active=resolveGuide(hover??focused,p.rows.map(person=>person.id),p.days.length*2,slotsByPerson.map(slots=>slots.length))
  const guide=(personIndex:number,slot:number,column:number)=>{
    const kind=guideKind(active,personIndex,slot,column)
    return kind?' roster-guide-'+kind:''
  }
  const headerGuide=(dayIndex:number,part?:number)=>active&&Math.floor(active.column/2)===dayIndex&&(part===undefined||active.column===dayIndex*2+part)?' roster-guide-header':''
  // Reset transient coordinates on scope changes. Pointer/focus handlers are delegated to the table and don't block clicks.
  useEffect(()=>{setHover(null);setFocused(null)},[p.days[0],p.filter])
  const validation=p.draft?validatePlanDraft(p.draft):undefined
  const refreshFailed=p.result?.status==='refresh-failed'
  const needsReload=p.result?.status==='write-failed'&&p.result.retryRequiresReload
  return <>
    <p className="roster-sheet-help">Edita Inicio / Fin (HH:mm, 24 h; escribe 1730 para 17:30) y guarda cada intervalo. Marca +1 si termina al día siguiente. Usa Tab para cambiar de celda. Las horas registradas se siguen editando desde Calendario.</p>
    <RosterSheetExport days={p.days} rows={p.rows} filter={p.filter} ready={p.exportReady&&p.ready&&p.known&&!p.draft&&!p.busy}/>
    {p.draft&&<div className="roster-sheet-status" role="status">Editando {p.rows.find(r=>r.id===p.draft?.employeeId)?.name} · {longDate.format(calendarDate(p.draft.day))}. Guarda o cancela para editar otro turno.</div>}
    <div className="roster-scroll roster-sheet-scroll" role="region" aria-label="Planilla quincenal de horarios, desplazable" tabIndex={0} aria-busy={p.loading}>
      <table className="roster-sheet-table" style={{minWidth:180+p.days.length*160}}
        onPointerMove={event=>{if(event.pointerType!=='touch'){const next=cellAddress(event.target);setHover(previous=>previous?.personId===next?.personId&&previous?.slot===next?.slot&&previous?.column===next?.column?previous:next)}}}
        onPointerLeave={()=>setHover(null)}
        onFocusCapture={event=>{setHover(null);setFocused(cellAddress(event.target))}}
        onBlurCapture={event=>setFocused(cellAddress(event.relatedTarget))}>
        <caption className="roster-sr-only">Planificación quincenal de horarios con inicio y fin, del {p.days[0]} al {p.days[p.days.length-1]}</caption>
        <colgroup><col className="roster-sheet-person"/>{p.days.map(day=><Fragment key={day}><col className="roster-sheet-time"/><col className="roster-sheet-time"/></Fragment>)}</colgroup>
        <thead>
          <tr><th rowSpan={2} scope="col" className="roster-sheet-name">Personas <small>{p.rows.length}</small></th>
            {p.days.map((day,d)=><th key={day} scope="colgroup" colSpan={2} className={(day===p.today?'roster-sheet-today':'')+headerGuide(d)}>{dateLabel.format(calendarDate(day))}{day===p.today&&<small> · Hoy</small>}</th>)}</tr>
          <tr>{p.days.map((day,d)=><Fragment key={day}><th scope="col" className={headerGuide(d,0)}>Inicio</th><th scope="col" className={"roster-sheet-day-end"+headerGuide(d,1)}>Fin</th></Fragment>)}</tr>
        </thead>
        <tbody className="roster-sheet-total"><tr><th scope="row" className="roster-sheet-name">Horas planificadas</th>{p.days.map(day=><td key={day} colSpan={2} className={active&&p.days[Math.floor(active.column/2)]===day?(active.column%2===0?'roster-guide-total-start':'roster-guide-total-end'):''}>{plannedHours(p.totals(day))}</td>)}</tr></tbody>
        {p.rows.map((person,personIndex)=>{const slots=slotsByPerson[personIndex];return <tbody key={person.id} className="roster-sheet-employee">
          {slots.map((cells,rowIndex)=><tr key={rowIndex}>
            {rowIndex===0&&<th className={"roster-sheet-name"+(active?.personId===person.id?" roster-guide-header":"")} scope="rowgroup" rowSpan={slots.length}>
              <strong>{person.name}</strong><small>{person.position||'Puesto no registrado'}{person.active===false?' · Inactivo':''}</small><small>{plannedHours(person.plannedMinutes)} plan</small>
            </th>}
            {cells.map(({day,index,existing,showPair,canAdd},dayIndex)=>{
              const initial=planDraft(person.id,day,existing)
              const editing=showPair&&samePlanSlot(p.draft,initial)
              const value=editing?p.draft!:initial
              const disabled=p.busy||!p.ready||person.active!==true||!!p.draft&&!editing||refreshFailed||needsReload||p.confirmRemoval
              const canRemove=!!existing&&person.active!==undefined&&p.ready&&!p.busy&&!refreshFailed&&!needsReload
              const label=`${person.name}, ${longDate.format(calendarDate(day))}, intervalo ${index+1}`
              const set=(change:Partial<PlanDraft>)=>editing?p.change({...value,...change}):p.open({...initial,...change})
              const keyPress=(event:React.KeyboardEvent<HTMLInputElement>)=>{
                if(event.key==='Enter'&&editing){event.preventDefault();if(!disabled&&!validation)p.save()}
                if(event.key==='Escape'&&editing&&!p.busy&&!refreshFailed&&!needsReload){event.preventDefault();p.open(null)}
              }
              const cls=(index===0&&person.plans.get(day)?.length===undefined?'roster-sheet-off ':'')+(day===p.today?'roster-sheet-current ':'')+(existing?'roster-sheet-confirmed ':'')+(editing?'roster-sheet-editing':'')
              const address=(column:number)=>({'data-sheet-person':person.id,'data-sheet-slot':rowIndex,'data-sheet-column':column})
              const startCls=cls+guide(personIndex,rowIndex,dayIndex*2),endCls=cls+' roster-sheet-day-end'+guide(personIndex,rowIndex,dayIndex*2+1)
              if(!showPair||!p.known)return <Fragment key={day}><td {...address(dayIndex*2)} className={startCls}>{!p.known&&index===0?'—':''}</td><td {...address(dayIndex*2+1)} className={endCls}>{!p.known&&index===0?'—':''}</td></Fragment>
              return <Fragment key={day}>
                <td {...address(dayIndex*2)} className={startCls}>
                  <input aria-label={`Inicio: ${label}`} className="roster-sheet-clock" type="text" inputMode="numeric" placeholder="HH:mm" maxLength={5} value={value.start} disabled={disabled}
                    ref={editing&&!existing?additionalStart:undefined} onChange={event=>set({start:clockInput(event.target.value)})} onKeyDown={keyPress}/>

                  {!editing&&existing&&<button type="button" className="roster-sheet-text-btn" disabled={disabled} title={existing.note||'Editar intervalo o nota'} aria-label={`Editar nota: ${label}`} onClick={()=>p.open(initial)}>{existing.note?'Nota':'Editar'}</button>}
                </td>
                <td {...address(dayIndex*2+1)} className={endCls}>
                  <input aria-label={`Fin: ${label}`} className="roster-sheet-clock" type="text" inputMode="numeric" placeholder="HH:mm" maxLength={5} value={value.end} disabled={disabled} onChange={event=>set({end:clockInput(event.target.value)})} onKeyDown={keyPress}/>
                  {editing?<label className="roster-sheet-overnight"><input aria-label={`Termina al día siguiente: ${label}`} type="checkbox" checked={value.overnight} disabled={disabled} onChange={event=>set({overnight:event.target.checked})}/> +1</label>:value.overnight?<small className="roster-sheet-overnight" title="Termina al día siguiente">+1</small>:null}
                  {!editing&&<div className="roster-sheet-actions">
                    {canAdd&&person.active===true&&<button type="button" className="roster-sheet-text-btn" aria-label={`Agregar otro intervalo: ${label}`} disabled={disabled} onClick={()=>{focusNew.current=true;p.open(planDraft(person.id,day))}} title="Agregar otro intervalo">+ Turno</button>}
                    {existing&&<button type="button" className="roster-sheet-text-btn roster-delete-action" disabled={!canRemove||!!p.draft} aria-label={`Eliminar: ${label}`} title="Eliminar planificación" onClick={()=>p.requestRemoval(initial)}>×</button>}
                  </div>}
                  {editing&&<div className="roster-sheet-edit-actions">
                    <label className="roster-sheet-note-editor">Nota<input aria-label={`Nota: ${label}`} maxLength={250} value={value.note} disabled={disabled} onChange={event=>set({note:event.target.value})} onKeyDown={keyPress}/></label>
                    {p.result?.status==='write-failed'&&<small role="alert" className="roster-sheet-error">{p.result.message}</small>}
                    {refreshFailed? <><small role="status" className="roster-sheet-error">Operación guardada; falta actualizar. {p.result?.status==='refresh-failed'?p.result.message:''}</small><button type="button" className="secondary" disabled={p.busy} onClick={p.refresh}>Reintentar actualización</button></>:
                      needsReload?<><small className="roster-sheet-error">El turno cambió o la operación pudo aplicarse. Revisa antes de guardar otra vez.</small><button type="button" className="secondary" disabled={p.busy} onClick={p.cancelAndReload}>Descartar y recargar</button></>:p.confirmRemoval?<><small>¿Eliminar este turno planificado?</small><button type="button" className="secondary" disabled={!canRemove} onClick={p.remove}>Confirmar eliminación</button><button type="button" className="ghost" disabled={p.busy} onClick={()=>p.confirm(false)}>Volver</button></>:
                      <>{validation&&person.active===true&&<small className="roster-sheet-hint">{validation}</small>}
                        <button type="button" className="primary" disabled={disabled||!!validation} onClick={p.save}>{p.busy?'Guardando…':'Guardar'}</button>
                        {existing&&<button type="button" className="ghost roster-delete-action" disabled={!canRemove} onClick={()=>p.confirm(true)}>Eliminar</button>}
                        <button type="button" className="ghost" disabled={p.busy} onClick={()=>p.open(null)}>Cancelar</button>
                        {p.result?.status==='write-failed'&&<button type="button" className="secondary" disabled={p.busy} onClick={p.cancelAndReload}>Descartar y recargar</button>}
                      </>}
                  </div>}
                </td>
              </Fragment>
            })}
          </tr>)}
        </tbody>})}
        {!p.rows.length&&<tbody><tr><td colSpan={1+p.days.length*2} className="roster-empty-message">{p.emptyMessage}</td></tr></tbody>}
      </table>
    </div>
  </>
}
