import {useEffect,useState,type FormEvent} from 'react'
import {Link} from 'react-router-dom'
import {auth,request} from './api'
import type {LaborEmployee,User} from './types'
type Account={id:number;login:string;role:'EMPLOYEE'|'COMPANY_ADMIN';active:boolean;mustChangePassword:boolean;placeholder:boolean;managementEligible:boolean}
type Operation='setup'|'link'|'role'
export default function EmployeeAccountPanel({employee}:{employee:LaborEmployee}){
 const path=`/admin/employees/${employee.id}/account`
 const [account,setAccount]=useState<Account>(),[candidates,setCandidates]=useState<User[]>([]),[operation,setOperation]=useState<Operation>(),[busy,setBusy]=useState(false),[error,setError]=useState(''),[message,setMessage]=useState('')
 useEffect(()=>{const c=new AbortController();request<Account>(path,{signal:c.signal,cache:'no-store'}).then(setAccount,e=>{if(!c.signal.aborted)setError(e.message)});return()=>c.abort()},[path])
 async function open(next:Operation){setError('');setMessage('');setOperation(next);if(next==='link')try{setCandidates(await auth.users())}catch(e){setError((e as Error).message)}}
 async function submit(e:FormEvent<HTMLFormElement>){e.preventDefault();if(!account||!operation||busy)return;const form=e.currentTarget,fields=new FormData(form);setBusy(true);setError('');setMessage('')
  const reason=String(fields.get('reason')||'');let body:unknown
  if(operation==='setup'){
   if(fields.get('temporaryPassword')!==fields.get('confirm')){setError('Las contraseñas no coinciden.');setBusy(false);return}
   body={accountId:account.id,username:fields.get('username'),temporaryPassword:fields.get('temporaryPassword'),active:fields.has('active'),reason}
  }else if(operation==='link')body={accountId:account.id,candidateId:Number(fields.get('candidateId')),reason}
  else body={accountId:account.id,role:account.role==='EMPLOYEE'?'COMPANY_ADMIN':'EMPLOYEE',reason}
  try{const next=await request<Account>(path+'/'+operation,{method:'PUT',body:JSON.stringify(body)});form.reset();setAccount(next);setOperation(undefined);setMessage('Cuenta actualizada. Las credenciales temporales deben compartirse por un canal seguro.')}
  catch(e){setError((e as Error).message);for(const field of ['temporaryPassword','confirm']){const el=form.elements.namedItem(field);if(el instanceof HTMLInputElement)el.value=''}}finally{setBusy(false)}
 }
 return <article className="card"><div className="card-head"><h3>Cuenta de acceso</h3><Link to="/users">Administrar cuentas</Link></div>{error&&<p className="error" role="alert">{error}</p>}{message&&<p role="status">{message}</p>}{!account&&!error&&<p role="status">Cargando cuenta…</p>}{account&&<>
  <dl className="employee-details"><div><dt>Email o usuario</dt><dd>{account.login}</dd></div><div><dt>Rol</dt><dd>{account.role==='COMPANY_ADMIN'?'Administrador':'Empleado'}</dd></div><div><dt>Acceso</dt><dd>{account.placeholder?'Pendiente de configurar':account.active?'Activo':'Desactivado'}{account.mustChangePassword&&!account.placeholder?' · cambio inicial obligatorio':''}</dd></div></dl>
  <div className="form-actions">{account.placeholder&&<><button className="primary" disabled={busy} onClick={()=>void open('setup')}>Configurar acceso</button><button className="secondary" disabled={busy} onClick={()=>void open('link')}>Vincular cuenta existente</button></>}{(account.managementEligible||account.role==='COMPANY_ADMIN')&&<button className="secondary" disabled={busy} onClick={()=>void open('role')}>{account.role==='EMPLOYEE'?'Otorgar administración':'Retirar administración'}</button>}</div>
  {operation&&<form key={operation} className="form-grid" onSubmit={submit}>{operation==='setup'?<><label>Usuario sin email<input name="username" defaultValue={account.login} pattern="[a-z][a-z0-9._-]{2,79}" required maxLength={80}/></label><label>Contraseña temporal<input name="temporaryPassword" type="password" autoComplete="new-password" required minLength={12} maxLength={72}/></label><label>Confirmar contraseña<input name="confirm" type="password" autoComplete="new-password" required minLength={12} maxLength={72}/></label><label>Activar acceso ahora<input name="active" type="checkbox" disabled={!employee.active} defaultChecked={employee.active}/></label></>:operation==='link'?<><p className="wide form-note">Verifica la identidad. Una cuenta Usuario existente se pasará a Empleado y se revocarán sus sesiones; nunca se modifica su contraseña. Una cuenta Administrador solo puede vincularse a Management.</p><label>Cuenta existente<select name="candidateId" required defaultValue=""><option value="">Seleccionar cuenta verificada</option>{candidates.filter(u=>u.id!==account.id&&(u.role==='USER'||u.role==='COMPANY_ADMIN')).map(u=><option key={u.id} value={u.id}>{u.name} · {u.email} ({u.role})</option>)}</select></label></>:<p className="wide form-note">{account.role==='EMPLOYEE'?'Concedes acceso a todas las funciones de su propia empresa, incluida administración. Este cambio no activa la cuenta.':'La cuenta pasará a acceso personal. Se revocarán sus sesiones anteriores.'}</p>}
   <label className="wide">Motivo (sin contraseñas)<input name="reason" required minLength={5} maxLength={250}/></label><div className="wide form-actions"><button type="button" className="secondary" disabled={busy} onClick={()=>setOperation(undefined)}>Cancelar</button><button className="primary" disabled={busy}>Confirmar cambio</button></div>
  </form>}
 </>}</article>
}
