import {useEffect,useState,type ReactNode} from 'react'
import {Link,Navigate,Route,Routes} from 'react-router-dom'
import {Account} from './Auth'
import {Brand,Icon} from './WorkspaceChrome'
import {request} from './api'
import type {User} from './types'
import './general.css'
type Profile={id:number;name:string;position:string|null;sector:string|null;team:string;location:string|null}
const sectors:Record<string,string>={MANAGERS:'Management',BAR:'Bar',FLOOR:'Sala',KITCHEN:'Cocina'}
export default function EmployeeHome({user,onLogout,themeToggle}:{user:User;onLogout:()=>void;themeToggle:ReactNode}){
 return <div className="app-shell"><aside className="desktop-nav"><Brand/><div className="nav-caption">Área personal</div><nav className="workspace-nav"><Link to="/employee" className="active"><Icon name="people"/>Mi perfil</Link></nav></aside><header className="mobile-topbar"><Brand/></header><main className="workspace"><header className="workspace-header"><div className="workspace-heading"><p>Área personal</p><h1>Mi perfil</h1></div><div className="header-actions">{themeToggle}<Account user={user} onLogout={onLogout}/></div></header><div className="workspace-content"><Routes><Route path="/employee" element={<ProfileCard/>}/><Route path="*" element={<Navigate to="/employee" replace/>}/></Routes></div></main></div>
}
function ProfileCard(){
 const [profile,setProfile]=useState<Profile>(),[error,setError]=useState(''),[revision,setRevision]=useState(0)
 useEffect(()=>{const c=new AbortController();setError('');setProfile(undefined);request<Profile>('/employee/me',{signal:c.signal,cache:'no-store'}).then(p=>{if(!c.signal.aborted)setProfile(p)},e=>{if(!c.signal.aborted)setError(e.message)});return()=>c.abort()},[revision])
 return <article className="card"><h2>Datos del empleado</h2>{error?<div className="error" role="alert">{error} <button className="secondary" onClick={()=>setRevision(n=>n+1)}>Reintentar</button></div>:profile?<dl className="employee-details"><div><dt>Nombre</dt><dd>{profile.name}</dd></div><div><dt>Puesto</dt><dd>{profile.position||'Sin registrar'}</dd></div><div><dt>Sector</dt><dd>{sectors[profile.sector||'']||'Sin registrar'}</dd></div><div><dt>Local</dt><dd>{profile.location||'Sin asignar'}</dd></div></dl>:<p role="status">Cargando perfil…</p>}<p className="section-copy">Tu cuenta tiene acceso personal. Las herramientas de administración no están disponibles en esta área.</p></article>
}
