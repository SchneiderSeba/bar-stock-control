import {useEffect,useState} from 'react'
import {Link} from 'react-router-dom'
import {Bar,CartesianGrid,ComposedChart,Legend,Line,ResponsiveContainer,Tooltip,XAxis,YAxis} from 'recharts'
import {generalApi,tipsApi} from './api'
import {addDays,businessToday,euro,laborTotals,reviewTarget,startOfWeek} from './businessCalendar'
import type {LaborEmployee,LaborTarget,ShiftEntry,TipPeriod} from './types'
import './general.css'

export default function GeneralDashboard(){
 const [periods,setPeriods]=useState<TipPeriod[]>([]),[shifts,setShifts]=useState<ShiftEntry[]>([]),[people,setPeople]=useState<LaborEmployee[]>([]),[targets,setTargets]=useState<LaborTarget[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('')
 const today = businessToday(), monday = startOfWeek(today)
 const first = addDays(monday,-21), last = addDays(monday,6)
 useEffect(()=>{let active=true;Promise.all([tipsApi.periods(),generalApi.shifts(first,last),generalApi.employees(),generalApi.targets(first,last)]).then(([p,s,e,t])=>{if(active){setPeriods(p);setShifts(s);setPeople(e);setTargets(t)}}).catch(e=>{if(active)setError(e.message)}).finally(()=>{if(active)setLoading(false)});return()=>{active=false}},[first,last])
 const drafts=periods.filter(p=>p.status==='DRAFT'),pending=periods.filter(p=>p.status==='CONFIRMED'),latest=periods[0]
 const recent=shifts.filter(shift=>shift.day>=addDays(today,-13)&&shift.day<=today)
 const hours=recent.reduce((total,shift)=>total+shift.hours,0)
 const rates=new Map(people.map(person=>[person.id,person.hourlyCost]))
 const chart=Array.from({length:4},(_,i)=>{
   const start=addDays(first,i*7), end=addDays(start,6)
   const {hours,cost,missingRateCount}=laborTotals(shifts,rates,start,end)
   return {
     semana:start.slice(5), horas:+hours.toFixed(2), costo:+cost.toFixed(2), missingRateCount,
     esperadas:targets.find(target=>target.periodType==='WEEK'&&target.startDate===start)?.expectedHours,
   }
 })
 const current=chart[3]
 const {difference}=reviewTarget(current.horas,current.esperadas)
 const currentStatus=difference === undefined
   ? 'Configura una meta semanal en Turnos y horas.'
   : difference === 0 ? 'Semana actual: meta alcanzada.'
   : difference > 0 ? 'Semana actual: ' + difference.toFixed(2) + ' h por encima de la meta'
   : 'Semana actual: ' + Math.abs(difference).toFixed(2) + ' h restantes'
 return <div className="general-page"><p className="section-copy">Resumen de turnos, costo laboral programado y propinas. El porcentaje de Labor Cost sobre ventas requiere ingresos reales y no se calcula con las ventas estimadas de inventario.</p>{error&&<div className="error" role="alert">{error}</div>}{loading?<p>Cargando resumen…</p>:<><div className="general-metrics"><Link to="/general/cash-tips" className="card"><small>Repartos en borrador</small><strong>{drafts.length}</strong><span>Revisar propinas y horas</span></Link><Link to="/general/cash-tips" className="card"><small>Repartos por pagar</small><strong>{pending.length}</strong><span>{euro.format(pending.reduce((n,p)=>n+p.week1.rounded+p.week2.rounded,0))} asignados</span></Link><Link to="/general/shifts" className="card"><small>Últimos 14 días</small><strong>{hours.toFixed(2)} h</strong><span>{new Set(recent.filter(s=>s.hours>0).map(s=>s.employeeId)).size} empleados</span></Link></div><div className="grid-two"><article className="card"><h3>Horas asignadas vs esperadas</h3><div className="labor-chart"><ResponsiveContainer width="100%" height="100%"><ComposedChart data={chart} margin={{top:12,right:16,left:0,bottom:0}} accessibilityLayer><CartesianGrid strokeDasharray="3 3" vertical={false}/><XAxis dataKey="semana" tickLine={false}/><YAxis tickLine={false} axisLine={false} unit=" h"/><Tooltip formatter={value=>`${Number(value).toFixed(1)} h`}/><Legend/><Bar dataKey="horas" fill="var(--chart-bar)" name="Asignadas" radius={[6,6,0,0]} maxBarSize={54}/><Line dataKey="esperadas" stroke="var(--chart-line)" strokeWidth={3} type="monotone" dot={{r:4}} activeDot={{r:6}} name="Esperadas"/></ComposedChart></ResponsiveContainer></div><p title={current.esperadas != null && current.esperadas > 0 ? (current.horas/current.esperadas*100).toFixed(1) + ' % de lo esperado' : undefined}>{currentStatus}</p></article><article className="card"><h3>Costo laboral asignado por semana</h3><div className="labor-chart"><ResponsiveContainer width="100%" height="100%"><ComposedChart data={chart} margin={{top:12,right:6,left:0,bottom:0}} accessibilityLayer><CartesianGrid strokeDasharray="3 3" vertical={false}/><XAxis dataKey="semana" tickLine={false}/><YAxis yAxisId="euros" tickLine={false} axisLine={false} tickFormatter={value=>`€${value}`}/><YAxis yAxisId="hours" orientation="right" tickLine={false} axisLine={false} unit=" h"/><Tooltip formatter={(value,name)=>name==='Coste asignado'?euro.format(Number(value)):`${Number(value).toFixed(1)} h`}/><Legend/><Bar yAxisId="euros" dataKey="costo" fill="var(--chart-bar)" name="Coste asignado" radius={[6,6,0,0]} maxBarSize={54}/><Line yAxisId="hours" dataKey="horas" stroke="var(--chart-line)" strokeWidth={3} type="monotone" dot={{r:4}} activeDot={{r:6}} name="Horas asignadas"/></ComposedChart></ResponsiveContainer></div><p>Semana actual: {euro.format(current.costo)}. {current.missingRateCount ? 'Hay empleados sin costo horario; el total es parcial.' : 'Costo calculado con las tarifas horarias registradas.'}</p></article></div><div className="grid-two"><article className="card"><h3>Último reparto</h3>{latest?<><p>Inicio: {latest.startDate} · {latest.status}</p><p>Propinas: {euro.format(latest.week1.cash+latest.week2.cash)}</p><Link to={`/general/cash-tips?period=${latest.id}`}>Ver reparto</Link></>:<p>Todavía no hay repartos.</p>}</article><article className="card"><h3>Pendientes</h3>{[...pending,...drafts].length?<ul className="general-pending">{[...pending,...drafts].map(p=><li key={p.id}><span>{p.startDate} · {p.status}</span><Link to={`/general/cash-tips?period=${p.id}`}>Abrir</Link></li>)}</ul>:<p>Sin repartos pendientes.</p>}</article></div></>}</div>
}
