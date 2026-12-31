import {Brand} from './WorkspaceChrome'
import {useEffect,useState,type FormEvent,type ReactNode} from 'react'
import {clearSupport,support,clearIdentity} from './companyScope'
import {auth,request} from './api'
import {isTestWorkspace,resetTestWorkspace} from './testWorkspace'
import type {User} from './types'

export function AuthGate({children,themeToggle}:{themeToggle:ReactNode;children:(user:User,onLogout:()=>void)=>ReactNode}){
 const [user,setUser]=useState<User>();const [checking,setChecking]=useState(true)
 const endSession=()=>{setUser(undefined);clearIdentity();clearSupport();resetTestWorkspace()}
 useEffect(()=>{
  auth.me().then(current=>{
   if(current.role!=='MASTER'&&support){clearSupport();window.location.assign('/');return}
   if(isTestWorkspace()&&!['ADMIN','COMPANY_ADMIN','MASTER'].includes(current.role))resetTestWorkspace()
   else setUser(current)
  }).catch(endSession).finally(()=>setChecking(false))
  window.addEventListener('session-expired',endSession)
  return ()=>window.removeEventListener('session-expired',endSession)
 },[])
 if(checking)return <div className="loading">Comprobando sesión…</div>
 if(user?.mustChangePassword)return <main className="auth-page"><section className="auth-card"><h1>Cambia tu contraseña temporal</h1><p>Por seguridad, debes establecer una contraseña nueva antes de acceder.</p><form className="auth-form" onSubmit={async e=>{e.preventDefault();const d=new FormData(e.currentTarget);try{await auth.password(String(d.get('current')),String(d.get('new')));setUser(await auth.me())}catch(e){window.alert((e as Error).message)}}}><label>Contraseña temporal<input name="current" type="password" required/></label><label>Nueva contraseña<input name="new" type="password" minLength={12} maxLength={72} required/></label><button className="primary">Cambiar contraseña</button></form><button onClick={async()=>{await auth.logout();endSession()}}>Salir</button></section></main>
 if(!user)return <Login onSuccess={setUser} themeToggle={themeToggle}/>
 return <>{children(user,endSession)}</>
}
function Login({onSuccess,themeToggle}:{onSuccess:(user:User)=>void;themeToggle:ReactNode}){
 const [canRegister,setCanRegister]=useState(false)
 useEffect(()=>{auth.config().then(c=>setCanRegister(!c.multiTenant)).catch(()=>setCanRegister(false))},[])
 const [register,setRegister]=useState(false);const [error,setError]=useState('');const [busy,setBusy]=useState(false)
 async function submit(event:FormEvent<HTMLFormElement>){
  event.preventDefault();const data=new FormData(event.currentTarget);setError('')
  const email=String(data.get('email')),password=String(data.get('password'))
  if(register && password!==data.get('confirm')){setError('Las contraseñas no coinciden.');return}
  setBusy(true);try{const next=register?await auth.register(String(data.get('name')),email,password):await auth.login(email,password);if(next.role!=='MASTER'&&support){clearSupport();window.location.assign('/');return}onSuccess(next)}catch(e){setError(e instanceof Error?e.message:'No se pudo iniciar sesión.')}finally{setBusy(false)}
 }
 return <div className="auth-page"><header className="auth-topbar"><Brand/>{themeToggle}</header><div className="auth-content"><section className="auth-card"><p className="eyebrow">Gestión del bar</p><h1>{register?'Crear una cuenta':'Iniciar sesión'}</h1><p>{register?'Regístrate para acceder al inventario compartido del bar.':'Inicia sesión para administrar el bar.'}</p><form onSubmit={submit} className="auth-form">{error&&<div className="error" role="alert">{error}</div>}{register&&<label>Nombre<input name="name" autoComplete="name" required maxLength={120}/></label>}<label>{register?'Email':'Email o usuario'}<input name="email" type={register?'email':'text'} autoComplete="username" required maxLength={180}/></label><label>Contraseña<input name="password" type="password" autoComplete={register?'new-password':'current-password'} minLength={register?12:undefined} maxLength={72} required/></label>{register&&<><small>Usa al menos 12 caracteres.</small><label>Confirmar contraseña<input name="confirm" type="password" autoComplete="new-password" required/></label></>}<button className="primary" disabled={busy}>{busy?'Espera…':register?'Crear cuenta':'Iniciar sesión'}</button></form>{canRegister&&<button className="auth-switch" disabled={busy} onClick={()=>{setRegister(!register);setError('')}}>{register?'Ya tengo una cuenta':'Crear una cuenta'}</button>}</section></div></div>
}
export function Account({user,onLogout}:{user:User;onLogout:()=>void}){
 const [open,setOpen]=useState(false);const [error,setError]=useState('');const [message,setMessage]=useState('');const [busy,setBusy]=useState(false)
 async function logout(){setBusy(true);try{await auth.logout();onLogout()}catch(e){setError(e instanceof Error?e.message:'Error')}finally{setBusy(false)}}
 async function password(e:FormEvent<HTMLFormElement>){e.preventDefault();const form=e.currentTarget,data=new FormData(form);setError('');setMessage('');if(data.get('new')!==data.get('confirm')){setError('Las contraseñas no coinciden.');return}setBusy(true);try{await auth.password(String(data.get('current')),String(data.get('new')));form.reset();setMessage('Contraseña actualizada.')}catch(e){setError(e instanceof Error?e.message:'Error')}finally{setBusy(false)}}
 return <><div className="account-actions"><div><strong>{user.name}</strong><small>{user.role==='MASTER'?'Master':['ADMIN','COMPANY_ADMIN'].includes(user.role)?'Administrador':user.role==='EMPLOYEE'?'Empleado':'Usuario'}</small></div><button className="ghost" onClick={()=>setOpen(true)}>Mi cuenta</button><button className="ghost" disabled={busy} onClick={logout}>Salir</button></div>{error&&!open&&<div className="error">{error}</div>}{open&&<div className="modal-backdrop"><section className="modal"><div className="modal-head"><h2>Mi cuenta</h2><button onClick={()=>{setOpen(false);setError('');setMessage('')}} aria-label="Cerrar">×</button></div><form onSubmit={password} className="form-grid"><p className="wide form-note">{user.email}</p>{error&&<div className="wide error" role="alert">{error}</div>}{message&&<p className="wide" role="status">{message}</p>}<label className="wide">Contraseña actual<input name="current" type="password" autoComplete="current-password" required/></label><label>Nueva contraseña<input name="new" type="password" autoComplete="new-password" minLength={12} maxLength={72} required/></label><label>Confirmar contraseña<input name="confirm" type="password" autoComplete="new-password" required/></label><button className="wide primary" disabled={busy}>Cambiar contraseña</button></form></section></div>}</>
}
type AccountAction={target:User;kind:'activate'|'deactivate'|'recover'}
export function Users({user}:{user?:User}){
 const [users,setUsers]=useState<User[]>([]),[error,setError]=useState(''),[message,setMessage]=useState('')
 const [busy,setBusy]=useState(false),[loading,setLoading]=useState(true),[action,setAction]=useState<AccountAction>()
 const manage=!!user?.multiTenant&&!isTestWorkspace()
 const activeAdmins=users.filter(u=>u.active!==false&&u.role==='COMPANY_ADMIN').length
 const load=async()=>{setLoading(true);try{setUsers(await auth.users())}catch(e){setError((e as Error).message);setUsers([])}finally{setLoading(false)}}
 useEffect(()=>{void load()},[])
 async function create(e:FormEvent<HTMLFormElement>){e.preventDefault();const f=e.currentTarget,d=new FormData(f);setBusy(true);setError('');setMessage('')
  try{await request('/admin/users',{method:'POST',body:JSON.stringify({name:d.get('name'),email:d.get('email'),role:d.get('role'),password:d.get('password')})});f.reset();setMessage('Cuenta creada. Comparte la contraseña temporal de manera segura.');await load()}catch(e){setError((e as Error).message)}finally{setBusy(false)}
 }
 async function update(e:FormEvent<HTMLFormElement>){
  e.preventDefault();if(!action||busy)return
  const form=e.currentTarget,d=new FormData(form),reason=String(d.get('reason')||'').trim()
  setError('');setMessage('')
  if(reason.length<5){setError('Indica un motivo de al menos cinco caracteres.');return}
  if(action.kind==='recover'&&d.get('temporaryPassword')!==d.get('confirm')){setError('Las contraseñas no coinciden.');return}
  setBusy(true)
  try{
   if(action.kind==='recover'){
    await request(`/admin/users/${action.target.id}/reset-password`,{method:'POST',body:JSON.stringify({temporaryPassword:d.get('temporaryPassword'),reason})})
    setMessage('Contraseña temporal actualizada. Las sesiones anteriores han sido revocadas; comparte la contraseña de forma segura.')
   }else{
    await request(`/admin/users/${action.target.id}/active`,{method:'PUT',body:JSON.stringify({active:action.kind==='activate',reason})})
    setMessage(action.kind==='activate'?'Cuenta reactivada. Requiere un nuevo inicio de sesión.':'Cuenta desactivada. Sus sesiones han sido revocadas.')
   }
   form.reset();setAction(undefined);await load()
  }catch(e){setError((e as Error).message)}finally{setBusy(false)}
 }
 return <>
 {!action&&error&&<div className="error" role="alert">{error} <button type="button" className="secondary" disabled={loading||busy} onClick={()=>{setError('');void load()}}>Reintentar lista</button></div>}
 {message&&<p role="status">{message}</p>}
 {manage&&<section className="panel"><h2>Crear cuenta de la empresa</h2><form className="form-grid" onSubmit={create}><label>Nombre<input name="name" required/></label><label>Email<input name="email" type="email" required/></label><label>Rol<select name="role"><option value="USER">Usuario</option><option value="COMPANY_ADMIN">Administrador</option></select></label><label>Contraseña temporal<input name="password" type="password" minLength={12} maxLength={72} required autoComplete="new-password"/></label><button disabled={busy||loading} className="primary">Crear cuenta</button></form></section>}
 {loading&&<p role="status">Cargando cuentas…</p>}
 <div className="table-wrap"><table><thead><tr><th>Nombre</th><th>Email o usuario</th><th>Rol</th>{manage&&<><th>Estado</th><th>Acciones</th></>}</tr></thead><tbody>
 {users.map(u=>{
  const lastAdmin=u.active!==false&&u.role==='COMPANY_ADMIN'&&activeAdmins<=1
  const self=u.id===user?.id
  return <tr key={u.id}><td>{u.name}</td><td>{u.email}</td><td>{['ADMIN','COMPANY_ADMIN'].includes(u.role)?'Administrador':u.role==='EMPLOYEE'?'Empleado':'Usuario'}</td>{manage&&<><td>{u.active===false?'Desactivada':u.mustChangePassword?'Activa · contraseña temporal':'Activa'}</td><td>
   {self?<small>Tu cuenta</small>:<>
    <button type="button" className="secondary" disabled={busy||loading||lastAdmin} title={lastAdmin?'Debe quedar un administrador activo':undefined} onClick={()=>{setError('');setAction({target:u,kind:u.active===false?'activate':'deactivate'})}}>{u.active===false?'Reactivar':'Desactivar'}</button>{' '}
    <button type="button" className="secondary" disabled={busy||loading} onClick={()=>{setError('');setAction({target:u,kind:'recover'})}}>Restablecer contraseña</button>
   </>}
  </td></>}</tr>
 })}
 </tbody></table></div>
 {action&&<div className="modal-backdrop"><section className="modal" role="dialog" aria-modal="true" aria-labelledby="account-action-title"><div className="modal-head"><h2 id="account-action-title">{action.kind==='recover'?'Restablecer contraseña':action.kind==='activate'?'Reactivar cuenta':'Desactivar cuenta'}</h2><button disabled={busy} onClick={()=>{setAction(undefined);setError('')}} aria-label="Cerrar">×</button></div>
 <form key={action.target.id+action.kind} className="form-grid" onSubmit={update}>
  <p className="wide">{action.target.name} ({action.target.email})</p>
  <p className="wide form-note">{action.kind==='recover'?'Se revocarán las sesiones y deberá cambiar la contraseña temporal en su próximo inicio de sesión. Una cuenta desactivada seguirá desactivada.':action.kind==='activate'?'Podrá volver a iniciar sesión con su contraseña vigente.':'Perderá acceso a la aplicación. Su historial permanecerá intacto.'}</p>
  {error&&<div className="wide error" role="alert">{error}</div>}
  {action.kind==='recover'&&<><label className="wide">Nueva contraseña temporal<input name="temporaryPassword" type="password" required minLength={12} maxLength={72} autoComplete="new-password"/></label><label className="wide">Confirmar contraseña temporal<input name="confirm" type="password" required minLength={12} maxLength={72} autoComplete="new-password"/></label></>}
  <label className="wide">Motivo (sin contraseñas)<input name="reason" required minLength={5} maxLength={250}/></label>
  <button className="secondary" type="button" disabled={busy} onClick={()=>{setAction(undefined);setError('')}}>Cancelar</button><button type="submit" className="primary" disabled={busy}>{busy?'Guardando…':'Confirmar'}</button>
 </form></section></div>}
 </>
}
