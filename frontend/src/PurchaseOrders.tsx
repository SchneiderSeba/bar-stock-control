import {support} from './companyScope'
import {useEffect,useRef,useState,type FormEvent} from 'react'
import {api,purchaseOrdersApi,locationsApi,ApiError,type BarLocation,type PurchaseDetails,type PurchaseInput,type PurchaseSummary} from './api'
import {Link} from 'react-router-dom'
import {isTestWorkspace} from './testWorkspace'
import type {InvoiceProductOption,Supplier,User} from './types'
import './purchase-orders.css'
import {usePurchaseBusinessDate} from './usePurchaseBusinessDate'
import {availableDelivery,canSendDraft,canDuplicateDraft,expiredDraft,offerKey,restoreDraftLines,validOrderQuantity,type Choice} from './purchaseOrderDraft'

const money=(value:number|null)=>value===null?'—':new Intl.NumberFormat('en-IE',{style:'currency',currency:'EUR'}).format(value)
import {purchaseLabel,validReceipt,lookupError} from './purchaseDelivery'
const keyOf=(item:InvoiceProductOption)=>offerKey(item.productId,item.supplierSku)
type Contact=Pick<PurchaseInput,'locationId'|'customerNumber'|'phone'|'replyTo'|'comment'|'deliveryDate'>
const emptyContact:Contact={locationId:0,customerNumber:'',phone:'',replyTo:'',comment:'',deliveryDate:''}
function err(error:unknown){return error instanceof Error?error.message:'No se pudo completar la operación.'}

