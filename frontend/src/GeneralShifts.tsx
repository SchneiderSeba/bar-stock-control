import {useCallback,useMemo,useRef,useState,type FormEvent} from 'react'
import {Link} from 'react-router-dom'
import {ApiError,generalApi} from './api'
import {addDays,businessToday,calendarDate,endOfMonth,euro,formatMonth,laborTotals,reviewTarget,startOfMonth,startOfWeek} from './businessCalendar'
import {refreshAfterShiftWrite,saveAndRefreshShift,type ShiftWriteResult} from './shiftSave'
import {plannedHours,plannedRange,rosterHours,weeklyRoster} from './weeklyRoster'
import {planInput,validatePlanDraft,type PlanDraft} from './rosterSpreadsheet'
import RosterSpreadsheet from './RosterSpreadsheet'
import {plannedShiftsApi} from './plannedShiftsApi'
import {useScopedRead} from './useScopedRead'
import './general.css'
import './weekly-roster.css'

type ShiftDraft = {day:string; employeeId:number; hours:string; note:string; locked?:boolean; existing?:boolean}
const weekdays = ['Lun','Mar','Mié','Jue','Vie','Sáb','Dom']
const dateLabel = new Intl.DateTimeFormat('es-ES',{day:'numeric',month:'short',timeZone:'UTC'})
const longDate = new Intl.DateTimeFormat('es-ES',{weekday:'long',day:'numeric',month:'long',year:'numeric',timeZone:'UTC'})
// An interrupted or conflicted write may already have reached the server; read before trying again.
const planRequiresReload=(error:unknown)=>!(error instanceof ApiError)||error.status===409||error.status>=500

