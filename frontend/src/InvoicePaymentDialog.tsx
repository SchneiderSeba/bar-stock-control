import {useState,type FormEvent} from 'react'
import {inventoryRead} from './api'
import {businessToday,euro} from './businessCalendar'
import type {InvoiceHeader} from './types'

export default function InvoicePaymentDialog({invoice,onClose,onDone}:{invoice:InvoiceHeader;onClose:()=>void;onDone:()=>void}){
 const [date,setDate]=useState(businessToday),[reference,setReference]=useState(''),[confirmed,setConfirmed]=useState(false)
 const [busy,setBusy]=useState(false),[error,setError]=useState('')
 async function submit(event:FormEvent<HTMLFormElement>){
  event.preventDefault()
  if(busy||!confirmed)return
  setBusy(true);setError('')
  try{
   await inventoryRead.registerInvoicePayment(invoice.id,{paymentDate:date,expectedTotal:invoice.total,reference,confirmed})
   onDone()
  }catch(cause){setError(cause instanceof Error?cause.message:'No se pudo registrar el pago.')}
  finally{setBusy(false)}
 }
 return <div className="modal-backdrop"><section className="modal" role="dialog" aria-modal="true" aria-label="Registrar pago de factura">
  <div className="modal-head"><h2>Registrar pago</h2><button aria-label="Cerrar" disabled={busy} onClick={onClose}>×</button></div>
  <form className="form-grid" onSubmit={submit}>
   <p className="wide section-copy">{invoice.invoiceNumber} · {invoice.supplierName} · <strong>{euro.format(invoice.total)}</strong></p>
   <p className="wide">Registra la liquidación completa de una factura ya pagada. No se transferirá dinero ni se modificará el stock.</p>
   {error&&<p className="wide error" role="alert">{error}</p>}
   <label>Fecha de pago<input type="date" required max={businessToday()} value={date} disabled={busy} onChange={event=>setDate(event.target.value)}/></label>
   <label>Referencia (opcional)<input maxLength={255} value={reference} disabled={busy} onChange={event=>setReference(event.target.value)}/></label>
   <label className="wide"><span><input type="checkbox" required checked={confirmed} disabled={busy} onChange={event=>setConfirmed(event.target.checked)}/> Confirmo que el importe completo ya fue pagado.</span></label>
   <div className="wide form-actions"><button type="button" className="secondary" disabled={busy} onClick={onClose}>Cancelar</button><button className="primary" disabled={busy||!confirmed}>{busy?'Registrando…':'Confirmar pago registrado'}</button></div>
  </form>
 </section></div>
}