export default function PurchaseOrders({user,suppliers}:{user:User;suppliers:Supplier[]}){
 const storageKey='barstock-purchase-order-pending-v1:'+user.id+':'+(isTestWorkspace()?'demo':'live')+(user.multiTenant?':company:'+(support?.id??user.companyId):'')
 const [pending,setPending]=useState<PurchaseInput|null>(()=>{try{return JSON.parse(sessionStorage.getItem(storageKey)||'null')}catch{return null}})
 const [settings,setSettings]=useState<{today:string;disabledReason:string|null;defaultReplyTo?:string}>()
 const [settingsError,setSettingsError]=useState('')
 const [locations,setLocations]=useState<BarLocation[]>(),[locationsError,setLocationsError]=useState(''),[locationsReload,reloadLocations]=useState(0)
 const [history,setHistory]=useState<PurchaseSummary[]>([]),[page,setPage]=useState(0),[hasNext,setHasNext]=useState(false),[historyError,setHistoryError]=useState('')
 const [supplierId,setSupplierId]=useState(0),[catalog,setCatalog]=useState<InvoiceProductOption[]>([]),[catalogError,setCatalogError]=useState(''),[loading,setLoading]=useState(false)
 const [query,setQuery]=useState(''),[choices,setChoices]=useState<Record<string,Choice>>({})
 const [step,setStep]=useState<1|2>(1),[contact,setContact]=useState<Contact>(emptyContact)
 const [details,setDetails]=useState<PurchaseDetails>(),[busy,setBusy]=useState(false),[error,setError]=useState(''),[confirmed,setConfirmed]=useState(false)
 const [receiptInput,setReceiptInput]=useState('')
 useEffect(()=>{setReceiptInput('')},[details?.id])
 const [catalogReload,reloadCatalog]=useState(0),[historyReload,reloadHistory]=useState(0),[settingsReload,reloadSettings]=useState(0)
 const busyRef=useRef(false)
 const {today,error:dateError,refresh:refreshDate}=usePurchaseBusinessDate()
 const [supplierOverride,setSupplierOverride]=useState<Supplier[]>()
 const currentSuppliers=supplierOverride??suppliers
 const [copiedFrom,setCopiedFrom]=useState(''),[copyWarnings,setCopyWarnings]=useState<string[]>([]),[copyReviewed,setCopyReviewed]=useState(false)
 const restoreRef=useRef<PurchaseDetails|undefined>(undefined)
 const isExpired=details?expiredDraft(details.status,details.order.deliveryDate,today):false
 const [destinationCheckPending,setDestinationCheckPending]=useState(false)
 const destinationChanged=details?.status==='DRAFT'?details.destinationChangedReason:null
 const sendDisabled=!!destinationChanged||destinationCheckPending||!!details?.disabledReason||!!settings?.disabledReason||!!settingsError
 const canDuplicate=details?canDuplicateDraft(details.status,details.order.deliveryDate,today,!!destinationChanged):false
 const copyBlocked=copyWarnings.length>0&&!copyReviewed
 const lastDate=useRef<string|undefined>(undefined)
 useEffect(()=>{if(today&&today!==lastDate.current){setConfirmed(false);lastDate.current=today}},[today])
 useEffect(()=>{let alive=true;setSettingsError('');purchaseOrdersApi.settings().then(r=>{if(alive)setSettings(r)}).catch(e=>{if(alive)setSettingsError(err(e))});return()=>{alive=false}},[settingsReload])
 useEffect(()=>{let alive=true;setLocationsError('');setLocations(undefined);locationsApi.list().then(r=>{if(alive)setLocations(r)}).catch(e=>{if(alive)setLocationsError(err(e))});return()=>{alive=false}},[locationsReload])
 useEffect(()=>{let alive=true;setHistoryError('');setHistory([]);purchaseOrdersApi.list(page).then(r=>{if(alive){setHistory(r.items);setHasNext(r.hasNext)}}).catch(e=>{if(alive)setHistoryError(err(e))});return()=>{alive=false}},[page,historyReload])
 useEffect(()=>{
  const controller=new AbortController();setCatalog([]);setCatalogError('')
  if(!supplierId){setLoading(false);return}
  setLoading(true)
  purchaseOrdersApi.catalog(supplierId,controller.signal).then(result=>{if(!controller.signal.aborted){setCatalog(result);const original=restoreRef.current;if(original&&original.order.supplierId===supplierId){const restored=restoreDraftLines(original.order.lines,result);setChoices(restored.choices);setCopyWarnings(restored.unresolved.map(line=>line.sku+' · '+line.name+' ('+line.quantity+' '+line.unit+')'));setCopyReviewed(false);restoreRef.current=undefined}}}).catch(e=>{if(!controller.signal.aborted)setCatalogError(err(e))}).finally(()=>{if(!controller.signal.aborted)setLoading(false)})
  return()=>controller.abort()
 },[supplierId,catalogReload])
 const selected=catalog.flatMap(item=>{const choice=choices[keyOf(item)];return choice&&Number(choice.quantity)>0?[{item,choice}]:[]})
 const valid=selected.length>0&&selected.length<=100&&!Object.entries(choices).some(([key,c])=>c.quantity!==''&&(!Number.isFinite(Number(c.quantity))||Number(c.quantity)<0||(Number(c.quantity)>0&&!catalog.some(item=>keyOf(item)===key))))&&selected.every(({choice,item})=>validOrderQuantity(choice.quantity,item.unit))
 const supplier=currentSuppliers.find(s=>s.id===supplierId)
 const location=locations?.find(l=>l.id===contact.locationId)
 function choose(item:InvoiceProductOption,value:string){setChoices(previous=>({...previous,[keyOf(item)]:{quantity:value}}))}
 function updateContact<K extends keyof Contact>(field:K,value:Contact[K]){setContact(previous=>({...previous,[field]:value}))}
 async function action(run:()=>Promise<void>){if(busyRef.current)return;busyRef.current=true;setBusy(true);setError('');try{await run()}catch(e){setError(err(e))}finally{busyRef.current=false;setBusy(false)}}
 function completed(order:PurchaseDetails){setDetails(order);setDestinationCheckPending(false);setConfirmed(false);reloadHistory(n=>n+1)}
 function clearPending(){sessionStorage.removeItem(storageKey);setPending(null)}
 async function createExisting(input:PurchaseInput,initial=false){await action(async()=>{try{const result=await purchaseOrdersApi.create(input);completed({...result,disabledReason:settings?.disabledReason||result.disabledReason});clearPending()}catch(e){if(e instanceof ApiError&&e.status===400&&(initial||!input.locationId))clearPending();throw e}})}
 function submit(event:FormEvent){
  event.preventDefault()
  if(!valid||copyBlocked||pending||!settings||!supplier?.email||!location||loading||catalogError||!availableDelivery(contact.deliveryDate,today))return
  const body:PurchaseInput={requestId:crypto.randomUUID(),supplierId,...contact,items:selected.map(({item,choice})=>({productId:item.productId,supplierSku:item.supplierSku,quantity:Number(choice.quantity)}))}
  try{sessionStorage.setItem(storageKey,JSON.stringify(body));setPending(body)}catch{setError('Este navegador no permite guardar temporalmente la referencia del pedido. No se creó ningún pedido.');return}
  void createExisting(body,true)
 }
 function recover(){if(pending)void action(async()=>{const result=await purchaseOrdersApi.get(pending.requestId);completed(result);clearPending()})}
 function reset(){setDestinationCheckPending(false);restoreRef.current=undefined;setCopiedFrom('');setCopyWarnings([]);setCopyReviewed(false);setDetails(undefined);setSupplierId(0);setChoices({});setContact(emptyContact);setStep(1);setConfirmed(false);setError('')}
 function refresh(id:string){void action(async()=>{if(details?.id===id){setConfirmed(false);setDestinationCheckPending(true)}completed(await purchaseOrdersApi.get(id))})}
 function lookupDelivery(){if(details&&details.deliveryLookupAllowed&&(details.providerMessageId||validReceipt(receiptInput)))void action(async()=>completed(await purchaseOrdersApi.deliveryStatus(details.id,details.providerMessageId?undefined:receiptInput.trim())))}
 function send(){if(details&&canSendDraft(details.status,details.order.deliveryDate,today,confirmed,sendDisabled))void action(async()=>{try{const result=await purchaseOrdersApi.send(details.id,details.order.recipient);completed(result)}catch(e){setConfirmed(false);setDestinationCheckPending(true);refreshDate();reloadSettings(n=>n+1);try{completed(await purchaseOrdersApi.get(details.id))}catch{/* uncertain current state: keep send blocked until refresh */}throw e}})}
 function duplicate(){if(!details||!canDuplicate||pending||destinationCheckPending)return;const original=details
  void action(async()=>{
   const [freshSuppliers,freshLocations]=await Promise.all([api.suppliers(),locationsApi.list()])
   const currentSupplier=freshSuppliers.find(s=>s.id===original.order.supplierId)
   reset();setSupplierOverride(freshSuppliers);setLocations(freshLocations);setCopiedFrom(original.order.number);setQuery('')
   setContact({locationId:freshLocations.some(l=>l.id===original.order.locationId)?original.order.locationId!:0,customerNumber:original.order.customerNumber,phone:original.order.phone,replyTo:original.order.replyTo,comment:original.order.comment,deliveryDate:''})
   if(currentSupplier){restoreRef.current=original;setSupplierId(currentSupplier.id);reloadCatalog(n=>n+1)}
   else setCopyWarnings(original.order.lines.map(line=>line.sku+' · '+line.name+' ('+line.quantity+' '+line.unit+')'))
   reloadSettings(n=>n+1)
  })
 }
 return <div className="po-layout">
  <div className="toolbar"><p className="section-copy">Crea pedidos de compra por proveedor. El stock solo cambia al registrar una recepción en Facturas.</p>{details&&!pending&&<button className="secondary" disabled={busy} onClick={reset}>＋ Nuevo pedido</button>}</div>
  {!today&&<div className="po-notice" role="status">{dateError||'Verificando la fecha operativa de Dublín…'} Crear o enviar requiere una fecha confirmada. {dateError&&<button className="secondary" onClick={refreshDate}>Reintentar fecha</button>}</div>}
  {settingsError&&<div className="error" role="alert">{settingsError} <button className="secondary" onClick={()=>reloadSettings(n=>n+1)}>Reintentar</button></div>}
  {locationsError&&<div className="error" role="alert">{locationsError} <button className="secondary" onClick={()=>reloadLocations(n=>n+1)}>Reintentar locales</button></div>}
  {locations?.length===0&&<p className="po-notice">Registra un local en <Link to="/locations">Localización</Link> antes de crear un pedido.</p>}
  {settings?.disabledReason&&<div className="po-notice" role="status">{settings.disabledReason} Puedes guardar y descargar pedidos sin enviarlos.</div>}
  {error&&<div className="error" role="alert">{error}</div>}
  {pending&&<section className="panel po-panel"><h2>Pedido pendiente de confirmar en el servidor</h2><p>No crees otro pedido mientras se verifica este intento. Puedes consultar la referencia o repetir exactamente la misma creación, sin duplicados.</p><div className="po-actions"><button className="secondary" disabled={busy} onClick={recover}>Comprobar pedido</button><button className="primary" disabled={busy} onClick={()=>void createExisting(pending)}>Reintentar misma creación</button></div></section>}
  {!details&&!pending&&<section className="panel po-panel">
   {copiedFrom&&<p className="po-notice" role="status">Nuevo borrador basado en {copiedFrom}. El original no cambia. Verifica los datos actuales y elige una nueva fecha de entrega.</p>}
   {copyWarnings.length>0&&<div className="po-notice"><strong>Ofertas que no se copiaron automáticamente:</strong><ul>{copyWarnings.map((line,i)=><li key={i}>{line}</li>)}</ul><p>El SKU, producto o unidad ya no coincide con el catálogo actual. Selecciona alternativas o revisa las líneas omitidas antes de continuar.</p><label className="po-confirm"><input type="checkbox" checked={copyReviewed} onChange={e=>setCopyReviewed(e.target.checked)}/>He revisado las líneas que no se copiaron.</label></div>}
   <div className="po-step"><span className={step===1?'active':''}>1. Proveedor y artículos</span><span className={step===2?'active':''}>2. Entrega y contacto</span><span>3. Revisión y envío</span></div>
   {step===1?<><div className="po-filters"><label>Proveedor<select value={supplierId||''} onChange={event=>{restoreRef.current=undefined;setSupplierId(Number(event.target.value));setCatalog([]);setChoices({});setQuery('')}}><option value="">Selecciona proveedor</option>{currentSuppliers.map(s=><option key={s.id} value={s.id}>{s.name}</option>)}</select></label><label>Buscar por SKU o producto<input value={query} onChange={event=>setQuery(event.target.value)} placeholder="Buscar artículos…" disabled={!supplierId}/></label></div>
   {supplier&&<p className="section-copy">Email del proveedor: {supplier.email||'Sin email configurado. Edítalo en Proveedores antes de continuar.'}</p>}
   {catalogError&&<div className="error" role="alert">{catalogError} <button className="secondary" onClick={()=>reloadCatalog(n=>n+1)}>Reintentar catálogo</button></div>}
   {loading&&<p role="status">Cargando catálogo…</p>}
   {supplierId>0&&!loading&&!catalogError&&<>{catalog.length===0?<p>No hay artículos activos con un SKU de este proveedor.</p>:<div className="table-wrap"><table className="po-catalog"><thead><tr><th>SKU proveedor</th><th>Producto</th><th>Unidad</th><th>Cantidad</th></tr></thead><tbody>{catalog.filter(i=>(i.name+' '+i.supplierSku).toLowerCase().includes(query.toLowerCase())).map(i=><tr key={keyOf(i)}><td><strong>{i.supplierSku}</strong></td><td>{i.name}</td><td>{i.unit}{i.kegSizeLitres&&i.unit==='keg'?' ('+i.kegSizeLitres+' L)':''}</td><td><input aria-label={'Cantidad '+i.supplierSku} type="number" min="0" max="999999" step="0.001" value={choices[keyOf(i)]?.quantity||''} onChange={e=>choose(i,e.target.value)}/></td></tr>)}</tbody></table></div>}</>}
   <p className="section-copy">Agrega las cantidades de todos los artículos que necesites del proveedor. Máximo 100 líneas.</p>
   {selected.length>0&&<div className="po-selection"><h3>Artículos agregados ({selected.length})</h3><ul>{selected.map(({item,choice})=><li key={keyOf(item)}><span><strong>{item.name}</strong> · {item.supplierSku} · {choice.quantity} {item.unit}</span><button type="button" className="secondary" aria-label={'Quitar '+item.supplierSku} onClick={()=>choose(item,'')}>Quitar</button></li>)}</ul></div>}
   <div className="po-actions"><strong>{selected.length} artículos</strong><button className="primary" disabled={!valid||copyBlocked||!supplier?.email||loading||!!catalogError||!settings||!today||!locations?.length||!!locationsError} onClick={()=>{setContact(previous=>({...previous,locationId:previous.locationId||(locations?.length===1?locations[0].id:0),deliveryDate:previous.deliveryDate||(copiedFrom?'':today||''),replyTo:settings?.defaultReplyTo||previous.replyTo||''}));setStep(2)}}>Continuar a entrega →</button></div></>:<form className="po-form" onSubmit={submit}>
    <p className="section-copy">{supplier?.name} · {selected.length} líneas</p>
    <div className="form-grid"><label>Fecha de entrega solicitada<input type="date" required min={today} value={contact.deliveryDate} onChange={e=>updateContact('deliveryDate',e.target.value)}/></label><label>Local solicitante<select required value={contact.locationId||''} onChange={e=>updateContact('locationId',Number(e.target.value))}><option value="">Selecciona un local</option>{locations?.map(l=><option key={l.id} value={l.id}>{l.name} · {l.address}</option>)}</select></label><label>Número de cliente (opcional)<input maxLength={100} value={contact.customerNumber} onChange={e=>updateContact('customerNumber',e.target.value)}/></label><label>Dirección de entrega<input readOnly value={location?.address||''} placeholder="Se completa automáticamente"/></label><label>Email del Bar Manager<input required type="email" maxLength={180} readOnly={!!settings?.defaultReplyTo} value={settings?.defaultReplyTo||contact.replyTo} onChange={e=>updateContact('replyTo',e.target.value)}/></label><label>Teléfono de contacto (opcional)<input type="tel" maxLength={60} value={contact.phone} onChange={e=>updateContact('phone',e.target.value)}/></label><label className="wide">Comentario (opcional)<textarea maxLength={1000} value={contact.comment} onChange={e=>updateContact('comment',e.target.value)}/></label></div>
    <div className="po-actions"><button type="button" className="secondary" onClick={()=>setStep(1)}>← Editar artículos</button><button className="primary" disabled={!valid||copyBlocked||busy||loading||!!catalogError||!supplier?.email||!location||!availableDelivery(contact.deliveryDate,today)}>Crear pedido y revisar</button></div>
   </form>}
  </section>}
  {details&&<section className="panel po-panel po-preview">
    <div className="po-step"><span>1. Proveedor y artículos</span><span>2. Entrega y contacto</span><span className="active">3. Revisión y envío</span></div>
    <div className="po-preview-title"><div><h2>Vista previa del pedido</h2><p>{details.order.number}</p></div><strong className={'po-status '+((isExpired||destinationChanged)?'expired':(details.deliveryStatus||details.status).toLowerCase())}>{isExpired?'Vencido · no enviado':destinationChanged?'Destino cambiado · no enviado':details.status==='DRAFT'&&!today?'Fecha sin verificar':purchaseLabel(details.status,details.deliveryStatus)}</strong></div>
    <dl className="po-email-details"><dt>Para</dt><dd>{details.order.recipient}</dd><dt>Asunto</dt><dd>{details.subject}</dd><dt>Responder a</dt><dd>{details.order.replyTo}</dd></dl>
    <div className="po-email"><div className="po-email-brand">{details.order.locationId?details.order.customerName:'BarStock'}</div><h3>Order #{details.order.number}</h3><p>{details.order.locationId?'For any questions or issues, please contact the Bar Manager:':'For shortages or product replacements, please contact the restaurant:'} <strong>{details.order.replyTo}</strong> {details.order.phone}</p><dl className="po-email-details"><dt>Customer name</dt><dd>{details.order.customerName}</dd><dt>Customer number</dt><dd>{details.order.customerNumber||'—'}</dd><dt>Requested delivery date</dt><dd>{details.order.deliveryDate}</dd><dt>Delivery address</dt><dd>{details.order.deliveryAddress}</dd><dt>Comment</dt><dd>{details.order.comment||'—'}</dd></dl>
    <h3>Order details</h3><div className="table-wrap"><table><thead><tr><th>Product code</th><th>Product name</th><th>Qty</th><th>Unit</th>{details.order.total!=null&&<><th>Unit price</th><th>Total</th></>}</tr></thead><tbody>{details.order.lines.map(l=><tr key={JSON.stringify([l.productId,l.sku])}><td>{l.sku}</td><td>{l.name}</td><td>{l.quantity}</td><td>{l.unit}</td>{details.order.total!=null&&<><td>{money(l.unitPrice)}</td><td>{money(l.total)}</td></>}</tr>)}</tbody></table></div>{details.order.total!=null&&<h3 className="po-total">Total {money(details.order.total)}</h3>}</div>
    <div className="po-actions"><span>Documentos que se adjuntarán:</span><a className="secondary" href={purchaseOrdersApi.document(details.id,'csv')}>Descargar CSV</a><a className="secondary" href={purchaseOrdersApi.document(details.id,'pdf')}>Descargar PDF</a></div>
    {details.sendErrorCode&&<div className="po-notice" role="status">{({not_configured:'Correo no configurado; no se envió.',busy:'Servicio ocupado. El pedido sigue pendiente.',invalid_request:'El servicio rechazó los datos antes de enviar.',unauthorized:'Error de autenticación interna. Consulta al administrador.',provider_rejected:'Resend rechazó la solicitud. Revisa el proveedor antes de repetir.',provider_uncertain:'Resend no confirmó el resultado. No reenvíes sin verificar.',transport_uncertain:'No se confirmó el resultado del transporte. No reenvíes sin verificar.'} as Record<string,string>)[details.sendErrorCode]||'No se pudo confirmar el envío.'}</div>}
    {details.status==='DRAFT'&&<>{destinationChanged&&<p className="po-notice" role="status">{destinationChanged} El pedido original y sus adjuntos no cambian.</p>}{destinationCheckPending&&<p className="po-notice" role="status">No se confirmó el estado actual. Actualiza el pedido antes del envío.</p>}{isExpired?<p className="po-notice" role="status">La fecha de entrega pasó. El pedido no se envió y conserva su historial. Crea un borrador nuevo con una fecha vigente.</p>:destinationChanged||destinationCheckPending?null:details.disabledReason?<p className="po-notice">{details.disabledReason}</p>:<label className="po-confirm"><input type="checkbox" checked={confirmed} onChange={e=>setConfirmed(e.target.checked)} disabled={busy||!today}/>Confirmo las cantidades{details.order.total!=null?', precios':''}, fecha, adjuntos y el envío real a {details.order.recipient}.</label>}<div className="po-actions"><button className="secondary" disabled={busy} onClick={()=>{refreshDate();refresh(details.id)}}>Actualizar estado</button>{canDuplicate&&<button className="primary" disabled={busy||!!pending||destinationCheckPending} onClick={duplicate}>{destinationChanged?'Duplicar y revisar destino':'Duplicar y cambiar fecha'}</button>}<button className="primary" disabled={busy||!canSendDraft(details.status,details.order.deliveryDate,today,confirmed,sendDisabled)} onClick={send}>Enviar pedido por email</button></div></>}
    {(details.status==='SENDING'||details.status==='UNCERTAIN')&&<p className="po-notice">El servidor pudo haber recibido este pedido. Verifica su entrega con el proveedor antes de tomar otra acción. No se reenvía automáticamente.</p>}
    {details.status!=='DRAFT'&&<div className="po-notice" role="status">
      <dl className="po-email-details"><dt>ID de correo Resend</dt><dd>{details.providerMessageId||'Sin referencia verificada'}</dd><dt>Última consulta confirmada</dt><dd>{details.deliveryCheckedAt?new Date(details.deliveryCheckedAt).toLocaleString('es-IE'):'—'}</dd></dl>
      {details.deliveryReconciledAt&&<p>Referencia verificada manualmente el {new Date(details.deliveryReconciledAt).toLocaleString('es-IE')}.</p>}
      {details.deliveryErrorCode&&<p>{lookupError(details.deliveryErrorCode)}</p>}
      {details.deliveryLookupAllowed&&<>{!details.providerMessageId&&<label>Identificador de Resend<input value={receiptInput} maxLength={36} disabled={busy} onChange={e=>setReceiptInput(e.target.value)} placeholder="UUID del correo"/><small>Busca el pedido por su referencia exacta en Resend. Se comprobarán destinatario y asunto. No se envía ningún correo.</small></label>}<button className="secondary" disabled={busy||(!details.providerMessageId&&!validReceipt(receiptInput))} onClick={lookupDelivery}>Consultar entrega en Resend</button></>}
      {!details.deliveryLookupAllowed&&<p>Consulta de entrega no disponible en este modo.</p>}
      </div>}
    {details.status!=='DRAFT'&&<button className="secondary" disabled={busy} onClick={()=>refresh(details.id)}>Actualizar estado</button>}
  </section>}
  <section className="panel po-panel"><h2>Historial de pedidos</h2>
   {historyError&&<div className="error" role="alert">{historyError} <button className="secondary" onClick={()=>reloadHistory(n=>n+1)}>Reintentar historial</button></div>}
   {history.length===0&&!historyError?<p>Aún no hay pedidos en esta página.</p>:<div className="table-wrap"><table><thead><tr><th>Pedido</th><th>Proveedor</th><th>Local</th><th>Entrega</th><th>Estado</th><th></th></tr></thead><tbody>{history.map(row=><tr key={row.id}><td>{row.number}</td><td>{row.supplierName}</td><td>{row.customerName}</td><td>{row.deliveryDate}</td><td>{expiredDraft(row.status,row.deliveryDate,today)?<strong className="po-status expired">Vencido · no enviado</strong>:row.status==='DRAFT'&&!today?'Fecha sin verificar':purchaseLabel(row.status,row.deliveryStatus)}</td><td><button className="secondary" disabled={busy||!!pending} onClick={()=>refresh(row.id)}>Ver pedido</button></td></tr>)}</tbody></table></div>}
   <div className="po-actions"><button className="secondary" disabled={page===0} onClick={()=>setPage(n=>n-1)}>Anterior</button><span>Página {page+1}</span><button className="secondary" disabled={!hasNext} onClick={()=>setPage(n=>n+1)}>Siguiente</button></div>
  </section>
 </div>
}
