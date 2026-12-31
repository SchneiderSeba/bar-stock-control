import {useEffect,useRef,useState} from 'react'
import type {TemporaryEmployeeCredentials} from './types'
export default function TemporaryEmployeeCredentialsDialog({credentials,onClose}:{credentials:TemporaryEmployeeCredentials;onClose:()=>void}){
 const [visible,setVisible]=useState(false),[feedback,setFeedback]=useState('')
 const reveal=useRef<HTMLButtonElement>(null),dialog=useRef<HTMLDialogElement>(null)
 useEffect(()=>{
  const node=dialog.current;if(node&&!node.open)node.showModal()
  reveal.current?.focus()
  const hide=()=>{if(document.hidden)setVisible(false)}
  document.addEventListener('visibilitychange',hide);return()=>{document.removeEventListener('visibilitychange',hide);if(node?.open)node.close()}
 },[])
 async function copy(value:string,label:string){
  try{await navigator.clipboard.writeText(value);setFeedback(label+' copiado. Comparte los datos por un canal seguro y elimina el contenido del portapapeles cuando termines.')}
  catch{setFeedback('No se pudo copiar. Puedes revelar y seleccionar los datos manualmente.')}
 }
 return <dialog ref={dialog} className="modal employee-credentials-dialog" aria-labelledby="employee-credentials-title" onCancel={e=>e.preventDefault()}>
  <div className="modal-head"><h2 id="employee-credentials-title">Cuenta de empleado creada</h2></div>
  <p className="form-note">Esta contraseña temporal se muestra una sola vez. No se envió ningún email. Compártela con la persona de forma privada; deberá cambiarla al iniciar sesión.</p>
  <dl className="employee-details"><div><dt>Rol</dt><dd>{credentials.role==='COMPANY_ADMIN'?'Administrador':'Empleado'}</dd></div><div><dt>Acceso</dt><dd>{credentials.active?'Activo':'Desactivado hasta que un administrador lo active'}</dd></div></dl>
  <div className="form-grid"><label className="wide">Email de acceso<input value={credentials.login} readOnly autoComplete="off"/></label>
   <button type="button" className="secondary" onClick={()=>void copy(credentials.login,'Email')}>Copiar email</button>
   <label className="wide">Contraseña temporal<input type={visible?'text':'password'} value={credentials.temporaryPassword} readOnly autoComplete="off"/></label>
   <button ref={reveal} type="button" className="secondary" onClick={()=>setVisible(v=>!v)}>{visible?'Ocultar contraseña':'Mostrar contraseña'}</button>
   <button type="button" className="secondary" onClick={()=>void copy(credentials.temporaryPassword,'Contraseña')}>Copiar contraseña</button>
   {feedback&&<p role="status" className="wide">{feedback}</p>}
   <p className="wide form-note">Después de cerrar esta ventana no podrás recuperar la contraseña. Si se pierde, restablécela desde Usuarios; no vuelvas a crear la ficha.</p>
   <button className="wide primary" type="button" onClick={onClose}>Entendido, ir a la ficha</button>
  </div>
 </dialog>
}
