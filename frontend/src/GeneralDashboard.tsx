import {useEffect,useState} from 'react'
import {Link} from 'react-router-dom'
import {generalApi,tipsApi} from './api'
import type {ShiftEntry,TipPeriod} from './types'
import './general.css'

const euro=new Intl.NumberFormat('en-IE',{style:'currency',currency:'EUR'})
const day=(offset:number)=>{const today=new Intl.DateTimeFormat('sv-SE',{timeZone:'Europe/Dublin',year:'numeric',month:'2-digit',day:'2-digit'}).format(new Date());const d=new Date(`${today}T12:00:00Z`);d.setUTCDate(d.getUTCDate()+offset);return d.toISOString().slice(0,10)}

export default function GeneralDashboard(){
 const [periods,setPeriods]=useState<TipPeriod[]>([]),[shifts,setShifts]=useState<ShiftEntry[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('')
 useEffect(()=>{let active=true;Promise.all([tipsApi.periods(),generalApi.shifts(day(-13),day(0))]).then(([p,s])=>{if(active){setPeriods(p);setShifts(s)}}).catch(e=>{if(active)setError(e instanceof Error?e.message:'No se pudo cargar el resumen.')}).finally(()=>{if(active)setLoading(false)});return()=>{active=false}},[])
 const drafts=periods.filter(p=>p.status==='DRAFT'),pending=periods.filter(p=>p.status==='CONFIRMED')
 const latest=periods[0],hours=shifts.reduce((sum,s)=>sum+s.hours,0),people=new Set(shifts.filter(s=>s.hours>0).map(s=>s.employeeId)).size
 const pendingCash=pending.reduce((sum,p)=>sum+p.week1.rounded+p.week2.rounded,0)
 return <div className="general-page"><p className="section-copy">Resumen de propinas y horas registradas. Los datos de caja aparecerán cuando se implemente el cierre diario.</p>{error&&<div className="error" role="alert">{error}</div>}{loading?<p>Cargando resumen…</p>:<><div className="general-metrics"><Link to="/general/cash-tips" className="card"><small>Repartos en borrador</small><strong>{drafts.length}</strong><span>Revisar propinas y horas</span></Link><Link to="/general/cash-tips" className="card"><small>Repartos por pagar</small><strong>{pending.length}</strong><span>{euro.format(pendingCash)} asignados en efectivo</span></Link><Link to="/general/shifts" className="card"><small>Últimos 14 días</small><strong>{hours.toFixed(2)} h</strong><span>{people} empleados con horas</span></Link></div><div className="grid-two"><article className="card"><div className="card-head"><h3>Último reparto</h3><span>{latest?.status||'Sin períodos'}</span></div>{latest?<><p>Inicio: {latest.startDate}</p><p>Propinas registradas: <strong>{euro.format(latest.week1.cash+latest.week2.cash)}</strong></p><p>Remanente: {euro.format(latest.week1.remainder+latest.week2.remainder)}</p><Link className="ghost" to={`/general/cash-tips?period=${latest.id}`}>Ver reparto</Link></>:<p>Todavía no hay repartos creados.</p>}</article><article className="card"><div className="card-head"><h3>Pendientes</h3></div>{pending.length===0&&drafts.length===0?<p>Sin repartos pendientes.</p>:<ul className="general-pending">{pending.map(p=><li key={p.id}><span>{p.startDate} · Confirmado, pendiente de pago</span><Link to={`/general/cash-tips?period=${p.id}`}>Abrir</Link></li>)}{drafts.map(p=><li key={p.id}><span>{p.startDate} · Borrador{p.errors.length?` · ${p.errors.length} avisos`:''}</span><Link to={`/general/cash-tips?period=${p.id}`}>Abrir</Link></li>)}</ul>}</article></div></>}</div>
}
