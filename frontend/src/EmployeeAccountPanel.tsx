import {useEffect,useRef,useState,type FormEvent} from 'react'
import {Link} from 'react-router-dom'
import {auth,request} from './api'
import type {LaborEmployee,User,TemporaryEmployeeCredentials} from './types'
import {emailAccountChangeBody} from './employeeAccountCreation'
type Account={id:number;login:string;role:'EMPLOYEE'|'COMPANY_ADMIN';active:boolean;mustChangePassword:boolean;placeholder:boolean;managementEligible:boolean}
type Operation='setup'|'link'|'role'|'email'
type EmailResult={account:Account;contactEmail:string;temporaryCredentials?:TemporaryEmployeeCredentials}
export default function EmployeeAccountPanel({employee,canChangeEmail,actorId,onEmailUpdated}:{employee:LaborEmployee;canChangeEmail:boolean;actorId:number;onEmailUpdated:(employeeId:number,email:string,credentials?:TemporaryEmployeeCredentials)=>void}){
 const path=`/admin/employees/${employee.id}/account`
 const [account,setAccount]=useState<Account>(),[candidates,setCandidates]=useState<User[]>([]),[operation,setOperation]=useState<Operation>(),[busy,setBusy]=useState(false),[error,setError]=useState(''),[message,setMessage]=useState('')
 const alive=useRef(false),inFlight=useRef(false)
 useEffect(()=>{alive.current=true;return()=>{alive.current=false}},[])
 useEffect(()=>{const c=new AbortController();request<Account>(path,{signal:c.signal,cache:'no-store'}).then(setAccount,e=>{if(!c.signal.aborted)setError(e.message)});return()=>c.abort()},[path])
 async function open(next:Operation){setError('');setMessage('');setOperation(next);if(next==='link')try{setCandidates(await auth.users())}catch(e){setError((e as Error).message)}}
 async function submit(e:FormEvent<HTMLFormElement>){e.preventDefault();if(!account||!operation||busy||inFlight.current)return;const form=e.currentTarget,fields=new FormData(form);setBusy(true);setError('');setMessage('')
  const reason=String(fields.get('reason')||'');let body:unknown
  if(operation==='setup'){
   if(fields.get('temporaryPassword')!==fields.get('confirm')){setError('Las contraseñas no coinciden.');setBusy(false);return}
   body={accountId:account.id,username:fields.get('username'),temporaryPassword:fields.get('temporaryPassword'),active:fields.has('active'),reason}
  }else if(operation==='link')body={accountId:account.id,candidateId:Number(fields.get('candidateId')),reason}
  else if(operation==='email')body=emailAccountChangeBody(account,employee,String(fields.get('email')||''),fields.has('active'),fields.has('confirmed'),reason)
  else body={accountId:account.id,role:account.role==='EMPLOYEE'?'COMPANY_ADMIN':'EMPLOYEE',reason}
  inFlight.current=true
  try{
   if(operation==='email'){
    const result=await request<EmailResult>(path+'/email',{method:'PUT',body:JSON.stringify(body),cache:'no-store'})
    if(!alive.current)return
    form.reset();setAccount(result.account);setOperation(undefined)
    setMessage(account.login===result.account.login?'Email de contacto y acceso actualizados. El login no cambió.':'Email de contacto y acceso actualizados. La persona deberá usar el nuevo email; las sesiones del login anterior quedan revocadas.')
    onEmailUpdated(employee.id,result.contactEmail,result.temporaryCredentials)
   }else{
    const next=await request<Account>(path+'/'+operation,{method:'PUT',body:JSON.stringify(body)});if(!alive.current)return
    form.reset();setAccount(next);setOperation(undefined);setMessage('Cuenta actualizada. Las credenciales temporales deben compartirse por un canal seguro.')
   }
  }catch(e){if(alive.current){setError((e as Error).message+(operation==='email'?' Vuelve a abrir la ficha para comprobar el estado antes de reintentar. Si la cuenta ya se configuró y no recibiste la contraseña, usa recuperación en Usuarios.':''));for(const field of ['temporaryPassword','confirm']){const el=form.elements.namedItem(field);if(el instanceof HTMLInputElement)el.value=''}}}finally{inFlight.current=false;if(alive.current)setBusy(false)}
 }
 return <article className="card"><div className="card-head"><h3>Cuenta de acceso</h3><Link to="/users">Administrar cuentas</Link></div>{error&&<p className="error" role="alert">{error}</p>}{message&&<p role="status">{message}</p>}{!account&&!error&&<p role="status">Cargando cuenta…</p>}{account&&<>
  <dl className="employee-details"><div><dt>Email o usuario</dt><dd>{account.login}</dd></div><div><dt>Rol</dt><dd>{account.role==='COMPANY_ADMIN'?'Administrador':'Empleado'}</dd></div><div><dt>Acceso</dt><dd>{account.placeholder?'Pendiente de configurar':account.active?'Activo':'Desactivado'}{account.mustChangePassword&&!account.placeholder?' · cambio inicial obligatorio':''}</dd></div></dl>
  <div className="form-actions">{account.placeholder&&<><button className="primary" disabled={busy} onClick={()=>void open('setup')}>Configurar acceso</button><button className="secondary" disabled={busy} onClick={()=>void open('link')}>Vincular cuenta existente</button></>}{canChangeEmail&&account.id!==actorId&&<button className="secondary" disabled={busy} onClick={()=>void open('email')}>{account.placeholder?'Configurar acceso con email':'Actualizar email de acceso'}</button>}{(account.managementEligible||account.role==='COMPANY_ADMIN')&&<button className="secondary" disabled={busy} onClick={()=>void open('role')}>{account.role==='EMPLOYEE'?'Otorgar administración':'Retirar administración'}</button>}</div>
  {operation&&<form key={operation} className="form-grid" onSubmit={submit}>{operation==='setup'?<><label>Usuario sin email<input name="username" defaultValue={account.login} pattern="[a-z][a-z0-9._-]{2,79}" required maxLength={80}/></label><label>Contraseña temporal<input name="temporaryPassword" type="password" autoComplete="new-password" required minLength={12} maxLength={72}/></label><label>Confirmar contraseña<input name="confirm" type="password" autoComplete="new-password" required minLength={12} maxLength={72}/></label><label>Activar acceso ahora<input name="active" type="checkbox" disabled={!employee.active} defaultChecked={employee.active}/></label></>:operation==='link'?<><p className="wide form-note">Verifica la identidad. Una cuenta Usuario existente se pasará a Empleado y se revocarán sus sesiones; nunca se modifica su contraseña. Una cuenta Administrador solo puede vincularse a Management.</p><label>Cuenta existente<select name="candidateId" required defaultValue=""><option value="">Seleccionar cuenta verificada</option>{candidates.filter(u=>u.id!==account.id&&(u.role==='USER'||u.role==='COMPANY_ADMIN')).map(u=><option key={u.id} value={u.id}>{u.name} · {u.email} ({u.role})</option>)}</select></label></>:operation==='email'?<>
    <p className="wide form-note">{account.placeholder?'Se configurará esta misma cuenta con una contraseña temporal de una sola vez. Rol inicial: '+(account.managementEligible?'Administrador':'Empleado')+'. No se envía ningún correo.':'El email nuevo reemplazará el login y el contacto de la ficha. Las sesiones del login anterior se revocarán; se conservan contraseña, rol y estado de acceso.'}</p>
    <label className="wide">Nuevo email de acceso<input name="email" type="email" required maxLength={180} defaultValue={employee.email||(!account.placeholder&&account.login.includes('@')?account.login:'')}/></label>
    {account.placeholder&&<label>Activar acceso ahora<input name="active" type="checkbox" disabled={!employee.active} defaultChecked={employee.active}/></label>}
    <label className="wide">Verifiqué la identidad y confirmo este email<input name="confirmed" type="checkbox" required/></label>
   </>:<p className="wide form-note">{account.role==='EMPLOYEE'?'Concedes acceso a todas las funciones de su propia empresa, incluida administración. Este cambio no activa la cuenta.':'La cuenta pasará a acceso personal. Se revocarán sus sesiones anteriores.'}</p>}
   <label className="wide">Motivo (sin contraseñas)<input name="reason" required minLength={5} maxLength={250}/></label><div className="wide form-actions"><button type="button" className="secondary" disabled={busy} onClick={()=>setOperation(undefined)}>Cancelar</button><button className="primary" disabled={busy}>Confirmar cambio</button></div>
  </form>}
 </>}</article>
}