export default function GeneralShifts(){
  const [weekDate,setWeekDate] = useState(businessToday)
  const [search,setSearch] = useState('')
  const [rosterMode,setRosterMode] = useState<'calendar'|'sheet'>('calendar')
  const view = startOfMonth(weekDate)
  const [edit,setEdit] = useState<ShiftDraft|null>(null)
  const [planEdit,setPlanEdit] = useState<PlanDraft|null>(null)
  const [planResult,setPlanResult] = useState<ShiftWriteResult|null>(null)
  const [confirmRemoval,setConfirmRemoval] = useState(false)
  const [writeResult,setWriteResult] = useState<ShiftWriteResult|null>(null)
  const [weekGoal,setWeekGoal] = useState('')
  const [monthGoal,setMonthGoal] = useState('')
  const [busy,setBusy] = useState(false)
  const [error,setError] = useState('')
  const [targetRefreshFailed,setTargetRefreshFailed] = useState(false)
  const [editingGoals,setEditingGoals] = useState(false)
  const writing = useRef(false)
  const first = startOfWeek(view), last = addDays(first,41), week = startOfWeek(weekDate), today = businessToday()
  const range = first + '/' + last
  const fetchShifts = useCallback(()=>generalApi.shifts(first,last),[first,last])
  const fetchTargets = useCallback(()=>generalApi.targets(first,last),[first,last])
  const shiftRead = useScopedRead(range,fetchShifts)
  // Account changes remount the app; switching workspace reloads the document.
  const employeeRead = useScopedRead('employees',generalApi.employees)
  const targetRead = useScopedRead(range,fetchTargets)
  const dayCount=rosterMode==='sheet'?14:7
  const rosterEnd=addDays(week,dayCount-1)
  const planRange=week+'/'+rosterEnd
  const fetchPlans=useCallback(()=>plannedShiftsApi.list(week,rosterEnd),[week,rosterEnd])
  const planRead=useScopedRead(planRange,fetchPlans)
  const shifts=shiftRead.data, people=employeeRead.data, targets=targetRead.data
  const canEditShifts=shiftRead.status==='ready'&&employeeRead.status==='ready'
  const canEditTargets=targetRead.status==='ready'
  const canEditPlans=planRead.status==='ready'&&employeeRead.status==='ready'
  const rates = useMemo(() => new Map((people??[]).map(person => [person.id,person.hourlyCost])), [people])
  const roster = useMemo(()=>weeklyRoster(week, shifts, people, planRead.data,dayCount), [week,shifts,people,planRead.data,dayCount])
  const query = search.trim().toLocaleLowerCase('es')
  const visibleRows = roster.rows.filter(row=>!query || (row.name+' '+(row.position??'')).toLocaleLowerCase('es').includes(query))

  async function run<T>(action:()=>Promise<T>, done:(result:T)=>void) {
    if (writing.current) return
    writing.current = true
    setBusy(true)
    try {done(await action())}
    finally {writing.current = false; setBusy(false)}
  }

  function openShift(value:ShiftDraft|null) {
    if(value&&!canEditShifts)return
    setWriteResult(null)
    setEdit(value)
  }

  function handleShiftResult(result:ShiftWriteResult) {
    setWriteResult(result)
    if (result.status === 'saved') openShift(null)
  }

  function saveShift(event:FormEvent) {
    event.preventDefault()
    if (!canEditShifts || !edit || !edit.employeeId || writeResult?.status === 'refresh-failed') return
    void run(() => saveAndRefreshShift(
      () => generalApi.saveShift({day:edit.day,employeeId:edit.employeeId,hours:Number(edit.hours),note:edit.note}),
      shiftRead.reload,
    ),handleShiftResult)
  }

  function openPlan(draft:PlanDraft|null){
    if(draft&&!canEditPlans)return
    setPlanResult(null)
    setConfirmRemoval(false)
    setPlanEdit(draft)
  }
  function handlePlanResult(result:ShiftWriteResult){
    setPlanResult(result)
    if(result.status==='saved')openPlan(null)
  }
  function savePlan(event?:FormEvent){
    event?.preventDefault()
    if(!planEdit||!canEditPlans||planResult?.status==='refresh-failed'||(planResult?.status==='write-failed'&&planResult.retryRequiresReload))return
    const {existing,employeeId}=planEdit
    if(people?.find(person=>person.id===employeeId)?.active!==true)return
    const validation=validatePlanDraft(planEdit)
    if(validation){setPlanResult({status:'write-failed',message:validation});return}
    const body=planInput(planEdit)
    void run(()=>saveAndRefreshShift(()=>existing?plannedShiftsApi.update(existing.id,body):plannedShiftsApi.create(body),planRead.reload,planRequiresReload),handlePlanResult)
  }
  function removePlan(){
    if(!planEdit?.existing||!canEditPlans||!confirmRemoval||planResult?.status==='refresh-failed'||(planResult?.status==='write-failed'&&planResult.retryRequiresReload))return
    const plan=planEdit.existing
    void run(()=>saveAndRefreshShift(()=>plannedShiftsApi.remove(plan),planRead.reload,planRequiresReload),handlePlanResult)
  }

  function handleTargetResult(result:ShiftWriteResult) {
    setTargetRefreshFailed(result.status === 'refresh-failed')
    setError(result.status === 'saved' ? '' : result.status === 'refresh-failed'
      ? 'El objetivo se guardó, pero no se pudo actualizar la vista. ' + result.message
      : result.message)
  }

  function saveTarget(event:FormEvent, periodType:'WEEK'|'MONTH', startDate:string, expectedHours:string) {
    event.preventDefault()
    if (!canEditTargets || targetRefreshFailed) return
    void run(() => saveAndRefreshShift(
      () => generalApi.saveTarget({periodType,startDate,expectedHours:Number(expectedHours)}),
      targetRead.reload,
    ),handleTargetResult)
  }

  function selectWeek(day:string) {
    setWeekDate(day)
    setWeekGoal('')
    setMonthGoal('')
    setError('')
    setTargetRefreshFailed(false)
  }

  function goal(type:'WEEK'|'MONTH',start:string) {
    return targets?.find(target => target.periodType === type && target.startDate === start)?.expectedHours
  }

  function summary(label:string,start:string,end:string,type:'WEEK'|'MONTH'){
    const total = shifts===undefined?undefined:laborTotals(shifts,rates,start,end)
    const expected = goal(type,start)
    const review = total&&targets!==undefined?reviewTarget(total.hours,expected):undefined
    const difference=review?.difference,progress=review?.progress
    const stale = (shifts!==undefined&&shiftRead.status!=='ready') ||
      (people!==undefined&&employeeRead.status!=='ready') || (targets!==undefined&&targetRead.status!=='ready')
    return <article className="card shift-summary">
      <div className="shift-summary-head">
        <div><strong>{label}</strong><small>{type==='WEEK'?'Desde ' + start.slice(8):'Mes seleccionado'}</small></div>
        <button className="shift-goal-pill" type="button" disabled={!canEditTargets||busy} onClick={()=>setEditingGoals(true)}>◎ Objetivo {targets===undefined?'no disponible':(expected??'—') + ' h'}</button>
      </div>
      {stale&&<small role="status">Últimos datos confirmados; actualización pendiente.</small>}
      <div className="shift-summary-number"><strong>{total?.hours.toFixed(1)??'—'}</strong><span> / {expected??'—'} h</span></div>
      {progress !== undefined && <div className="shift-progress" role="progressbar" aria-label={label + ': avance hacia el objetivo'} aria-valuenow={progress}>
        <span style={{width:progress + '%'}}/>
      </div>}
      <div className="shift-summary-foot">
        <span>{targets===undefined?'Meta no disponible':total===undefined?'Horas no disponibles':difference === undefined ? 'Sin meta' : difference === 0 ? 'Meta alcanzada' : difference > 0
          ? 'Exceso ' + difference.toFixed(1) + ' h' : 'Faltan ' + Math.abs(difference).toFixed(1) + ' h'}</span>
        <span>{total===undefined||people===undefined?'Coste no disponible':<>{total.missingRateCount ? 'Coste parcial ' : 'Coste '}<b>{euro.format(total.cost)}</b></>}</span>
      </div>
    </article>
  }

  function sourceStatus(label:string,source:{status:string;data?:unknown;error?:string;retry:()=>void}){
    if(source.status==='ready')return null
    if(source.status==='loading')return <p role="status">{label}: {source.data===undefined?'cargando…':'actualizando los últimos datos confirmados…'}</p>
    return <div className="error" role="alert">{label}: {source.error}. {source.data===undefined?'Datos no disponibles.':'Se muestran los últimos datos confirmados.'} <button type="button" className="secondary" disabled={busy} onClick={source.retry}>Reintentar {label.toLowerCase()}</button></div>
  }

  const planNeedsReload=planResult?.status==='write-failed'&&planResult.retryRequiresReload
  const savedWithoutRefresh = writeResult?.status === 'refresh-failed'
  return <div className="general-page roster-page">
    <div className="general-range">
      <div className="roster-range-label"><h2>Horarios</h2><p>{dateLabel.format(calendarDate(week))} – {dateLabel.format(calendarDate(rosterEnd))} · {formatMonth(view)}</p></div>
      <div className="roster-nav">
        <button className="ghost" disabled={busy||!!edit||!!planEdit} onClick={()=>selectWeek(addDays(weekDate,-dayCount))}>← Anterior</button>
        <label><span className="roster-sr-only">Seleccionar fecha de semana</span><input aria-label="Seleccionar fecha de semana" type="date" disabled={busy||!!edit||!!planEdit} value={weekDate} onChange={event=>{if(event.target.value)selectWeek(event.target.value)}}/></label>
        <button className="ghost" disabled={busy||!!edit||!!planEdit} onClick={()=>selectWeek(addDays(weekDate,dayCount))}>Siguiente →</button>
        <button className="secondary" disabled={busy||!!edit||!!planEdit} onClick={()=>selectWeek(businessToday())}>Hoy</button>
      </div>
    </div>
    {error && <div className="error" role="alert">{error}{targetRefreshFailed && <button className="ghost" disabled={busy} type="button"
      onClick={()=>void run(()=>refreshAfterShiftWrite(targetRead.reload),handleTargetResult)}>Reintentar actualización</button>}</div>}
    {sourceStatus('Turnos',shiftRead)}
    {sourceStatus('Empleados',employeeRead)}
    {sourceStatus('Objetivos',targetRead)}
    {sourceStatus('Planificación',planRead)}
    <div className="grid-two">{summary(week === startOfWeek(today) ? 'Esta semana' : 'Semana seleccionada',week,addDays(week,6),'WEEK')}{summary(formatMonth(view),view,endOfMonth(view),'MONTH')}</div>
    {editingGoals && <div className="grid-two">
      <form className="card general-target" onSubmit={event=>saveTarget(event,'WEEK',week,weekGoal)}>
        <h3>Horas esperadas · semana {week}</h3>
        <input aria-label="Seleccionar semana" type="date" disabled={busy||!!edit||!!planEdit} min={first} max={last} value={weekDate} onChange={event=>{if(event.target.value>=first&&event.target.value<=last)selectWeek(event.target.value)}}/>
        <input aria-label="Horas esperadas semana" type="number" min="0" step="0.25" required value={weekGoal} onChange={event=>setWeekGoal(event.target.value)} placeholder={String(goal('WEEK',week)??'Horas')}/>
        <button className="primary" disabled={busy||targetRefreshFailed||!canEditTargets}>Guardar</button>
      </form>
      <form className="card general-target" onSubmit={event=>saveTarget(event,'MONTH',view,monthGoal)}>
        <h3>Horas esperadas · mes</h3>
        <input aria-label="Horas esperadas mes" type="number" min="0" step="0.25" required value={monthGoal} onChange={event=>setMonthGoal(event.target.value)} placeholder={String(goal('MONTH',view)??'Horas')}/>
        <button className="primary" disabled={busy||targetRefreshFailed||!canEditTargets}>Guardar</button>
      </form>
      <button className="ghost" type="button" onClick={()=>setEditingGoals(false)}>Cerrar objetivos</button>
    </div>}
    <section className="card roster-panel">
      <div className="roster-panel-head">
        <div><h3>{rosterMode==='calendar'?'Calendario semanal':'Planilla quincenal de horarios'}</h3><p className="section-copy">Planifica intervalos y registra las horas reales por empleado y día, sin mezclar ambos datos.</p></div>
        <div className="roster-view-switch" role="group" aria-label="Vista de horarios">
          <button type="button" aria-pressed={rosterMode==='calendar'} disabled={busy||!!planEdit||!!edit} onClick={()=>setRosterMode('calendar')}>Calendario</button>
          <button type="button" aria-pressed={rosterMode==='sheet'} disabled={busy||!!planEdit||!!edit} onClick={()=>setRosterMode('sheet')}>Planilla</button>
        </div>
        <label className="roster-search">Buscar empleado o puesto<input type="search" maxLength={250} disabled={!!planEdit} value={search} onChange={event=>setSearch(event.target.value)} placeholder="Buscar…"/></label>
      </div>
      {rosterMode==='sheet'?<RosterSpreadsheet days={roster.days} rows={visibleRows} filter={search} exportReady={shiftRead.status==='ready'} today={today}
        totals={day=>planRead.data?.filter(plan=>plan.startsAt.slice(0,10)===day).reduce((sum,plan)=>sum+plan.plannedMinutes,0)}
        known={planRead.data!==undefined} ready={canEditPlans} busy={busy} loading={employeeRead.status==='loading'||planRead.status==='loading'}
        draft={planEdit} result={planResult} confirmRemoval={confirmRemoval} open={openPlan} requestRemoval={value=>{openPlan(value);setConfirmRemoval(true)}} change={value=>{setPlanEdit(value);setPlanResult(null)}}
        save={()=>savePlan()} remove={removePlan} confirm={setConfirmRemoval} refresh={()=>void run(()=>refreshAfterShiftWrite(planRead.reload),handlePlanResult)}
        cancelAndReload={()=>{openPlan(null);planRead.retry()}} emptyMessage={query?'No hay empleados para esta búsqueda.':people===undefined?'Empleados no disponibles.':'No hay empleados activos ni turnos en esta quincena.'}/>:<>
      <div className="roster-legend">
        <span><i className="roster-key roster-key-planned"/> Planificado</span>
        <span><i className="roster-key roster-key-shift"/> Horas registradas</span>
        <span><i className="roster-key"/> Sin registro</span>
        <span>El coste utiliza las tarifas horarias registradas.</span>
      </div>
      {shifts===undefined&&<p role="status">Calendario no disponible hasta confirmar los turnos del período.</p>}
      <div className="roster-scroll" role="region" aria-label="Calendario semanal de empleados, desplazable" tabIndex={0} aria-busy={shiftRead.status==='loading'||employeeRead.status==='loading'||planRead.status==='loading'}>
        <table className="roster-table">
          <caption className="roster-sr-only">Turnos planificados y horas registradas por persona, del {week} al {addDays(week,6)}</caption>
          <thead><tr><th scope="col" className="roster-person-col">Personas <small>{visibleRows.length}{query?' de '+roster.rows.length:''}</small></th>
            {roster.days.map((day,i)=><th key={day} scope="col" className={day===today?'roster-today':''}>
              <span>{weekdays[i]}</span><strong>{dateLabel.format(calendarDate(day))}</strong>{day===today&&<small>Hoy</small>}
            </th>)}
          </tr></thead>
          <tbody>
            <tr className="roster-totals"><th scope="row">Horas planificadas</th>{roster.days.map(day=><td key={day}>{plannedHours(planRead.data?.filter(plan=>plan.startsAt.slice(0,10)===day).reduce((sum,plan)=>sum+plan.plannedMinutes,0))}</td>)}</tr>
            <tr className="roster-totals"><th scope="row">Horas registradas</th>{roster.days.map(day=><td key={day}>{rosterHours(shifts===undefined?undefined:laborTotals(shifts,rates,day,day).hours)}</td>)}</tr>
            <tr className="roster-totals"><th scope="row">Coste registrado</th>{roster.days.map(day=>{
              const total = shifts===undefined||people===undefined?undefined:laborTotals(shifts,rates,day,day)
              return <td key={day}>{total===undefined?'—':euro.format(total.cost)}{total?.missingRateCount ? <small>Parcial · sin tarifa</small>:null}</td>
            })}</tr>
            {visibleRows.map(row=><tr key={row.id}>
              <th scope="row" className="roster-person-col">
                <div className="roster-person"><span aria-hidden="true" className="roster-avatar">{row.name.trim().split(/\s+/).slice(0,2).map(part=>part[0]).join('').toUpperCase()}</span>
                  <div><strong>{row.name}</strong><small>{row.position||'Puesto no registrado'}{row.active===false?' · Inactivo':''}</small><span className="roster-person-hours">{plannedHours(row.plannedMinutes)} <small>plan</small> · {rosterHours(row.hours)} <small>reg.</small></span></div>
                </div>
              </th>
              {roster.days.map(day=>{
                const shift = row.entries.get(day)
                const registered = !!shift && shift.hours>0
                const disabled = busy||!canEditShifts||row.active===undefined||(!shift&&row.active!==true)
                const date = longDate.format(calendarDate(day))
                return <td key={day} className={day===today?'roster-today-cell':''}>
                  {row.plans.get(day)?.map(plan=><button key={plan.id} className="roster-plan" disabled={busy||!canEditPlans||row.active===undefined}
                    aria-label={'Editar planificación de '+row.name+', '+date+', '+plannedRange(plan)}
                    onClick={()=>openPlan({employeeId:row.id,day,start:plan.startsAt.slice(11,16),end:plan.endsAt.slice(11,16),overnight:plan.endsAt.slice(0,10)!==day,note:plan.note||'',existing:plan})}>
                    <span>{row.position||'Planificado'}</span><strong>{plannedRange(plan)}</strong>{plan.note&&<small>{plan.note}</small>}
                  </button>)}
                  {planRead.data===undefined?<span className="roster-empty">Plan —</span>:<button className="roster-add-plan" disabled={busy||!canEditPlans||row.active!==true} aria-label={'Planificar turno de '+row.name+', '+date}
                    onClick={()=>openPlan({employeeId:row.id,day,start:'',end:'',overnight:false,note:''})}>+ Planificar</button>}
                  {registered ? <button className="roster-shift" disabled={disabled} aria-label={'Editar turno de '+row.name+', '+date+', '+rosterHours(shift.hours)}
                    onClick={()=>openShift({day,employeeId:row.id,hours:String(shift.hours),note:shift.note||'',locked:true,existing:true})}>
                    <span>Registrado</span><strong>{rosterHours(shift.hours)}</strong>{shift.note&&<small>{shift.note}</small>}
                  </button>:shifts===undefined?<span className="roster-empty">—</span>:<button className="roster-add" disabled={disabled} aria-label={'Agregar turno de '+row.name+', '+date}
                    onClick={()=>openShift({day,employeeId:row.id,hours:shift?String(shift.hours):'',note:shift?.note||'',locked:true,existing:!!shift})}><span aria-hidden="true">+ Registrar horas</span></button>}
                </td>
              })}
            </tr>)}
            {visibleRows.length===0&&<tr><td className="roster-empty-message" colSpan={8}>{query?'No hay empleados para esta búsqueda.':people===undefined?'Empleados no disponibles.':'No hay empleados activos ni turnos esta semana.'}</td></tr>}
          </tbody>
        </table>
      </div>
      </>}
      <p className="section-copy">Las horas planificadas corresponden al día de inicio ( +1 indica salida al día siguiente). No son fichajes y no alimentan propinas. Los totales incluyen a todos los empleados; no se estiman ventas.</p>
    </section>
    {rosterMode==='calendar'&&planEdit&&<div className="modal-backdrop">
      <form className="modal labor-editor" role="dialog" aria-modal="true" aria-labelledby="plan-editor-title" onSubmit={savePlan}>
        <div className="modal-head"><h2 id="plan-editor-title">{planEdit.existing?'Editar planificación':'Planificar turno'} · {planEdit.day}</h2>
          <button type="button" aria-label="Cerrar planificación" disabled={busy||planNeedsReload} onClick={()=>openPlan(null)}>×</button></div>
        {planResult?.status==='write-failed'&&<p className="error" role="alert">{planResult.message}</p>}
        {planNeedsReload?<><p role="alert" className="error">La operación pudo haberse aplicado o el turno cambió. Recarga antes de volver a guardar.</p><button type="button" className="primary" disabled={busy} onClick={()=>{openPlan(null);planRead.retry()}}>Descartar y recargar planificación</button></>:planResult?.status==='refresh-failed'?<>
          <p className="error" role="status">La operación se guardó, pero no se pudo actualizar la planificación. {planResult.message}</p>
          <button type="button" className="primary" disabled={busy} onClick={()=>void run(()=>refreshAfterShiftWrite(planRead.reload),handlePlanResult)}>Reintentar actualización</button>
        </>:<>
          <p><strong>{people?.find(person=>person.id===planEdit.employeeId)?.name}</strong> · Europe/Dublin</p>
          <label>Hora de inicio<input required type="time" value={planEdit.start} disabled={busy||!canEditPlans} onChange={event=>setPlanEdit({...planEdit,start:event.target.value})}/></label>
          <label>Hora de fin<input required type="time" value={planEdit.end} disabled={busy||!canEditPlans} onChange={event=>setPlanEdit({...planEdit,end:event.target.value})}/></label>
          <label className="roster-overnight"><input type="checkbox" checked={planEdit.overnight} disabled={busy||!canEditPlans} onChange={event=>setPlanEdit({...planEdit,overnight:event.target.checked})}/> Termina al día siguiente (+1)</label>
          <label>Nota<input value={planEdit.note} maxLength={250} disabled={busy||!canEditPlans} onChange={event=>setPlanEdit({...planEdit,note:event.target.value})}/></label>
          <p className="labor-editor-hint">La planificación no modifica las horas registradas ni el reparto de propinas.</p>
          <button type="submit" className="primary" disabled={busy||!canEditPlans||people?.find(person=>person.id===planEdit.employeeId)?.active!==true}>Guardar planificación</button>
          {planEdit.existing&&(confirmRemoval?<div className="roster-delete">
            <p>¿Eliminar este turno planificado? Las horas registradas no se modificarán.</p>
            <button type="button" className="secondary" disabled={busy||!canEditPlans} onClick={removePlan}>Confirmar eliminación</button>
            <button type="button" className="ghost" disabled={busy} onClick={()=>setConfirmRemoval(false)}>Cancelar</button>
          </div>:<button type="button" className="ghost roster-delete-action" disabled={busy||!canEditPlans} onClick={()=>setConfirmRemoval(true)}>Eliminar planificación</button>)}
          {planResult?.status==='write-failed'&&<button type="button" className="ghost" disabled={busy} onClick={()=>{openPlan(null);planRead.retry()}}>Cerrar y recargar planificación</button>}
        </>}
      </form>
    </div>}
    {edit && <div className="modal-backdrop">
      <form className="modal labor-editor" role="dialog" aria-modal="true" aria-labelledby="shift-editor-title" onSubmit={saveShift}>
        <div className="modal-head"><h2 id="shift-editor-title">{edit.existing?'Editar horas':'Registrar horas'} · {edit.day}</h2>
          <button type="button" aria-label="Cerrar editor" disabled={busy} onClick={()=>openShift(null)}>×</button></div>
        {writeResult?.status === 'write-failed' && <p className="error" role="alert">{writeResult.message}</p>}
        {savedWithoutRefresh && <p className="error" role="status">El turno se guardó, pero no se pudo actualizar el calendario. {writeResult.message}</p>}
        {!savedWithoutRefresh && <>
          <label>Empleado<select required disabled={edit.locked||busy||!canEditShifts} value={edit.employeeId} onChange={event=>setEdit({...edit,employeeId:Number(event.target.value)})}>
            <option value="0">Seleccionar</option>
            {(people??[]).filter(person=>person.active||person.id===edit.employeeId).map(person=><option key={person.id} value={person.id}>{person.name}</option>)}
          </select></label>
          <label>Horas<input required disabled={busy||!canEditShifts} type="number" min="0" max="24" step="0.25" value={edit.hours}
            onChange={event=>setEdit({...edit,hours:event.target.value})}/></label>
          <label>Nota<input disabled={busy||!canEditShifts} maxLength={250} value={edit.note} onChange={event=>setEdit({...edit,note:event.target.value})}/></label>
          <p className="labor-editor-hint">Introduce 0 horas para anular un turno existente.</p>
          <button className="primary" disabled={busy||!canEditShifts||!edit.employeeId}>{busy?'Guardando…':'Guardar turno'}</button>
        </>}
        {savedWithoutRefresh && <button className="primary" disabled={busy} type="button"
          onClick={()=>void run(()=>refreshAfterShiftWrite(shiftRead.reload),handleShiftResult)}>Reintentar actualización</button>}
      </form>
    </div>}
    <p className="section-copy">Los empleados se crean y editan en <Link to="/general/employees">Empleados</Link>.</p>
  </div>
}
