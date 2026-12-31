import {useEffect,useRef,useState,type FormEvent} from 'react'
import {request} from './api'
import {weekSalesSummary,formatSalesMoney,formatSalesDelta} from './managersNotesSalesPresentation'
import './managers-notes-sales.css'

type SalesView={
 state:'UNAVAILABLE'|'PROVISIONAL'|'FINAL';date:string;priorDate:string
 todayFood:number|null;todayTotal:number|null;priorFood:number|null;priorTotal:number|null
 updatedAt:string|null;pendingChecks:number|null;carriedChecks:number|null;message:string
 missingChecks:number|null;duplicateChecks:number|null;historicalPending:number|null;unknownCategories:number|null
 configured:boolean;canRefresh:boolean;canConfigure:boolean;busy:boolean;approvedEmpty:boolean;approvedPriorEmpty:boolean
}
type ConfigView={configured:boolean;restaurantGuid:string;autoEnabled:boolean;schedulerEnabled:boolean;keyAvailable:boolean;firstDay:string;lastFinalDay:string|null;revision:number;busy:boolean}
type Props={locationId:number;date:string;periodStart:string}
const readPath=(location:number)=>'/general/managers-notes/toast/'+location
const adminPath=(location:number)=>'/admin/managers-notes/toast/'+location
const query=(p:string,k:string,v:string)=>p+'?'+new URLSearchParams({[k]:v})
const errorText=(e:unknown)=>e instanceof Error?e.message:'No se pudo completar la operación.'
const dateLabel=(date:string)=>date.split('-').reverse().join('/')
const timeLabel=(value:string)=>new Intl.DateTimeFormat('es-IE',{dateStyle:'short',timeStyle:'short',timeZone:'Europe/Dublin'}).format(new Date(value))
function totalDifference(a:number|null,b:number|null){return a===null||b===null?null:Math.round((a-b)*100)/100}
function deltaClass(delta:number|null){return delta===null||delta===0?'':delta>0?'sales-up':'sales-down'}

