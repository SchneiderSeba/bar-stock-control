import {useCallback,useEffect,useMemo,useRef,useState,type FormEvent} from 'react'
import {Link} from 'react-router-dom'
import {generalApi} from './api'
import {addDays,businessToday,endOfMonth,euro,formatMonth,laborTotals,reviewTarget,startOfMonth,startOfWeek} from './businessCalendar'
import {refreshAfterShiftWrite,saveAndRefreshShift,type ShiftWriteResult} from './shiftSave'
import type {LaborEmployee,LaborTarget,ShiftEntry} from './types'
import './general.css'

type ShiftDraft = {day:string; employeeId:number; hours:string; note:string; locked?:boolean}
type Workspace = {shifts:ShiftEntry[]; people:LaborEmployee[]; targets:LaborTarget[]}
const weekdays = ['Lun','Mar','Mié','Jue','Vie','Sáb','Dom']

export default function GeneralShifts(){
  const [view,setView] = useState(() => startOfMonth(businessToday()))
  const [weekDate,setWeekDate] = useState(businessToday)
  const [{shifts,people,targets},setWorkspace] = useState<Workspace>({shifts:[],people:[],targets:[]})
  const [edit,setEdit] = useState<ShiftDraft|null>(null)
  const [writeResult,setWriteResult] = useState<ShiftWriteResult|null>(null)
  const [weekGoal,setWeekGoal] = useState('')
  const [monthGoal,setMonthGoal] = useState('')
  const [busy,setBusy] = useState(false)
  const [error,setError] = useState('')
  const [targetRefreshFailed,setTargetRefreshFailed] = useState(false)
  const [editingGoals,setEditingGoals] = useState(false)
  const latestRead = useRef(0)
  const writing = useRef(false)
  const first = startOfWeek(view), last = addDays(first,41), week = startOfWeek(weekDate)
  const rates = useMemo(() => new Map(people.map(person => [person.id,person.hourlyCost])), [people])
  const shiftsByDay = useMemo(() => {
    const index = new Map<string,ShiftEntry[]>()
    for (const shift of shifts) {
      if (shift.hours <= 0) continue
      const day = index.get(shift.day)
      if (day) day.push(shift); else index.set(shift.day,[shift])
    }
    return index
  }, [shifts])

  const reload = useCallback(async () => {
    const read = ++latestRead.current
    try {
      const [shifts,people,targets] = await Promise.all([
        generalApi.shifts(first,last), generalApi.employees(), generalApi.targets(first,last),
      ])
      if (read === latestRead.current) setWorkspace({shifts,people,targets})
    } catch (error) {
      if (read === latestRead.current) throw error
    }
  }, [first,last])

  useEffect(() => {
    setError('')
    setTargetRefreshFailed(false)
    let active = true
    void reload().catch(error => {
      if (active) setError(error instanceof Error ? error.message : 'No se pudieron cargar los turnos')
    })
    return () => {active = false; ++latestRead.current}
  }, [reload])

  async function run<T>(action:()=>Promise<T>, done:(result:T)=>void) {
    if (writing.current) return
    writing.current = true
    setBusy(true)
    try {done(await action())}
    finally {writing.current = false; setBusy(false)}
  }

  function openShift(value:ShiftDraft|null) {
    setWriteResult(null)
    setEdit(value)
  }

  function handleShiftResult(result:ShiftWriteResult) {
    setWriteResult(result)
    if (result.status === 'saved') openShift(null)
  }

  function saveShift(event:FormEvent) {
    event.preventDefault()
    if (!edit || !edit.employeeId || writeResult?.status === 'refresh-failed') return
    void run(() => saveAndRefreshShift(
      () => generalApi.saveShift({day:edit.day,employeeId:edit.employeeId,hours:Number(edit.hours),note:edit.note}),
      reload,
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
    if (targetRefreshFailed) return
    void run(() => saveAndRefreshShift(
      () => generalApi.saveTarget({periodType,startDate,expectedHours:Number(expectedHours)}),
      reload,
    ),handleTargetResult)
  }

  function selectMonth(day:string) {
    setView(startOfMonth(day))
    setWeekDate(day)
  }

  function goal(type:'WEEK'|'MONTH',start:string) {
    return targets.find(target => target.periodType === type && target.startDate === start)?.expectedHours
  }

  function summary(label:string,start:string,end:string,type:'WEEK'|'MONTH'){
    const {hours,cost,missingRateCount} = laborTotals(shifts,rates,start,end)
    const expected = goal(type,start)
    const {difference,progress} = reviewTarget(hours,expected)
    return <article className="card shift-summary">
      <div className="shift-summary-head">
        <div><strong>{label}</strong><small>{type==='WEEK'?'Desde ' + start.slice(8):'Mes seleccionado'}</small></div>
        <button className="shift-goal-pill" type="button" onClick={()=>setEditingGoals(true)}>◎ Objetivo {expected??'—'} h</button>
      </div>
      <div className="shift-summary-number"><strong>{hours.toFixed(1)}</strong><span> / {expected??'—'} h</span></div>
      {progress !== undefined && <div className="shift-progress" role="progressbar" aria-label={label + ': avance hacia el objetivo'} aria-valuenow={progress}>
        <span style={{width:progress + '%'}}/>
      </div>}
      <div className="shift-summary-foot">
        <span>{difference === undefined ? 'Sin meta' : difference === 0 ? 'Meta alcanzada' : difference > 0
          ? 'Exceso ' + difference.toFixed(1) + ' h' : 'Faltan ' + Math.abs(difference).toFixed(1) + ' h'}</span>
        <span>{missingRateCount ? 'Coste parcial ' : 'Coste '}<b>{euro.format(cost)}</b></span>
      </div>
    </article>
  }

  const savedWithoutRefresh = writeResult?.status === 'refresh-failed'
  return <div className="general-page">
    <div className="general-range">
      <button className="ghost" disabled={busy} onClick={()=>{const day = startOfMonth(addDays(view,-1)); selectMonth(day)}}>← Anterior</button>
      <h2>{formatMonth(view)}</h2>
      <button className="ghost" disabled={busy} onClick={()=>selectMonth(addDays(endOfMonth(view),1))}>Siguiente →</button>
      <button className="ghost" disabled={busy} onClick={()=>selectMonth(businessToday())}>Hoy</button>
    </div>
    {error && <div className="error" role="alert">{error}{targetRefreshFailed && <button className="ghost" disabled={busy} type="button"
      onClick={()=>void run(()=>refreshAfterShiftWrite(reload),handleTargetResult)}>Reintentar actualización</button>}</div>}
    <div className="grid-two">{summary(week === startOfWeek(businessToday()) ? 'Esta semana' : 'Semana seleccionada',week,addDays(week,6),'WEEK')}{summary(formatMonth(view),view,endOfMonth(view),'MONTH')}</div>
    {editingGoals && <div className="grid-two">
      <form className="card general-target" onSubmit={event=>saveTarget(event,'WEEK',week,weekGoal)}>
        <h3>Horas esperadas · semana {week}</h3>
        <input aria-label="Seleccionar semana" type="date" min={first} max={last} value={weekDate} onChange={event=>{if(event.target.value)setWeekDate(event.target.value)}}/>
        <input aria-label="Horas esperadas semana" type="number" min="0" step="0.25" required value={weekGoal} onChange={event=>setWeekGoal(event.target.value)} placeholder={String(goal('WEEK',week)??'Horas')}/>
        <button className="primary" disabled={busy||targetRefreshFailed}>Guardar</button>
      </form>
      <form className="card general-target" onSubmit={event=>saveTarget(event,'MONTH',view,monthGoal)}>
        <h3>Horas esperadas · mes</h3>
        <input aria-label="Horas esperadas mes" type="number" min="0" step="0.25" required value={monthGoal} onChange={event=>setMonthGoal(event.target.value)} placeholder={String(goal('MONTH',view)??'Horas')}/>
        <button className="primary" disabled={busy||targetRefreshFailed}>Guardar</button>
      </form>
      <button className="ghost" type="button" onClick={()=>setEditingGoals(false)}>Cerrar objetivos</button>
    </div>}
    <section className="card">
      <h3>Calendario de turnos</h3>
      <p className="section-copy">Pulsa + para agregar; pulsa una tarjeta para corregir las horas. Usa 0 horas para anular un turno.</p>
      <div className="labor-calendar">
        {weekdays.map(day=><strong key={day}>{day}</strong>)}
        {Array.from({length:42},(_,i)=>addDays(first,i)).map(day=><div key={day} className={'labor-day ' + (startOfMonth(day)!==view?'outside':'')}>
          <div className="labor-day-head"><b>{day.slice(8)}</b><button aria-label={'Agregar turno ' + day} disabled={busy}
            onClick={()=>openShift({day,employeeId:0,hours:'',note:''})}>+</button></div>
          {shiftsByDay.get(day)?.map(shift=><button key={shift.id} className="labor-shift" disabled={busy}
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
          <label>Empleado<select required disabled={edit.locked||busy} value={edit.employeeId} onChange={event=>setEdit({...edit,employeeId:Number(event.target.value)})}>
            <option value="0">Seleccionar</option>
            {people.filter(person=>person.active||person.id===edit.employeeId).map(person=><option key={person.id} value={person.id}>{person.name}</option>)}
          </select></label>
          <label>Horas<input required disabled={busy} type="number" min="0" max="24" step="0.25" value={edit.hours}
            onChange={event=>setEdit({...edit,hours:event.target.value})}/></label>
          <label>Nota<input disabled={busy} maxLength={250} value={edit.note} onChange={event=>setEdit({...edit,note:event.target.value})}/></label>
          <p className="labor-editor-hint">Introduce 0 horas para anular un turno existente.</p>
          <button className="primary" disabled={busy||!edit.employeeId}>{busy?'Guardando…':'Guardar turno'}</button>
        </>}
        {savedWithoutRefresh && <button className="primary" disabled={busy} type="button"
          onClick={()=>void run(()=>refreshAfterShiftWrite(reload),handleShiftResult)}>Reintentar actualización</button>}
      </form>
    </div>}
    <p className="section-copy">Los empleados se crean y editan en <Link to="/general/employees">Empleados</Link>.</p>
  </div>
}
