import {support} from './companyScope'
import ProductLink from './ProductLink'
import {useRef,useState,type FormEvent,type ReactNode} from 'react'
import {ApiError,api,productImage} from './api'
import {NavLink} from 'react-router-dom'
import type {ProductSummary,User} from './types'
import {stockUnit,pricedQuantity} from './inventory'
import {PageButtons,useProductPage} from './InventoryPaging'
import {isTestWorkspace} from './testWorkspace'
import {readStockAdjustment,stockAdjustmentKey,type StockAdjustmentIntent} from './stockAdjustment'
const euro=new Intl.NumberFormat('en-IE',{style:'currency',currency:'EUR'})
function Modal({title,children,onClose}:{title:ReactNode;children:ReactNode;onClose:()=>void}){return <div className="modal-backdrop"><div className="modal" role="dialog" aria-modal="true" aria-label={typeof title==='string'?title:'Ajustar stock'}><div className="modal-head"><h2>{title}</h2><button aria-label="Cerrar" onClick={onClose}>×</button></div>{children}</div></div>}
export default function Stock({reload,user}:{reload:()=>Promise<void>;user:User}){
 const key=stockAdjustmentKey(user.id,isTestWorkspace())+(user.multiTenant?":company:"+(support?.id??user.companyId):"")
 const [initial]=useState(()=>{try{return {pending:readStockAdjustment(sessionStorage,key,user.email),error:''}}catch{return {pending:undefined,error:'No se pudo recuperar el estado de ajustes. Comprueba el almacenamiento de esta pestaña antes de registrar una salida.'}}})
 const [pending,setPending]=useState(initial.pending), [pendingOpen,setPendingOpen]=useState(!!initial.pending)
 const [storageError,setStorageError]=useState(initial.error),[notice,setNotice]=useState('')
 function remember(intent:StockAdjustmentIntent){
  sessionStorage.setItem(key,JSON.stringify(intent))
  setPending(intent)
  setPendingOpen(true)
 }
 function clear(intent:StockAdjustmentIntent){
  const current=readStockAdjustment(sessionStorage,key,user.email)
  if(current?.requestId===intent.requestId)sessionStorage.removeItem(key)
  setPending(undefined)
  setPendingOpen(false)
 }
 const complete=async(intent:StockAdjustmentIntent)=>{
  clear(intent)
  setAdjust(undefined)
  list.refresh()
  await reload()
 }

 const [query,setQuery]=useState(''),[adjust,setAdjust]=useState<ProductSummary>()
 const list=useProductPage(query), filtered=list.result?.items??[]
 return <>{notice&&<div className="error" role="alert">{notice}</div>}{storageError&&<div className="error" role="alert">{storageError}</div>}
 {pending&&<div className="error" role="status">Ajuste pendiente de confirmar: {pending.productName} · {pending.quantity} {pending.unit}. <button className="secondary" onClick={()=>setPendingOpen(true)}>Continuar ajuste</button></div>}
 <div className="toolbar"><div className="search">⌕<input aria-label="Buscar productos" placeholder="Buscar por nombre, SKU o proveedor" value={query} onChange={e=>setQuery(e.target.value)}/></div><NavLink className="primary" to="/invoices">＋ Cargar factura</NavLink></div><div className="table-wrap"><table><thead><tr><th>Producto</th><th>Categoría</th><th>Stock</th><th>Costo</th><th>Precio</th><th>Margen</th><th>Estado</th><th>Acciones</th></tr></thead><tbody>{list.error&&<tr><td className="error" colSpan={8} role="alert">{list.error} <button className="secondary" onClick={list.refresh}>Reintentar</button></td></tr>}{list.loading&&<tr><td colSpan={8} role="status">Cargando stock…</td></tr>}{filtered.map(p=>{const margin=p.sellingPrice?(p.sellingPrice-p.costPrice)/p.sellingPrice*100:0;const low=p.stock<=p.minimumStock;return <tr key={p.id}><td><div className="product-cell">{p.imageVersion?<img className="product-photo" src={productImage(p)} alt={p.name} loading="lazy"/>:<span className="product-photo placeholder">{p.name.slice(0,1)}</span>}<div><strong><ProductLink id={p.id} name={p.name}/></strong><small>{p.sku}</small></div></div></td><td>{p.category}</td><td><b>{p.stock}</b> {stockUnit(p)}{p.unit==='keg'&&<small>{pricedQuantity(p).toFixed(2)} kegs de {p.kegSizeLitres} L</small>}</td><td>{euro.format(p.costPrice)}{p.unit==='keg'&&<small>por keg de {p.kegSizeLitres} L</small>}</td><td>{euro.format(p.sellingPrice)}{p.unit==='keg'&&<small>por keg de {p.kegSizeLitres} L</small>}</td><td className="profit">{margin.toFixed(0)}%</td><td><span className={`status ${low?'low':'good'}`}>{low?'Stock bajo':'Disponible'}</span></td><td><div className="row-actions"><button className="ghost" disabled={!!pending||!!storageError} onClick={()=>{setNotice('');setAdjust(p)}}>Ajustar</button></div></td></tr>})}{!filtered.length&&!list.loading&&!list.error&&<tr><td className="empty" colSpan={8}>No se encontraron productos.</td></tr>}</tbody></table></div><PageButtons page={list.page} loading={list.loading} hasNext={list.result?.hasNext??false} onPage={list.setPage}/>{(adjust||pendingOpen&&pending)&&<AdjustForm
 product={adjust} pending={pending} actor={user.email}
 onRemember={remember} onRejected={(intent,message)=>{clear(intent);setNotice(message);setAdjust(undefined);list.refresh()}}
 onStorageError={()=>setStorageError('No se pudo guardar o recuperar el ajuste en esta pestaña. Recarga antes de continuar.')}
 onClose={()=>{setAdjust(undefined);setPendingOpen(false)}} onDone={complete}/>}</>
}
function AdjustForm({product,pending,actor,onRemember,onRejected,onStorageError,onClose,onDone}:{
 product?:ProductSummary;pending?:StockAdjustmentIntent;actor:string
 onRemember:(intent:StockAdjustmentIntent)=>void;onRejected:(intent:StockAdjustmentIntent,message:string)=>void
 onStorageError:()=>void;onClose:()=>void;onDone:(intent:StockAdjustmentIntent)=>Promise<void>
}){
 const [error,setError]=useState(''),[busy,setBusy]=useState(false)
 const writing=useRef(false)
 async function submit(e:FormEvent<HTMLFormElement>){
  e.preventDefault()
  if(writing.current)return
  let intent=pending
  if(!intent&&product){
   const f=new FormData(e.currentTarget)
   const quantity=Number(f.get('quantity')),reason=String(f.get('reason')??'').trim()
   if(!Number.isFinite(quantity)||quantity>=0||!reason||reason.length>255){setError('Ingresa una salida negativa y un motivo de hasta 255 caracteres.');return}
   try{
    intent={productId:product.id,productName:product.name,unit:stockUnit(product),
      requestId:crypto.randomUUID(),quantity,reason,expectedActor:actor}
    onRemember(intent)
   }catch{onStorageError();setError('No se pudo guardar una referencia segura; no se envió ningún ajuste.');return}
  }
  if(!intent)return
  writing.current=true;setBusy(true);setError('')
  try{
   const {requestId,quantity,reason,expectedActor}=intent
   const response=await api.adjustStock(intent.productId,{requestId,quantity,reason,expectedActor})
   if(response.requestId!==requestId||!Number.isSafeInteger(response.movementId))throw new Error('Respuesta sin confirmación del ajuste')
   await onDone(intent)
  }catch(e){
   // A business rejection from the idempotent route means no movement exists.
   // For timeouts, old backend, session changes and uncertain responses keep the exact intent.
   if(e instanceof ApiError&&e.status===422){
    try{onRejected(intent,e.message)}catch{onStorageError()}
   }else setError((e instanceof Error?e.message:'Error')+'. El resultado no está confirmado. Reintenta el mismo ajuste, sin crear otro.')
  }finally{writing.current=false;setBusy(false)}
 }
 const unit=pending?.unit??(product?stockUnit(product):'')
 const name=pending?.productName??product?.name
 return <Modal title={<>Ajustar {name}</>} onClose={()=>{if(!busy)onClose()}}><form onSubmit={submit} className="form-grid">
 {error&&<div className="wide error" role="alert">{error}</div>}
 {pending?<p className="wide form-note">Salida pendiente de confirmar. Se reenviará exactamente la misma referencia; no se descontará otra vez.</p>:
  <p className="wide form-note">Stock actual: {product?.stock} {unit} · SKU {product?.sku}</p>}
 <label>Salida / consumo ({unit}){pending?<input name="quantity" value={pending.quantity} readOnly/>:<input name="quantity" type="number" step="0.001" max="-0.001" required disabled={busy}/>}</label>
 <label>Motivo{pending?<input name="reason" value={pending.reason} readOnly/>:<input name="reason" required maxLength={255} disabled={busy}/>}</label>
 <div className="wide form-actions"><button type="button" className="secondary" disabled={busy} onClick={onClose}>{pending?'Cerrar':'Cancelar'}</button>
 <button className="primary" disabled={busy}>{busy?'Guardando…':pending?'Reintentar ajuste':'Guardar'}</button></div></form></Modal>
}
