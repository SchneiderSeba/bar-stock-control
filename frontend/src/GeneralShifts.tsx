import {useCallback,useMemo,useRef,useState,type FormEvent} from 'react'
import {Link} from 'react-router-dom'
import {generalApi} from './api'
import {addDays,businessToday,endOfMonth,euro,formatMonth,laborTotals,reviewTarget,startOfMonth,startOfWeek} from './businessCalendar'
import {refreshAfterShiftWrite,saveAndRefreshShift,type ShiftWriteResult} from './shiftSave'
import type {ShiftEntry} from './types'
import {useScopedRead} from './useScopedRead'
import './general.css'

type ShiftDraft = {day:string; employeeId:number; hours:string; note:string; locked?:boolean}
const weekdays = ['Lun','Mar','Mié','Jue','Vie','Sáb','Dom']

export default function GeneralShifts(){
  const [view,setView] = useState(() => startOfMonth(businessToday()))
  const [weekDate,setWeekDate] = useState(businessToday)
  const [edit,setEdit] = useState<ShiftDraft|null>(null)
  const [writeResult,setWriteResult] = useState<ShiftWriteResult|null>(null)
  const [weekGoal,setWeekGoal] = useState('')
  const [monthGoal,setMonthGoal] = useState('')
  const [busy,setBusy] = useState(false)
  const [error,setError] = useState('')
  const [targetRefreshFailed,setTargetRefreshFailed] = useState(false)
  const [editingGoals,setEditingGoals] = useState(false)
  const writing = useRef(false)
  const first = startOfWeek(view), last = addDays(first,41), week = startOfWeek(weekDate)
  const range = first + '/' + last
  const fetchShifts = useCallback(()=>generalApi.shifts(first,last),[first,last])
  const fetchTargets = useCallback(()=>generalApi.targets(first,last),[first,last])
  const shiftRead = useScopedRead(range,fetchShifts)
  // Account changes remount the app; switching workspace reloads the document.
  const employeeRead = useScopedRead('employees',generalApi.employees)
  const targetRead = useScopedRead(range,fetchTargets)
  const shifts=shiftRead.data, people=employeeRead.data, targets=targetRead.data
  const canEditShifts=shiftRead.status==='ready'&&employeeRead.status==='ready'
  const canEditTargets=targetRead.status==='ready'
  const rates = useMemo(() => new Map((people??[]).map(person => [person.id,person.hourlyCost])), [people])
  const shiftsByDay = useMemo(() => {
    const index = new Map<string,ShiftEntry[]>()
    for (const shift of shifts??[]) {
      if (shift.hours <= 0) continue
      const day = index.get(shift.day)
      if (day) day.push(shift); else index.set(shift.day,[shift])
    }
    return index
  }, [shifts])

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

  function selectMonth(day:string) {
    setView(startOfMonth(day))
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

  const savedWithoutRefresh = writeResult?.status === 'refresh-failed'
  return <div className="general-page">
    <div className="general-range">
      <button className="ghost" disabled={busy||!!edit} onClick={()=>{const day = startOfMonth(addDays(view,-1)); selectMonth(day)}}>← Anterior</button>
      <h2>{formatMonth(view)}</h2>
      <button className="ghost" disabled={busy||!!edit} onClick={()=>selectMonth(addDays(endOfMonth(view),1))}>Siguiente →</button>
      <button className="ghost" disabled={busy||!!edit} onClick={()=>selectMonth(businessToday())}>Hoy</button>
    </div>
    {error && <div className="error" role="alert">{error}{targetRefreshFailed && <button className="ghost" disabled={busy} type="button"
      onClick={()=>void run(()=>refreshAfterShiftWrite(targetRead.reload),handleTargetResult)}>Reintentar actualización</button>}</div>}
    {sourceStatus('Turnos',shiftRead)}
    {sourceStatus('Empleados',employeeRead)}
    {sourceStatus('Objetivos',targetRead)}
    <div className="grid-two">{summary(week === startOfWeek(businessToday()) ? 'Esta semana' : 'Semana seleccionada',week,addDays(week,6),'WEEK')}{summary(formatMonth(view),view,endOfMonth(view),'MONTH')}</div>
    {editingGoals && <div className="grid-two">
      <form className="card general-target" onSubmit={event=>saveTarget(event,'WEEK',week,weekGoal)}>
        <h3>Horas esperadas · semana {week}</h3>
        <input aria-label="Seleccionar semana" type="date" disabled={busy} min={first} max={last} value={weekDate} onChange={event=>{if(event.target.value>=first&&event.target.value<=last){setWeekDate(event.target.value);setWeekGoal('')}}}/>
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
    <section className="card">
      <h3>Calendario de turnos</h3>
      <p className="section-copy">Pulsa + para agregar; pulsa una tarjeta para corregir las horas. Usa 0 horas para anular un turno.</p>
      {shifts===undefined&&<p role="status">Calendario no disponible hasta confirmar los turnos del período.</p>}
      <div className="labor-calendar" aria-busy={shiftRead.status==='loading'}>
        {weekdays.map(day=><strong key={day}>{day}</strong>)}
        {Array.from({length:42},(_,i)=>addDays(first,i)).map(day=><div key={day} className={'labor-day ' + (startOfMonth(day)!==view?'outside':'')}>
          <div className="labor-day-head"><b>{day.slice(8)}</b><button aria-label={'Agregar turno ' + day} disabled={busy||!canEditShifts}
            onClick={()=>openShift({day,employeeId:0,hours:'',note:''})}>+</button></div>
          {shiftsByDay.get(day)?.map(shift=><button key={shift.id} className="labor-shift" disabled={busy||!canEditShifts}
            onClick={()=>openShift({day,employeeId:shift.employeeId,hours:String(shift.hours),note:shift.note||'',locked:true})}>
            <b>{shift.employeeName}</b><span>{shift.hours} h</span>
          </button>)}
        </div>)}
      </div>
    </section>
    {edit && <div className="modal-backdrop">
      <form className="modal labor-editor" role="dialog" aria-modal="true" aria-labelledby="shift-editor-title" onSubmit={saveShift}>
        <div className="modal-head"><h2 id="shift-editor-title">{edit.locked?'Editar turno':'Nuevo turno'} · {edit.day}</h2>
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
