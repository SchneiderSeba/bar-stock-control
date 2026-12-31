import {useEffect,useRef,useState} from 'react'
import {ApiError,request,type DeliveryStatus} from './api'
import {supportHeaders} from './companyScope'
import {isTestWorkspace} from './testWorkspace'
import {purchaseLabel,validReceipt} from './purchaseDelivery'
import {remainingRecipients,readyToSend,type MailDeliveryStatus,type MailPanelIdentity} from './managersMailIntent'
import './managers-mail.css'

type Props={locationId:number;date:string;reportId:number|null;revision:number;state:'DRAFT'|'FINALIZED'}
type Delivery={id:string;recipient:string;subject:string;status:MailDeliveryStatus;sendErrorCode:string|null;sendStartedAt:string|null;sentAt:string|null;
 sentBy:string|null;providerMessageId:string|null;deliveryStatus:DeliveryStatus|null;deliveryCheckedAt:string|null;deliveryAttemptedAt:string|null;deliveryErrorCode:string|null}
type Panel=Omit<MailPanelIdentity,'deliveries'>&{salesState:string;filename:string;subject:string;pdfAvailable:boolean;canManage:boolean;sendDisabledReason:string|null;
 deliveryLookupAllowed:boolean;configRevision:number;deliveries:Delivery[]}
type Preview={key:string;hash:string;url:string;filename:string;blob:Blob;imageUrl?:string;page?:number;pageCount?:number}

const errorText=(error:unknown)=>error instanceof Error?error.message:'No se pudo completar la operación.'
const dateTime=(d:string|null)=>d?new Date(d).toLocaleString('es-IE',{timeZone:'Europe/Dublin'}):'—'
const requestBody=(method:string,body:unknown)=>({method,body:JSON.stringify(body)})
const label=(row:Delivery)=>row.status==='READY'?'Listo para revisar':purchaseLabel(row.status,row.deliveryStatus)
const lookupText=(code:string)=>({
 lookup_not_configured:'Consulta de Resend no configurada.',busy:'Servicio de consulta ocupado. Espera al menos un minuto.',
 lookup_unavailable:'No se pudo consultar la entrega. Se conserva el último resultado.',
 receipt_unverified:'La referencia no coincide con los datos del informe.'
} as Record<string,string>)[code]||'No se pudo verificar esta referencia.'
const sendErrorText=(code:string)=>({
 not_configured:'Servicio de correo deshabilitado. No se contactó a Resend.',
 busy:'Servicio ocupado. No se contactó a Resend.',
 unauthorized:'El servicio rechazó la autorización antes de enviar.',
 invalid_request:'El servicio rechazó los datos antes de enviar.',
 provider_rejected:'Resend rechazó el correo. Verifica antes de tomar otra acción.',
 provider_uncertain:'Resend pudo haber recibido el correo. No reenviar.',
 transport_uncertain:'No se pudo confirmar la respuesta. No reenviar.'
} as Record<string,string>)[code]||'Consulta el estado antes de intentar otra acción.'
async function pdfBlob(path:string,hash:string,signal:AbortSignal){
 const headers=new Headers();supportHeaders(headers,path)
 if(isTestWorkspace())headers.set('X-BarStock-Workspace','demo')
 const response=await fetch('/api'+path+'/pdf?fingerprint='+encodeURIComponent(hash),{headers,credentials:'same-origin',cache:'no-store',signal})
 if(!response.ok){
  if(response.status===401)window.dispatchEvent(new Event('session-expired'))
  const details=await response.json().catch(()=>({}))
  throw new ApiError(details.message||'No se pudo obtener el PDF.',response.status)
 }
 const blob=await response.blob()
 if(blob.type!=='application/pdf'||!blob.size||blob.size>1_500_000)throw new Error('El archivo recibido no es un PDF válido.')
 return blob
}