// New location or date mounts a fresh read state; stale replies cannot display under another report.
export default function ManagersNotesSales(props:Props){
 return <SalesPanel key={props.locationId+':'+props.date+':'+props.periodStart} {...props}/>
}
function SalesPanel({locationId,date,periodStart}:Props){
 const [sales,setSales]=useState<SalesView>()
 const [period,setPeriod]=useState<SalesView[]>([])
 const [error,setError]=useState(''),[loading,setLoading]=useState(true),[refreshing,setRefreshing]=useState(false)
 const [config,setConfig]=useState(false),[emptyReview,setEmptyReview]=useState(false),[notice,setNotice]=useState('')
 const active=useRef(true),generation=useRef(0),mutation=useRef(false)
 useEffect(()=>{active.current=true;const c=new AbortController();void reload(c.signal);return()=>{active.current=false;c.abort();++generation.current}},[])
 async function reload(signal?:AbortSignal,quiet=false){
  const n=++generation.current;if(!quiet)setLoading(true)
  try{
   const [day,days]=await Promise.all([
    request<SalesView>(query(readPath(locationId)+'/sales','date',date),{signal,cache:'no-store'}),
    request<SalesView[]>(query(readPath(locationId)+'/period','start',periodStart),{signal,cache:'no-store'}),
   ])
   if(active.current&&generation.current===n){setSales(day);setPeriod(days);if(!quiet)setError('')}
  }catch(e){if(!signal?.aborted&&active.current&&generation.current===n)setError(errorText(e))}
  finally{if(active.current&&generation.current===n)setLoading(false)}
 }
 async function refresh(){
  if(mutation.current||!sales?.canRefresh)return
  mutation.current=true;++generation.current;setRefreshing(true);setError('')
  try{
   const result=await request<SalesView>(query(readPath(locationId)+'/refresh','date',date),{method:'POST'})
   if(active.current){setSales(result);window.dispatchEvent(new CustomEvent('barstock:managers-sales-updated',{detail:{locationId,date}}));await reload(undefined,true)}
  }catch(e){
   if(active.current){setError(errorText(e));await reload(undefined,true)}
  }finally{mutation.current=false;if(active.current)setRefreshing(false)}
 }
 // Keep the displayed status current while a remote read is leased.
 useEffect(()=>{
  if(!sales?.busy)return
  const id=window.setInterval(()=>{if(!mutation.current)void reload(undefined,true)},5000)
  return ()=>window.clearInterval(id)
 },[sales?.busy])
 const difference=sales?totalDifference(sales.todayTotal,sales.priorTotal):null
 return <section className="card manager-toast-panel">
  <header className="manager-toast-heading">
   <div><h2>Ventas de Toast</h2><p className="section-copy">Importes netos, con comparación del mismo día de la semana de hace 52 semanas.</p></div>
   {sales&&<span className={'status '+(sales.state==='FINAL'?'good':sales.state==='PROVISIONAL'?'pending':'')}>
     {sales.state==='FINAL'?'Confirmadas':sales.state==='PROVISIONAL'?'Provisionales':'Sin datos'}
   </span>}
  </header>
  {loading&&<p role="status">Cargando ventas…</p>}
  {error&&<div className="error" role="alert">{error} <button type="button" className="secondary" disabled={refreshing} onClick={()=>void reload()}>Reintentar lectura guardada</button></div>}
  {sales&&<>
   <div className="manager-toast-table-wrap">
    <table className="manager-toast-totals">
     <thead><tr><th>Concepto</th><th>{dateLabel(sales.date)}</th><th>{dateLabel(sales.priorDate)}</th><th>Variación</th></tr></thead>
     <tbody>
      <tr><th>Net Food Sales</th><td>{formatSalesMoney(sales.todayFood)}</td><td>{formatSalesMoney(sales.priorFood)}</td><td className={deltaClass(totalDifference(sales.todayFood,sales.priorFood))}>{formatSalesDelta(totalDifference(sales.todayFood,sales.priorFood))}</td></tr>
      <tr><th>Total Net Sales</th><td>{formatSalesMoney(sales.todayTotal)}</td><td>{formatSalesMoney(sales.priorTotal)}</td><td className={deltaClass(difference)}>{formatSalesDelta(difference)}</td></tr>
     </tbody>
    </table>
   </div>
   <div className="manager-toast-meta">
    <span>{sales.updatedAt?'Última actualización: '+timeLabel(sales.updatedAt)+' (Dublín)':'Todavía no hay una lectura confirmada.'}</span>
    {sales.pendingChecks!==null&&<span>{sales.pendingChecks} checks pendientes · {sales.carriedChecks??0} arrastrados</span>}
    {!!sales.missingChecks&&<span>{sales.missingChecks} pendientes no localizados; permanecen en cola.</span>}
    {!!sales.duplicateChecks&&<span>{sales.duplicateChecks} checks ya contabilizados omitidos.</span>}
    {!!sales.historicalPending&&<span>{sales.historicalPending} históricos abiertos excluidos de la comparación.</span>}
    {!!sales.unknownCategories&&<span>{sales.unknownCategories} líneas de ambas fechas sin categoría Food verificable.</span>}
   </div>
   {sales.message&&<p role="status" className="section-copy">{sales.message}</p>}
   {sales.approvedEmpty&&<p className="section-copy">Ausencia de pedidos conciliada por administración para {dateLabel(sales.date)}.</p>}
   {sales.approvedPriorEmpty&&<p className="section-copy">Ausencia de pedidos conciliada para la comparación {dateLabel(sales.priorDate)}.</p>}
   {notice&&<p role="status" className="section-copy">{notice}</p>}
   <div className="manager-toast-actions">
    <button className="primary" type="button" disabled={!sales.canRefresh||refreshing||loading} onClick={()=>void refresh()}>
     {refreshing||sales.busy?'Actualizando ventas…':'Actualizar ventas desde Toast'}
    </button>
    <button className="secondary" type="button" disabled={refreshing||loading} onClick={()=>void reload()}>Actualizar vista</button>
    {sales.canConfigure&&<button type="button" className="ghost" disabled={refreshing} onClick={()=>setConfig(v=>!v)}>{config?'Cerrar configuración':'Configurar Toast'}</button>}
    {sales.canConfigure&&sales.configured&&(!sales.approvedEmpty||!sales.approvedPriorEmpty)&&<button type="button" className="secondary" disabled={refreshing||sales.busy} onClick={()=>setEmptyReview(v=>!v)}>{emptyReview?'Cerrar conciliación':'Conciliar día sin pedidos'}</button>}
   </div>
   {config&&<ToastConfig location={locationId} onSaved={()=>{setConfig(false);void reload()}}/>}
   {emptyReview&&<EmptyReview location={locationId} sales={sales} onSaved={()=>{setEmptyReview(false);setNotice('Conciliación guardada. Actualiza ventas para comprobar la respuesta de Toast.');void reload()}}/>}
  </>}
  <div className="manager-toast-week-grid">
   {[0,1].map(week=>{
    const totals=weekSalesSummary(period.slice(week*7,week*7+7))
    return <article key={week} className="manager-toast-week">
     <h3>Semana {week+1}</h3>
     <p className="section-copy">{totals.coverage}/7 días confirmados{totals.coverage<7?' · subtotal parcial':''}</p>
     <dl><dt>Food neto confirmado</dt><dd>{formatSalesMoney(totals.food)}</dd><dt>Ventas netas confirmadas</dt><dd>{formatSalesMoney(totals.total)}</dd><dt>Comparación mismas fechas</dt><dd>{formatSalesMoney(totals.prior)}</dd></dl>
    </article>
   })}
  </div>
 </section>
}
function ToastConfig({location,onSaved}:{location:number;onSaved:()=>void}){
 const [config,setConfig]=useState<ConfigView>(),[error,setError]=useState(''),[busy,setBusy]=useState(false)
 useEffect(()=>{let mounted=true;const c=new AbortController()
  request<ConfigView>(adminPath(location),{signal:c.signal,cache:'no-store'}).then(v=>{if(mounted)setConfig(v)},e=>{if(mounted)setError(errorText(e))})
  return()=>{mounted=false;c.abort()}
 },[location])
 async function save(e:FormEvent<HTMLFormElement>){
  e.preventDefault();if(!config||busy||!config.keyAvailable)return
  const form=e.currentTarget,fields=new FormData(form);setBusy(true);setError('')
  try{
   const result=await request<ConfigView>(adminPath(location),{method:'PUT',body:JSON.stringify({
    restaurantGuid:String(fields.get('restaurantGuid')??''),clientId:String(fields.get('clientId')??''),clientSecret:String(fields.get('clientSecret')??''),
    autoEnabled:fields.has('autoEnabled'),firstDay:String(fields.get('firstDay')??config.firstDay),revision:config.revision
   })})
   form.reset();setConfig(result);onSaved()
  }catch(e){setError(errorText(e));const secret=form.elements.namedItem('clientSecret');if(secret instanceof HTMLInputElement)secret.value=''}
  finally{setBusy(false)}
 }
 return <div className="manager-toast-config">
  <h3>Conexión del local</h3>
  <p className="section-copy">Usa credenciales de solo lectura de Toast. No se muestran las credenciales guardadas. La activación global del servidor es necesaria además de la de este local.</p>
  {error&&<div role="alert" className="error">{error}</div>}
  {!config&&!error&&<p role="status">Cargando configuración…</p>}
  {config&&<>
   {!config.keyAvailable&&<p className="error" role="alert">La clave de cifrado del servidor aún no está configurada. No introduzcas credenciales.</p>}
   {!config.schedulerEnabled&&<p className="section-copy">Carga automática global desactivada. No se enviarán consultas programadas.</p>}
   <form onSubmit={save} className="form-grid" key={config.revision}>
    <label className="wide">ID de restaurante Toast<input name="restaurantGuid" required maxLength={36} defaultValue={config.restaurantGuid} disabled={!config.keyAvailable||busy||config.busy}/></label>
    <label>Client ID<input name="clientId" autoComplete="off" maxLength={256} required={!config.configured} placeholder={config.configured?'Sin cambios si queda vacío':''} disabled={!config.keyAvailable||busy||config.busy}/></label>
    <label>Client secret<input name="clientSecret" type="password" autoComplete="new-password" maxLength={256} required={!config.configured} placeholder={config.configured?'Sin cambios si queda vacío':''} disabled={!config.keyAvailable||busy||config.busy}/></label>
    <label>Primer día del arrastre<input type="date" name="firstDay" required defaultValue={config.firstDay} readOnly={config.lastFinalDay!==null} disabled={!config.keyAvailable||busy||config.busy}/></label>
    <label className="manager-toast-check"><input type="checkbox" name="autoEnabled" defaultChecked={config.autoEnabled} disabled={!config.keyAvailable||busy||config.busy}/> Activar carga automática de este local</label>
    <p className="wide section-copy">Domingo–jueves: 00:00 del día siguiente; viernes y sábado: 00:30. Antes del corte, la actualización es provisional. La fecha inicial no vuelve a importar jornadas anteriores.</p>
    <div className="wide form-actions"><button type="submit" className="primary" disabled={!config.keyAvailable||busy||config.busy}>{busy?'Guardando…':'Guardar configuración'}</button></div>
   </form>
  </>}
 </div>
}

