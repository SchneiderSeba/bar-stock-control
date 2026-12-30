import {useEffect,useState,type FormEvent,type ReactNode} from 'react'
import {request} from './api'
import {Account} from './Auth'
import {enterSupport} from './companyScope'
import type {User} from './types'
type Company={id:number;name:string;active:boolean;replyTo:string}
const send=(method:string,body:unknown)=>({method,body:JSON.stringify(body)})
export function MasterPanel({user,onLogout,themeToggle}:{user:User;onLogout:()=>void;themeToggle:ReactNode}){
 const [companies,setCompanies]=useState<Company[]>([]),[error,setError]=useState(''),[busy,setBusy]=useState(false),[selected,setSelected]=useState<Company>()
 const load=()=>request<Company[]>('/master/companies').then(setCompanies).catch(e=>setError(e.message))
 useEffect(()=>{void load()},[])
 async function create(e:FormEvent<HTMLFormElement>){
  e.preventDefault();const f=e.currentTarget,d=new FormData(f);setBusy(true);setError('')
  try{await request('/master/companies',send('POST',{name:d.get('company'),replyTo:d.get('replyTo'),admin:{name:d.get('name'),email:d.get('email'),password:d.get('password'),role:'COMPANY_ADMIN'}}));f.reset();await load()}catch(e){setError((e as Error).message)}finally{setBusy(false)}
 }
 async function toggle(c:Company){
  if(!window.confirm((c.active?'Suspender':'Reactivar')+' '+c.name+'?'))return
  setBusy(true);try{await request('/master/companies/'+c.id+'/active',send('PUT',{active:!c.active}));await load()}catch(e){setError((e as Error).message)}finally{setBusy(false)}
 }
 return <main className="workspace"><header className="workspace-header"><div><p>BarStock · Master</p><h1>Empresas</h1></div><div className="header-actions">{themeToggle}<Account user={user} onLogout={onLogout}/></div></header>
 <div className="workspace-content">{error&&<p role="alert" className="error">{error}</p>}
 <section className="panel"><h2>Crear empresa y primer administrador</h2><form className="form-grid" onSubmit={create}><label>Empresa<input name="company" required maxLength={120}/></label><label>Email del Bar Manager<input name="replyTo" type="email"/></label><label>Nombre administrador<input name="name" required/></label><label>Email administrador<input name="email" type="email" required/></label><label>Contraseña temporal<input name="password" type="password" autoComplete="new-password" minLength={12} maxLength={72} required/></label><button className="primary" disabled={busy}>Crear empresa</button></form></section>
 <div className="table-wrap"><table><thead><tr><th>Empresa</th><th>Estado</th><th>Contacto</th><th>Acciones</th></tr></thead><tbody>{companies.map(c=><tr key={c.id}><td>{c.name}</td><td>{c.active?'Activa':'Suspendida'}</td><td>{c.replyTo||'Sin configurar'}</td><td><button className="secondary" onClick={()=>setSelected(c)}>Abrir soporte</button> <button disabled={busy} className="secondary" onClick={()=>toggle(c)}>{c.active?'Suspender':'Reactivar'}</button></td></tr>)}</tbody></table></div>
 {selected&&<section className="panel"><h2>Soporte: {selected.name}</h2><form onSubmit={e=>{e.preventDefault();enterSupport(selected,String(new FormData(e.currentTarget).get('reason')))}}><label>Motivo de acceso<input name="reason" required minLength={5} maxLength={250}/></label><button className="primary">Abrir empresa</button> <button type="button" className="secondary" onClick={()=>setSelected(undefined)}>Cancelar</button></form></section>}</div></main>
}
export function CompanySettings(){
 const [company,setCompany]=useState<Company>(),[error,setError]=useState(''),[message,setMessage]=useState('')
 useEffect(()=>{request<Company>('/admin/company').then(setCompany).catch(e=>setError(e.message))},[])
 async function save(e:FormEvent<HTMLFormElement>){e.preventDefault();const d=new FormData(e.currentTarget);setError('');setMessage('')
  try{setCompany(await request('/admin/company',send('PUT',{name:d.get('name'),replyTo:d.get('replyTo')})));setMessage('Configuración guardada')}catch(e){setError((e as Error).message)}
 }
 return <section className="panel"><h2>Mi empresa</h2>{error&&<p className="error" role="alert">{error}</p>}{message&&<p role="status">{message}</p>}{company&&<form key={company.name+company.replyTo} className="form-grid" onSubmit={save}><label>Nombre<input name="name" defaultValue={company.name} required maxLength={120}/></label><label>Contacto Bar Manager<input name="replyTo" type="email" defaultValue={company.replyTo}/></label><button className="primary">Guardar</button></form>}</section>
}