export default function ManagersNotesEmail(props:Props){
 // Scope renders immediately fail closed when navigating to a different report.
 const key=[props.locationId,props.date,props.reportId,props.revision,props.state].join(':')
 const path='/general/managers-notes/'+props.locationId+'/'+props.date+'/mail'
 const latestKey=useRef(key);latestKey.current=key
 const mounted=useRef(false),busyRef=useRef(false),preserveRecipientsFor=useRef<string|undefined>(undefined)
 const [loaded,setLoaded]=useState<{key:string;panel:Panel}>()
 const panel=loaded?.key===key?loaded.panel:undefined
 const [recipientText,setRecipientText]=useState(''),[receipts,setReceipts]=useState<Record<string,string>>({})
 const [preview,setPreview]=useState<Preview>(),[confirmed,setConfirmed]=useState(false)
 const previewRequest=useRef<AbortController|undefined>(undefined)
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[status,setStatus]=useState(''),[reload,setReload]=useState(0)
 const currentPreview=preview?.key===key&&preview.hash===panel?.fingerprint?preview:undefined
 const pending=panel?remainingRecipients(panel):[]
 const current=panel!==undefined&&panel.reportId===props.reportId&&panel.reportRevision===props.revision&&panel.reportState===props.state
 const sendEnabled=panel!==undefined&&readyToSend(panel,props.reportId,props.revision,props.state,currentPreview?.imageUrl?currentPreview.hash:null,confirmed)&&!busy
 useEffect(()=>{mounted.current=true;return()=>{mounted.current=false}},[])
 useEffect(()=>{
  let active=true;const controller=new AbortController()
  const keepDraft=preserveRecipientsFor.current===key;preserveRecipientsFor.current=undefined
  setLoaded(undefined);setConfirmed(false);setPreview(undefined);setStatus('');setError('');setReceipts({})
  request<Panel>(path,{cache:'no-store',signal:controller.signal}).then(value=>{
   if(active&&!controller.signal.aborted){setLoaded({key,panel:value});if(!keepDraft)setRecipientText(value.recipients.join('\n'))}
  }).catch(e=>{if(active&&!controller.signal.aborted)setError(errorText(e))})
  return()=>{active=false;controller.abort()}
 },[key,path,reload])
 useEffect(()=>{
  function salesUpdated(event:Event){
   const detail=(event as CustomEvent<{locationId:number;date:string}>).detail
   if(detail?.locationId===props.locationId&&detail.date===props.date&&(!busyRef.current||previewRequest.current)){
    previewRequest.current?.abort()
    // Toast has a separate persisted revision. Invalidate the PDF/confirmation when its snapshot changes.
    preserveRecipientsFor.current=key;setConfirmed(false);setPreview(undefined);setReload(n=>n+1)
   }
  }
  window.addEventListener('barstock:managers-sales-updated',salesUpdated)
  return()=>window.removeEventListener('barstock:managers-sales-updated',salesUpdated)
 },[key,props.locationId,props.date])
 useEffect(()=>()=>{previewRequest.current?.abort()},[key])
 useEffect(()=>()=>{if(preview?.url)URL.revokeObjectURL(preview.url)},[preview?.url])
 useEffect(()=>()=>{if(preview?.imageUrl)URL.revokeObjectURL(preview.imageUrl)},[preview?.imageUrl])
 function stillCurrent(target:string){return mounted.current&&latestKey.current===target}
 async function action(run:(target:string)=>Promise<void>){
  if(busyRef.current)return;busyRef.current=true;setBusy(true);setError('');setStatus('')
  try{await run(key)}catch(e){if(stillCurrent(key)&&!(e instanceof DOMException&&e.name==='AbortError'))setError(errorText(e))}
  finally{busyRef.current=false;if(mounted.current)setBusy(false)}
 }
 async function refreshPanel(target:string){
  const value=await request<Panel>(path,{cache:'no-store'})
  if(stillCurrent(target)){setLoaded({key:target,panel:value});setConfirmed(false);setPreview(undefined);setRecipientText(value.recipients.join('\n'))}
 }
 function refresh(){preserveRecipientsFor.current=undefined;setConfirmed(false);setPreview(undefined);setReload(n=>n+1)}
 async function displayPage(snapshot:Preview,page:number,signal:AbortSignal){
  const rendering=new AbortController()
  const cancel=()=>rendering.abort()
  signal.addEventListener('abort',cancel,{once:true})
  const timeout=window.setTimeout(cancel,30_000)
  try{
   const {renderPdfPage}=await import('./managersPdfPreview')
   if(signal.aborted||rendering.signal.aborted)throw new DOMException('Vista previa cancelada.','AbortError')
   const result=await renderPdfPage(snapshot.blob,page,rendering.signal)
   if(signal.aborted||!stillCurrent(snapshot.key))return
   const imageUrl=URL.createObjectURL(result.image)
   setPreview({...snapshot,imageUrl,page:result.page,pageCount:result.pageCount})
  }catch(e){
   if(signal.aborted)throw new DOMException('Vista previa cancelada.','AbortError')
   throw new Error('No se pudo generar la imagen del informe. Puedes descargar el PDF original o intentar abrir la vista previa otra vez.',{cause:e})
  }finally{window.clearTimeout(timeout);signal.removeEventListener('abort',cancel)}
 }
 function viewPdf(){
  if(!panel||!current||!panel.pdfAvailable)return
  const hash=panel.fingerprint,filename=panel.filename
  void action(async target=>{
   setConfirmed(false);setPreview(undefined)
   previewRequest.current?.abort()
   const controller=new AbortController();previewRequest.current=controller
   try{
    const blob=await pdfBlob(path,hash,controller.signal)
    if(controller.signal.aborted||!stillCurrent(target))return
    const snapshot={key:target,hash,url:URL.createObjectURL(blob),filename,blob}
    // Keep the original downloadable even if the device cannot rasterize it.
    setPreview(snapshot)
    await displayPage(snapshot,1,controller.signal)
   }finally{if(previewRequest.current===controller)previewRequest.current=undefined}
  })
 }
 function changePreviewPage(page:number){
  if(!currentPreview?.pageCount||page<1||page>currentPreview.pageCount)return
  const snapshot=currentPreview
  void action(async ()=>{
   setConfirmed(false)
   previewRequest.current?.abort()
   const controller=new AbortController();previewRequest.current=controller
   try{await displayPage(snapshot,page,controller.signal)}
   finally{if(previewRequest.current===controller)previewRequest.current=undefined}
  })
 }
 function configure(){
  if(!panel||!panel.canManage)return
  const recipients=recipientText.split(/\r?\n/).map(x=>x.trim()).filter(Boolean)
  const revision=panel.configRevision
  if(recipients.length>10){setError('Configura hasta diez destinatarios por local.');return}
  void action(async target=>{
   setConfirmed(false);setPreview(undefined)
   try{const value=await request<Panel>(path+'/recipients',requestBody('PUT',{revision,recipients}))
    if(stillCurrent(target)){setLoaded({key:target,panel:value});setRecipientText(value.recipients.join('\n'));setStatus('Destinatarios guardados para este local.')}
   }catch(e){try{await refreshPanel(target)}catch{if(stillCurrent(target))setLoaded(undefined)}throw e}
  })
 }
 function sendReports(){
  if(!sendEnabled||!panel||!currentPreview)return
  const snapshot=panel,targets=remainingRecipients(snapshot)
  void action(async target=>{
   // Every recipient was explicitly listed and accepted in this exact preview. Stop if scope changes or one response is uncertain.
   setConfirmed(false)
   let stopped=false,count=0
   try{
    for(const recipient of targets){
     if(!stillCurrent(target))break
     const row=await request<Delivery>(path+'/send',requestBody('POST',{
      confirmed:true,reportId:snapshot.reportId,reportRevision:snapshot.reportRevision,
      configRevision:snapshot.configRevision,fingerprint:snapshot.fingerprint,recipient
     }))
     if(row.status!=='SENT'){stopped=true;break}
     count++
    }
    if(stillCurrent(target)){await refreshPanel(target);setStatus(stopped?'Envío detenido: revisa el resultado y los destinatarios restantes antes de continuar.':count+' correo(s) aceptado(s) por Resend. La entrega se verifica por separado.')}
   }catch(e){
    // A disconnected browser could have lost a successful response. Server is authoritative; never launch another batch automatically.
    if(stillCurrent(target))try{await refreshPanel(target)}catch{setLoaded(undefined)}
    throw e
   }
  })
 }
 function lookup(row:Delivery){
  if(!panel?.deliveryLookupAllowed||(!row.providerMessageId&&!validReceipt(receipts[row.id]||'')))return
  const messageId=row.providerMessageId?undefined:(receipts[row.id]||'').trim()
  void action(async target=>{
   setConfirmed(false)
   try{await request<Delivery>(path+'/deliveries/'+row.id+'/status',requestBody('POST',{messageId}))
    if(stillCurrent(target)){await refreshPanel(target);setStatus('Consulta de entrega registrada; no se envió ningún correo.')}
   }catch(e){if(stillCurrent(target))try{await refreshPanel(target)}catch{setLoaded(undefined)}throw e}
  })
 }
 const recipientChanged=!!panel&&recipientText.trim()!==panel.recipients.join('\n')
 return <section className="card managers-mail">
  <header className="managers-mail-head"><div><h2>Exportar informe</h2><p className="section-copy">PDF del día seleccionado y envío manual. Usa la última versión guardada. No modifica ventas, notas ni la automatización de Drive.</p></div>
   <button className="secondary" disabled={busy} onClick={refresh}>Actualizar estado</button></header>
  {error&&<p className="error" role="alert">{error}</p>}
  {status&&<p className="managers-mail-notice" role="status">{status}</p>}
  {!panel&&!error&&<p role="status">Cargando estado del informe…</p>}
  {panel&&<>
   <div className="managers-mail-actions"><button className="secondary" disabled={busy||!current||!panel.pdfAvailable} onClick={viewPdf}>Vista previa del informe</button>
    {currentPreview&&<a className="secondary" href={currentPreview.url} download={currentPreview.filename}>Descargar PDF</a>}
    {!panel.pdfAvailable&&<small>Guarda el borrador para generar su PDF.</small>}
   </div>
   {panel.salesState!=='FINAL'&&<p className="section-copy">El PDF señala expresamente las ventas provisionales o no disponibles. El correo se habilita con ventas finales.</p>}
   {currentPreview&&<div className="managers-mail-preview"><div className="managers-mail-actions"><strong>{currentPreview.filename}</strong>
    <button className="secondary" disabled={busy} onClick={()=>{setPreview(undefined);setConfirmed(false)}}>Cerrar vista previa</button></div>
    {currentPreview.imageUrl?<><div className="managers-mail-page-nav" aria-label="Páginas del informe">
     <button className="secondary" disabled={busy||currentPreview.page===1} onClick={()=>changePreviewPage(currentPreview.page!-1)}>Anterior</button>
     <span role="status">Página {currentPreview.page} de {currentPreview.pageCount}</span>
     <button className="secondary" disabled={busy||currentPreview.page===currentPreview.pageCount} onClick={()=>changePreviewPage(currentPreview.page!+1)}>Siguiente</button>
    </div><img className="managers-mail-page-image" src={currentPreview.imageUrl} alt={'Managers Notes del '+props.date+', página '+currentPreview.page+' de '+currentPreview.pageCount}/></>:
    busy&&<p role="status">Generando imagen del informe…</p>}
   </div>}
   {panel.canManage&&<>
    <div className="managers-mail-config">
     <div><h3>Destinatarios de este local</h3><p className="section-copy">Una dirección por línea (máximo diez). Se aplica a este local únicamente. Guardar no envía ningún correo.</p></div>
     <label>Emails autorizados<textarea rows={4} maxLength={1810} value={recipientText} disabled={busy}
       onChange={event=>{setRecipientText(event.target.value);setConfirmed(false)}} placeholder="manager@example.invalid"/></label>
     <div className="managers-mail-actions"><button className="secondary" disabled={busy||!recipientChanged} onClick={configure}>Guardar destinatarios</button></div>
    </div>
    <div className="managers-mail-send">
     <h3>Enviar el reporte diario</h3>
     <dl><dt>Asunto</dt><dd>{panel.subject}<small> Se añade una referencia única por destinatario.</small></dd>
      <dt>Remitente</dt><dd>BarStock · servicio privado de correo</dd>
      <dt>Mensaje</dt><dd>Please find attached the finalized Managers Notes report for this business day.<br/>Kind regards, BarStock</dd>
      <dt>Adjunto</dt><dd>{panel.filename}</dd>
      <dt>Destinatarios pendientes ({pending.length})</dt><dd>{pending.length?<ul>{pending.map(addr=><li key={addr}>{addr}</li>)}</ul>:'Ninguno'}</dd></dl>
     {panel.sendDisabledReason&&<p className="managers-mail-notice">{panel.sendDisabledReason}</p>}
     {recipientChanged&&<p className="managers-mail-notice">Guarda o descarta los cambios de destinatarios y revisa el PDF antes de enviar.</p>}
     {panel.canSend&&pending.length>0&&<label className="managers-mail-confirm"><input type="checkbox" checked={confirmed}
      disabled={busy||!current||!currentPreview?.imageUrl||recipientChanged} onChange={e=>setConfirmed(e.target.checked)}/>
      He revisado el PDF y autorizo el envío real a todos los destinatarios pendientes que figuran arriba.</label>}
     <div className="managers-mail-actions"><button className="primary" disabled={!sendEnabled||recipientChanged}
      onClick={sendReports}>Enviar reporte por email</button></div>
    </div>
    <h3>Historial de envíos del informe</h3>
    {!panel.deliveries.length?<p className="section-copy">Todavía no hay intentos guardados.</p>:
     <div className="managers-mail-history">{panel.deliveries.map(row=><article key={row.id} className="managers-mail-delivery">
      <strong>{row.recipient}</strong><span className={'managers-mail-badge '+row.status.toLowerCase()}>{label(row)}</span>
      <small>{row.subject}</small><small>Enviado: {dateTime(row.sentAt)} {row.sentBy&&' · Por: '+row.sentBy} · Última consulta: {dateTime(row.deliveryCheckedAt)}</small>
      {row.providerMessageId&&<small>Referencia Resend: {row.providerMessageId}</small>}
      {row.sendErrorCode&&row.status!=='SENT'&&<small role="status">{sendErrorText(row.sendErrorCode)}</small>}
      {row.deliveryErrorCode&&<small role="status">{lookupText(row.deliveryErrorCode)}</small>}
      {(row.status==='UNCERTAIN'||row.status==='SENDING')&&<p className="managers-mail-notice">No reenviar. Verifica el resultado con el proveedor antes de cualquier otra acción.</p>}
      {row.status!=='READY'&&panel.deliveryLookupAllowed&&<>
       {!row.providerMessageId&&<label>Referencia del correo Resend<input maxLength={36} disabled={busy} value={receipts[row.id]||''}
        onChange={e=>setReceipts(prev=>({...prev,[row.id]:e.target.value}))} placeholder="UUID verificado por asunto y destinatario"/></label>}
       <div className="managers-mail-actions"><button className="secondary" disabled={busy||(!row.providerMessageId&&!validReceipt(receipts[row.id]||''))}
        onClick={()=>lookup(row)}>Consultar entrega</button></div>
      </>}
     </article>)}</div>}
   </>}
  </>}
 </section>
}