function EmptyReview({location,sales,onSaved}:{location:number;sales:SalesView;onSaved:()=>void}){
 const [busy,setBusy]=useState(false),[error,setError]=useState('')
 const choices=[...(!sales.approvedEmpty?[{date:sales.date,label:'Jornada actual'}]:[]),...(!sales.approvedPriorEmpty?[{date:sales.priorDate,label:'Comparación histórica'}]:[])]
 async function confirm(e:FormEvent<HTMLFormElement>){
  e.preventDefault();if(busy)return
  const fields=new FormData(e.currentTarget);setBusy(true);setError('')
  try{
   await request(adminPath(location)+'/confirm-empty',{method:'POST',body:JSON.stringify({date:String(fields.get('date')),reason:String(fields.get('reason')??''),confirmed:fields.has('confirmed')})})
   onSaved()
  }catch(e){setError(errorText(e))}
  finally{setBusy(false)}
 }
 return <div className="manager-toast-config">
  <h3>Conciliación de jornada sin pedidos</h3>
  <p className="section-copy">Solo para un local realmente cerrado o sin pedidos. Verifica primero la fecha en Toast Web (Sales Summary). No autoriza ignorar errores, devoluciones ni cuentas pendientes; el próximo cálculo debe confirmar una respuesta de pedidos realmente vacía.</p>
  {error&&<div className="error" role="alert">{error}</div>}
  {choices.length>0&&<form className="form-grid" onSubmit={confirm}>
   <label className="wide">Fecha a conciliar<select name="date" disabled={busy}>{choices.map(c=><option key={c.date} value={c.date}>{c.label}: {dateLabel(c.date)}</option>)}</select></label>
   <label className="wide">Motivo de conciliación<textarea name="reason" rows={3} minLength={15} maxLength={250} required disabled={busy} placeholder="Ej.: Local cerrado ese día, comprobado en Toast Web. Sin nombres de clientes."/></label>
   <label className="wide manager-toast-check"><input name="confirmed" type="checkbox" required disabled={busy}/> Verifiqué explícitamente en Toast Web que esta fecha y este local no registran pedidos.</label>
   <div className="wide form-actions"><button type="submit" className="primary" disabled={busy}>{busy?'Guardando…':'Registrar confirmación'} </button></div>
  </form>}
 </div>
}
