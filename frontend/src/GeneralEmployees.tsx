import {useEffect,useRef,useState,type FormEvent} from 'react'
import {Link,useNavigate,useParams} from 'react-router-dom'
import {ApiError,generalApi,locationsApi,type BarLocation} from './api'
import EmployeeAccountPanel from './EmployeeAccountPanel'
import TemporaryEmployeeCredentialsDialog from './TemporaryEmployeeCredentialsDialog'
import {canProvisionEmailAccount,splitCreationResponse} from './employeeAccountCreation'
import {isTestWorkspace} from './testWorkspace'
import {addDays,businessToday,euro} from './businessCalendar'
import type {LaborEmployee,ShiftEntry,User,TemporaryEmployeeCredentials} from './types'
import {positionOptions,positionAllowed} from './employeePositions'
import './general.css'

type EmployeeForm={name:string;position:string;sector:NonNullable<LaborEmployee['sector']>;team:LaborEmployee['team'];email:string;phone:string;hourlyCost:number;active:boolean;homeLocationId:number|null}
const blank:EmployeeForm={name:'',position:'',sector:'FLOOR',team:'FLOOR',email:'',phone:'',hourlyCost:0,active:true,homeLocationId:null}
const sectorName={MANAGERS:'Management',BAR:'Bar',FLOOR:'Sala',KITCHEN:'Cocina'}
const teamName={MANAGER:'Manager',FLOOR:'Sala',KITCHEN:'Cocina'}
export default function GeneralEmployees({user}:{user:User}){
 const canManage=user.multiTenant&&['COMPANY_ADMIN','MASTER'].includes(user.role)&&!isTestWorkspace()
 const canLocation=['ADMIN','COMPANY_ADMIN','MASTER'].includes(user.role)
 const canProvisionEmail=canProvisionEmailAccount(user,isTestWorkspace())
 const [locations,setLocations]=useState<BarLocation[]>([]),[locationError,setLocationError]=useState('')
 useEffect(()=>{if(!canLocation)return;let mounted=true;locationsApi.list().then(rows=>{if(mounted)setLocations(rows)},()=>{if(mounted)setLocationError('No se pudieron cargar los locales; se conserva el local guardado.')});return()=>{mounted=false}},[canLocation])
 const {id}=useParams(),navigate=useNavigate(),isNew=id==='new',employeeId=Number(id)
 const [positions,setPositions]=useState<string[]|null>(null),[positionError,setPositionError]=useState(''),[positionRetry,setPositionRetry]=useState(0)
 useEffect(()=>{if(!id)return;let mounted=true;setPositionError('');setPositions(null);generalApi.employeePositions().then(v=>{if(mounted)setPositions(v)},()=>{if(mounted)setPositionError('No se pudo cargar el catálogo de puestos.')});return()=>{mounted=false}},[id,positionRetry])
 const [people,setPeople]=useState<LaborEmployee[]>([]),[employee,setEmployee]=useState<LaborEmployee>(),[form,setForm]=useState<EmployeeForm>(blank)
 const [recent,setRecent]=useState<ShiftEntry[]>([]),[editing,setEditing]=useState(false),[loading,setLoading]=useState(true),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const [issued,setIssued]=useState<{employeeId:number;credentials:TemporaryEmployeeCredentials}>()
 const inFlight=useRef(false),mounted=useRef(false),route=useRef(id)
 route.current=id
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false}},[])
 useEffect(()=>{setIssued(undefined);setBusy(false)},[id])
 useEffect(()=>{if(!issued)return;const warn=(e:BeforeUnloadEvent)=>{e.preventDefault();e.returnValue=''};const clear=(event:PageTransitionEvent)=>{if(event.persisted){setIssued(undefined);navigate(`/general/employees/${issued.employeeId}`,{replace:true})}};window.addEventListener('beforeunload',warn);window.addEventListener('pageshow',clear);return()=>{window.removeEventListener('beforeunload',warn);window.removeEventListener('pageshow',clear)}},[issued,navigate])
 useEffect(()=>{let active=true;setLoading(true);setError('');if(!id){generalApi.employees().then(p=>{if(active)setPeople(p)}).catch(e=>{if(active)setError(e.message)}).finally(()=>{if(active)setLoading(false)});return()=>{active=false}}
  if(isNew){setForm(blank);setLoading(false);return()=>{active=false}}
  if(!Number.isSafeInteger(employeeId)||employeeId<=0){setError('Empleado inválido');setLoading(false);return()=>{active=false}}
  const today=businessToday()
  Promise.all([generalApi.employee(employeeId),generalApi.shifts(addDays(today,-89),today)]).then(([p,s])=>{if(active){setEmployee(p);setForm({name:p.name,position:p.position||'',sector:p.sector||'FLOOR',team:p.team,email:p.email||'',phone:p.phone||'',hourlyCost:p.hourlyCost??0,active:p.active,homeLocationId:p.homeLocationId??null});setRecent(s.filter(x=>x.employeeId===p.id))}}).catch(e=>{if(active)setError(e.message)}).finally(()=>{if(active)setLoading(false)});return()=>{active=false}
 },[id,employeeId,isNew])
 async function save(e:FormEvent){
  e.preventDefault();if(inFlight.current||issued)return;setError('')
  if(!positions||!positionAllowed(positions,form.position,isNew,employee?.position)){setError('Selecciona un puesto válido del catálogo.');return}
  if(isNew&&user.multiTenant&&form.email.trim()&&!canProvisionEmail){setError('Solo un administrador de la empresa puede crear una cuenta con email en el área real.');return}
  inFlight.current=true;setBusy(true)
  const target=id
  const current=()=>mounted.current&&route.current===target
  try{
   if(isNew){
    const result=await generalApi.createEmployee(form)
    if(!current())return
    // Keep credentials separate from the employee model and only in this modal's memory.
    const {employee:created,credentials}=splitCreationResponse(result);setEmployee(created);setEditing(false)
    if(credentials)setIssued({employeeId:created.id,credentials})
    else navigate(`/general/employees/${created.id}`,{replace:true})
   }else{
    const result=await generalApi.updateEmployee(employeeId,form);if(current()){setEmployee(result);setEditing(false)}
   }
  }catch(e){if(current()){
   const message=e instanceof Error?e.message:'No se pudo guardar el empleado'
   setError(isNew&&e instanceof ApiError&&e.status===409?message+' Verifica si la ficha o cuenta ya existe antes de volver a crearla. Usa la recuperación de contraseña o la vinculación verificada si corresponde.':isNew?message+' Si no recibiste confirmación, revisa Empleados antes de repetir el alta.':message)
  }}finally{inFlight.current=false;if(current())setBusy(false)}
 }
 function accountEmailUpdated(targetId:number,email:string,credentials?:TemporaryEmployeeCredentials){
  if(!mounted.current||route.current!==String(targetId))return
  setEmployee(p=>p&&p.id===targetId?{...p,email}:p);setForm(p=>({...p,email}))
  if(credentials)setIssued({employeeId:targetId,credentials})
 }
 function closeCredentials(){if(!issued)return;const destination=issued.employeeId;setIssued(undefined);navigate(`/general/employees/${destination}`,{replace:true})}
 if(issued)return <TemporaryEmployeeCredentialsDialog credentials={issued.credentials} onClose={closeCredentials}/>
 if(!id)return <div className="general-page"><div className="card-head"><h2>Empleados</h2><Link className="primary" to="/general/employees/new">Nuevo empleado</Link></div>{error&&<div className="error" role="alert">{error}</div>}{loading?<p>Cargando empleados…</p>:people.length?<div className="employee-grid">{people.map(p=><Link className="card employee-card" key={p.id} to={`/general/employees/${p.id}`}><strong>{p.name}</strong><span>{p.position||'Sin puesto'} · {sectorName[p.sector||'FLOOR']}</span><small>{p.active?'Activo':'Inactivo'} · {teamName[p.team]}</small></Link>)}</div>:<p className="card">Todavía no hay empleados. Crea el primero para asignarle turnos.</p>}</div>
 return <div className="general-page"><p><Link to="/general/employees">← Volver a empleados</Link></p>{error&&<div className="error" role="alert">{error}</div>}{loading?<p>Cargando ficha…</p>:isNew||employee?<><div className="card-head"><h2>{isNew?'Nuevo empleado':employee?.name}</h2>{!isNew&&!editing&&<button className="secondary" onClick={()=>setEditing(true)}>Editar ficha</button>}</div>{!isNew&&!editing&&employee&&<article className="card"><h3>Ficha completa</h3><dl className="employee-details"><div><dt>Nombre</dt><dd>{employee.name}</dd></div><div><dt>Puesto</dt><dd>{employee.position||'Sin registrar'}</dd></div><div><dt>Sector</dt><dd>{sectorName[employee.sector||'FLOOR']}</dd></div><div><dt>Local</dt><dd>{employee.homeLocationId?(locations.find(l=>l.id===employee.homeLocationId)?.name||`Local #${employee.homeLocationId}`):'Sin asignar'}</dd></div><div><dt>Equipo de propinas</dt><dd>{teamName[employee.team]}</dd></div><div><dt>Email</dt><dd>{employee.email?<a href={`mailto:${employee.email}`}>{employee.email}</a>:'Sin registrar'}</dd></div><div><dt>Teléfono</dt><dd>{employee.phone?<a href={`tel:${employee.phone}`}>{employee.phone}</a>:'Sin registrar'}</dd></div><div><dt>Costo por hora</dt><dd>{employee.hourlyCost==null?'Sin registrar':euro.format(employee.hourlyCost)}</dd></div><div><dt>Estado</dt><dd>{employee.active?'Activo':'Inactivo'}</dd></div></dl></article>}
 {(isNew||editing)&&<form className="card labor-people" onSubmit={save}><label>Nombre<input required maxLength={140} value={form.name} onChange={e=>setForm({...form,name:e.target.value})}/></label><label>Puesto<select required={isNew} disabled={!positions} value={form.position} onChange={e=>setForm({...form,position:e.target.value})}>
 {positionOptions(positions??[],isNew,employee?.position).map(o=><option key={o.value} value={o.value} disabled={o.disabled}>{o.label}</option>)}
 </select>{positionError?<><small role="alert">{positionError}</small><button type="button" className="secondary" onClick={()=>setPositionRetry(n=>n+1)}>Reintentar</button></>:!positions?<small>Cargando catálogo…</small>:!isNew&&employee?.position&&!positions.includes(employee.position)?<small>Puesto histórico conservado; puedes elegir uno del catálogo.</small>:null}</label><label>Sector<select value={form.sector} onChange={e=>setForm({...form,sector:e.target.value as typeof form.sector})}><option value="MANAGERS">Managers</option><option value="BAR">Bar</option><option value="FLOOR">Sala</option><option value="KITCHEN">Cocina</option></select></label>{canLocation&&<label>Local de trabajo<select disabled={!!locationError} value={form.homeLocationId??''} onChange={e=>setForm({...form,homeLocationId:e.target.value?Number(e.target.value):null})}><option value="">Sin asignar</option>{form.homeLocationId&&!locations.some(l=>l.id===form.homeLocationId)&&<option value={form.homeLocationId}>Local #{form.homeLocationId}</option>}{locations.map(l=><option key={l.id} value={l.id}>{l.name}</option>)}</select>{locationError&&<small>{locationError}</small>}</label>}<label>Equipo de propinas<select value={form.team} onChange={e=>setForm({...form,team:e.target.value as typeof form.team})}><option value="MANAGER">Manager</option><option value="FLOOR">Sala</option><option value="KITCHEN">Cocina</option></select></label><label>Email<input type="email" maxLength={180} value={form.email} disabled={isNew&&!!user.multiTenant&&!canProvisionEmail} onChange={e=>setForm({...form,email:e.target.value})}/>{isNew?<small>{canProvisionEmail?'Si lo indicas, se crea el acceso con este email y una contraseña temporal. Management recibe el rol Administrador; los demás, Empleado.':user.multiTenant?'El alta de cuentas con email está reservada a un administrador en el área real.':'En el modo local solo se registra el contacto; el acceso permanece desactivado.'}</small>:<small>Editar el contacto no cambia el login. Si también necesitas cambiar el email de acceso, usa Cuenta de acceso → Actualizar email de acceso o Configurar acceso con email.</small>}</label><label>Teléfono<input maxLength={60} value={form.phone} onChange={e=>setForm({...form,phone:e.target.value})}/></label><label>Costo por hora (€)<input type="number" min="0" step="0.01" value={form.hourlyCost} onChange={e=>setForm({...form,hourlyCost:Number(e.target.value)})}/></label><label>Activo<input type="checkbox" checked={form.active} onChange={e=>setForm({...form,active:e.target.checked})}/></label><div className="employee-actions"><button className="primary" disabled={busy||!positions||!positionAllowed(positions,form.position,isNew,employee?.position)}>{busy?'Guardando…':isNew?'Crear empleado':'Guardar cambios'}</button>{!isNew&&<button type="button" className="ghost" onClick={()=>{setEditing(false);if(employee)setForm({name:employee.name,position:employee.position||'',sector:employee.sector||'FLOOR',team:employee.team,email:employee.email||'',phone:employee.phone||'',hourlyCost:employee.hourlyCost??0,active:employee.active,homeLocationId:employee.homeLocationId??null})}}>Cancelar</button>}</div></form>}
 {!isNew&&employee&&canManage&&!editing&&<EmployeeAccountPanel key={employee.id+':'+employee.userId+':'+employee.sector+':'+employee.active} employee={employee} canChangeEmail={canProvisionEmail} actorId={user.id} onEmailUpdated={accountEmailUpdated}/>}
 {!isNew&&<article className="card"><div className="card-head"><h3>Turnos de los últimos 90 días</h3><Link to="/general/shifts">Ver calendario</Link></div>{recent.length?<div className="table-wrap"><table><thead><tr><th>Fecha</th><th>Horas</th><th>Nota</th></tr></thead><tbody>{recent.slice().reverse().map(s=><tr key={s.id}><td>{s.day}</td><td>{s.hours} h</td><td>{s.note||'—'}</td></tr>)}</tbody></table></div>:<p>No hay turnos registrados en este período.</p>}</article>}</>:<p>Empleado no encontrado.</p>}</div>
}
