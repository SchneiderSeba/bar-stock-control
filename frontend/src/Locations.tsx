import {useRef,useState,type FormEvent} from 'react'
import {locationsApi,type BarLocation} from './api'
import {Icon} from './WorkspaceChrome'

export default function Locations({locations,reload}:{locations:BarLocation[];reload:()=>Promise<void>}){
 const [editor,setEditor]=useState<BarLocation|'new'>(),[busy,setBusy]=useState(false),[error,setError]=useState('')
 const saving=useRef(false)
 async function save(event:FormEvent<HTMLFormElement>){
  event.preventDefault();if(saving.current||!editor)return
  const body=Object.fromEntries(new FormData(event.currentTarget));saving.current=true;setBusy(true);setError('')
  try{if(editor==='new')await locationsApi.create(body);else await locationsApi.update(editor.id,body);setEditor(undefined);await reload()}
  catch(e){setError(e instanceof Error?e.message:'No se pudo guardar la localización.')}
  finally{saving.current=false;setBusy(false)}
 }
 const location=editor&&editor!=='new'?editor:undefined
 function open(next:BarLocation|'new'){setError('');setEditor(next)}
 return <>
  <div className="toolbar"><p className="section-copy">Registra los locales de tu empresa. Sus nombres y direcciones se completan automáticamente en los pedidos.</p><button className="primary" onClick={()=>open('new')}>＋ Agregar local</button></div>
  {locations.length===0&&<div className="panel" style={{padding:18}}><h3>No hay locales registrados</h3><p>Agrega al menos un local antes de preparar un pedido a un proveedor.</p></div>}
  <div className="supplier-grid">{locations.map(l=><article key={l.id}><div className="supplier-avatar"><Icon name="location"/></div><h3>{l.name}</h3><dl><dt>Dirección</dt><dd>{l.address}</dd></dl><button className="ghost" onClick={()=>open(l)}>Editar local</button></article>)}</div>
  {editor&&<div className="modal-backdrop"><section className="modal" role="dialog" aria-modal="true" aria-label="Localización"><div className="modal-head"><h2>{location?'Editar local':'Agregar local'}</h2><button disabled={busy} onClick={()=>setEditor(undefined)} aria-label="Cerrar">×</button></div><form className="form-grid" onSubmit={save}>{error&&<div role="alert" className="wide error">{error}</div>}<label className="wide">Nombre del local<input name="name" required maxLength={120} defaultValue={location?.name} disabled={busy}/></label><label className="wide">Dirección<input name="address" required maxLength={250} defaultValue={location?.address} disabled={busy}/></label><div className="wide form-actions"><button type="button" className="secondary" disabled={busy} onClick={()=>setEditor(undefined)}>Cancelar</button><button className="primary" disabled={busy}>{busy?'Guardando…':'Guardar local'}</button></div></form></section></div>}
 </>
}
