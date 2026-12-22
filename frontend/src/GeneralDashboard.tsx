import {useCallback} from 'react'
import {Link} from 'react-router-dom'
import {Bar,CartesianGrid,ComposedChart,Legend,Line,ResponsiveContainer,Tooltip,XAxis,YAxis} from 'recharts'
import {generalApi,tipsApi} from './api'
import {addDays,businessToday,euro,reviewTarget,startOfWeek} from './businessCalendar'
import {dashboardWeeks} from './generalDashboardData'
import {useDashboardResource} from './useDashboardResource'
import './general.css'

export default function GeneralDashboard(){
 const today=businessToday(), monday=startOfWeek(today)
 const first=addDays(monday,-21), last=addDays(monday,6)
 const range=first+':'+last
 const loadShifts=useCallback(()=>generalApi.shifts(first,last),[first,last])
 const loadTargets=useCallback(()=>generalApi.targets(first,last),[first,last])
 const tips=useDashboardResource('tips',tipsApi.periods)
 const shifts=useDashboardResource(range,loadShifts)
 const people=useDashboardResource('people',generalApi.employees)
 const targets=useDashboardResource(range,loadTargets)
 const resources=[
   {label:'propinas',...tips},
   {label:'turnos',...shifts},
   {label:'tarifas de empleados',...people},
   {label:'metas',...targets},
 ]
 const drafts=tips.data?.filter(p=>p.status==='DRAFT'), pending=tips.data?.filter(p=>p.status==='CONFIRMED'), latest=tips.data?.[0]
 const recent=shifts.data?.filter(shift=>shift.day>=addDays(today,-13)&&shift.day<=today)
 const hours=recent?.reduce((total,shift)=>total+shift.hours,0)
 const chart=dashboardWeeks(first,shifts.data,people.data,targets.data)
 const current=chart[3]
 const difference=current.horas===undefined ? undefined : reviewTarget(current.horas,current.esperadas).difference
 const currentStatus=shifts.status!=='success'||targets.status!=='success'
   ? 'Comparación con meta no disponible hasta confirmar turnos y metas.'
   : difference===undefined
     ? 'Configura una meta semanal en Turnos y horas.'
     : difference===0 ? 'Semana actual: meta alcanzada.'
     : difference>0 ? 'Semana actual: '+difference.toFixed(2)+' h por encima de la meta'
     : 'Semana actual: '+Math.abs(difference).toFixed(2)+' h restantes'
 const statusLabel=(status:string)=>status==='loading'?'Cargando…':'No disponible'
 return <div className="general-page">
   <p className="section-copy">Resumen de turnos, costo laboral programado y propinas. El porcentaje de Labor Cost sobre ventas requiere ingresos reales y no se calcula con las ventas estimadas de inventario.</p>
   {resources.filter(resource=>resource.status!=='success').map(resource=>
     <div key={resource.label} className={resource.status==='error'?'error':'section-copy'} role={resource.status==='error'?'alert':'status'}>
       {resource.status==='error'?<>No disponible: {resource.label}. <button type="button" onClick={resource.retry}>Reintentar {resource.label}</button></>:<>Cargando {resource.label}…</>}
     </div>
   )}
   <div className="general-metrics">
     <Link to="/general/cash-tips" className="card"><small>Repartos en borrador</small><strong>{drafts?.length??statusLabel(tips.status)}</strong><span>Revisar propinas y horas</span></Link>
     <Link to="/general/cash-tips" className="card"><small>Repartos por pagar</small><strong>{pending?.length??statusLabel(tips.status)}</strong><span>{pending?euro.format(pending.reduce((n,p)=>n+p.week1.rounded+p.week2.rounded,0))+' asignados':statusLabel(tips.status)}</span></Link>
     <Link to="/general/shifts" className="card"><small>Últimos 14 días</small><strong>{hours===undefined?statusLabel(shifts.status):hours.toFixed(2)+' h'}</strong><span>{recent?new Set(recent.filter(s=>s.hours>0).map(s=>s.employeeId)).size+' empleados':statusLabel(shifts.status)}</span></Link>
   </div>
   <div className="grid-two">
     <article className="card"><h3>Horas asignadas vs esperadas</h3>
       {(shifts.data||targets.data)?<div className="labor-chart"><ResponsiveContainer width="100%" height="100%"><ComposedChart data={chart} margin={{top:12,right:16,left:0,bottom:0}} accessibilityLayer><CartesianGrid strokeDasharray="3 3" vertical={false}/><XAxis dataKey="semana" tickLine={false}/><YAxis tickLine={false} axisLine={false} unit=" h"/><Tooltip formatter={value=>`${Number(value).toFixed(1)} h`}/><Legend/>{shifts.data&&<Bar dataKey="horas" fill="var(--chart-bar)" name="Asignadas" radius={[6,6,0,0]} maxBarSize={54}/>}{targets.data&&<Line dataKey="esperadas" stroke="var(--chart-line)" strokeWidth={3} type="monotone" dot={{r:4}} activeDot={{r:6}} name="Esperadas"/>}</ComposedChart></ResponsiveContainer></div>:<p>No hay series confirmadas todavía.</p>}
       <p title={current.horas!==undefined&&current.esperadas!=null&&current.esperadas>0?(current.horas/current.esperadas*100).toFixed(1)+' % de lo esperado':undefined}>{currentStatus}</p>
     </article>
     <article className="card"><h3>Costo laboral asignado por semana</h3>
       {shifts.data?<div className="labor-chart"><ResponsiveContainer width="100%" height="100%"><ComposedChart data={chart} margin={{top:12,right:6,left:0,bottom:0}} accessibilityLayer><CartesianGrid strokeDasharray="3 3" vertical={false}/><XAxis dataKey="semana" tickLine={false}/><YAxis yAxisId="euros" tickLine={false} axisLine={false} tickFormatter={value=>`€${value}`}/><YAxis yAxisId="hours" orientation="right" tickLine={false} axisLine={false} unit=" h"/><Tooltip formatter={(value,name)=>name==='Coste asignado'?euro.format(Number(value)):`${Number(value).toFixed(1)} h`}/><Legend/>{people.data&&<Bar yAxisId="euros" dataKey="costo" fill="var(--chart-bar)" name="Coste asignado" radius={[6,6,0,0]} maxBarSize={54}/>}<Line yAxisId="hours" dataKey="horas" stroke="var(--chart-line)" strokeWidth={3} type="monotone" dot={{r:4}} activeDot={{r:6}} name="Horas asignadas"/></ComposedChart></ResponsiveContainer></div>:<p>No hay turnos confirmados todavía.</p>}
       <p>{current.costo===undefined?'Costo laboral no disponible hasta confirmar turnos y tarifas.':<>Semana actual: {euro.format(current.costo)}. {current.missingRateCount?'Hay empleados sin costo horario; el total es parcial.':'Costo calculado con las tarifas horarias registradas.'}</>}</p>
     </article>
   </div>
   <div className="grid-two">
     <article className="card"><h3>Último reparto</h3>{!tips.data?<p>{statusLabel(tips.status)}</p>:latest?<><p>Inicio: {latest.startDate} · {latest.status}</p><p>Propinas: {euro.format(latest.week1.cash+latest.week2.cash)}</p><Link to={`/general/cash-tips?period=${latest.id}`}>Ver reparto</Link></>:<p>Todavía no hay repartos.</p>}</article>
     <article className="card"><h3>Pendientes</h3>{!pending||!drafts?<p>{statusLabel(tips.status)}</p>:[...pending,...drafts].length?<ul className="general-pending">{[...pending,...drafts].map(p=><li key={p.id}><span>{p.startDate} · {p.status}</span><Link to={`/general/cash-tips?period=${p.id}`}>Abrir</Link></li>)}</ul>:<p>Sin repartos pendientes.</p>}</article>
   </div>
 </div>
}
