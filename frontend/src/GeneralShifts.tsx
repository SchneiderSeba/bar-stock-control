import {useEffect,useState,type FormEvent} from 'react'
import {Link} from 'react-router-dom'
import {generalApi,tipsApi} from './api'
import type {ShiftEntry,TipEmployee} from './types'
import './general.css'

const addDays=(value:string,days:number)=>{const date=new Date(`${value}T12:00:00Z`);date.setUTCDate(date.getUTCDate()+days);return date.toISOString().slice(0,10)}
const today=()=>new Intl.DateTimeFormat('sv-SE',{timeZone:'Europe/Dublin',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date())

export default function GeneralShifts(){
 const [start,setStart]=useState(()=>addDays(today(),-13)),[entries,setEntries]=useState<ShiftEntry[]>([]),[employees,setEmployees]=useState<TipEmployee[]>([])
 const [employeeId,setEmployeeId]=useState(0),[day,setDay]=useState(today()),[hours,setHours]=useState(''),[note,setNote]=useState(''),[editingId,setEditingId]=useState<number>()
 const [loading,setLoading]=useState(true),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const end=addDays(start,13)
 useEffect(()=>{let active=true;setLoading(true);Promise.all([generalApi.shifts(start,addDays(start,13)),tipsApi.employees()]).then(([shifts,people])=>{if(active){setEntries(shifts);setEmployees(people)}}).catch(e=>{if(active)setError(e instanceof Error?e.message:'No se pudieron cargar las horas.')}).finally(()=>{if(active)setLoading(false)});return()=>{active=false}},[start])
 async function save(event:FormEvent){event.preventDefault();if(day<start||day>end){setError('El día debe estar dentro del rango visible.');return}setBusy(true);setError('')
  try{const saved=await generalApi.saveShift({employeeId,day,hours:Number(hours),note});setEntries(current=>[...current.filter(e=>e.id!==saved.id),saved].sort((a,b)=>a.day.localeCompare(b.day)||a.employeeName.localeCompare(b.employeeName)));setHours('');setNote('');setEditingId(undefined)}
  catch(e){setError(e instanceof Error?e.message:'No se pudieron guardar las horas.')}finally{setBusy(false)}
 }
 const total=entries.reduce((sum,e)=>sum+e.hours,0)
 return <div className="general-page"><article className="card"><div className="card-head"><h3>Horas reales</h3><span>{start} — {end}</span></div><p className="section-copy">Registra las horas trabajadas por empleado y día. Puedes copiarlas a un reparto de propinas en borrador; las horas ya cargadas manualmente en ese reparto se conservan.</p>
  <div className="general-range"><button className="ghost" onClick={()=>setStart(addDays(start,-14))}>← 14 días</button><label>Desde <input type="date" value={start} onChange={e=>setStart(e.target.value)}/></label><button className="ghost" onClick={()=>setStart(addDays(start,14))}>14 días →</button></div>
  {error&&<div className="error" role="alert">{error}</div>}
  <form className="shift-form" onSubmit={save}><label>Empleado<select required disabled={editingId!==undefined} value={employeeId} onChange={e=>setEmployeeId(Number(e.target.value))}><option value={0}>Seleccionar</option>{employees.filter(e=>e.active||e.id===employeeId).map(e=><option key={e.id} value={e.id}>{e.name}</option>)}</select></label><label>Día<input type="date" disabled={editingId!==undefined} min={start} max={end} required value={day} onChange={e=>setDay(e.target.value)}/></label><label>Horas<input type="number" min="0" max="24" step="0.25" required value={hours} onChange={e=>setHours(e.target.value)}/></label><label>Nota<input value={note} maxLength={250} onChange={e=>setNote(e.target.value)} placeholder="Opcional"/></label><button className="primary" disabled={busy||!employeeId}>{busy?'Guardando…':editingId!==undefined?'Guardar corrección':'Guardar horas'}</button>{editingId!==undefined&&<button type="button" className="ghost" onClick={()=>{setEditingId(undefined);setHours('');setNote('')}}>Cancelar</button>}</form>
  <p className="form-note">Para corregir un registro, pulsa Editar y guarda la nueva cantidad. Usa 0 horas para indicar que no hubo turno. Los empleados se administran en <Link to="/general/cash-tips">Cash Tip Payout</Link>.</p>
 </article><article className="card"><div className="card-head"><h3>Turnos registrados</h3><span>{total.toFixed(2)} h · {entries.length} registros</span></div>{loading?<p>Cargando turnos…</p>:<div className="table-wrap"><table><thead><tr><th>Día</th><th>Empleado</th><th>Horas</th><th>Nota</th><th></th></tr></thead><tbody>{entries.map(e=><tr key={e.id}><td>{e.day}</td><td>{e.employeeName}</td><td>{e.hours}</td><td>{e.note||'—'}</td><td><button className="ghost" onClick={()=>{setEditingId(e.id);setEmployeeId(e.employeeId);setDay(e.day);setHours(String(e.hours));setNote(e.note||'')}}>Editar</button></td></tr>)}{entries.length===0&&<tr><td colSpan={5} className="empty">No hay horas registradas en este rango.</td></tr>}</tbody></table></div>}</article></div>
}
