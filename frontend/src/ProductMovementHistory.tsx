import {useEffect,useState} from 'react'
import {Link} from 'react-router-dom'
import {inventoryRead} from './api'
import type {StockMovement} from './types'

const movementNames={PURCHASE:'Compra',SALE:'Venta',ADJUSTMENT:'Ajuste / consumo',WASTE:'Merma'}

export default function ProductMovementHistory({id}:{id:number}){
 const [rows,setRows]=useState<StockMovement[]>([])
 const [nextCursor,setNextCursor]=useState<string|null>(null)
 const [request,setRequest]=useState<{after:string|null}>({after:null})
 const [loading,setLoading]=useState(true)
 const [error,setError]=useState('')

 useEffect(()=>{
  const controller=new AbortController()
  inventoryRead.productMovements(id,request.after,controller.signal)
   .then(page=>{
    if(controller.signal.aborted)return
    setRows(previous=>request.after===null?page.items:[...previous,...page.items])
    setNextCursor(page.nextCursor)
   })
   .catch(()=>{if(!controller.signal.aborted)setError('No se pudo cargar el historial de stock.')})
   .finally(()=>{if(!controller.signal.aborted)setLoading(false)})
  return ()=>controller.abort()
 },[id,request])

 function load(after:string|null){
  setLoading(true);setError('');setRequest({after})
 }

 return <>
  {(rows.length>0 || (!loading&&!error))&&<div className="table-wrap">
   <table><thead><tr><th>Fecha</th><th>Movimiento</th><th>Cantidad</th><th>Referencia</th><th>Motivo</th></tr></thead>
    <tbody>{rows.map(m=><tr key={m.id}>
     <td>{new Date(m.createdAt).toLocaleString('es')}</td><td>{movementNames[m.movementType]}</td>
     <td>{m.quantityChange>0?'+':''}{m.quantityChange} {m.quantityUnit??'· unidad no registrada'}</td>
     <td>{m.referenceType==='SALES_REPORT'?<Link to="/sales-reports">Reporte #{m.referenceId}</Link>:m.referenceType==='INVOICE'?<Link to="/invoices">Factura #{m.referenceId}</Link>:'—'}</td>
     <td>{m.reason||'—'}</td>
    </tr>)}
    {!rows.length&&<tr><td colSpan={5} className="empty">Sin movimientos registrados.</td></tr>}
    </tbody>
   </table>
  </div>}
  {loading&&<p role="status">Cargando movimientos…</p>}
  {error&&<p className="error" role="alert">{error} <button type="button" className="secondary" onClick={()=>load(request.after)}>Reintentar movimientos</button></p>}
  {nextCursor!==null&&!error&&<button type="button" className="secondary" disabled={loading} onClick={()=>load(nextCursor)}>Cargar más movimientos</button>}
 </>
}
