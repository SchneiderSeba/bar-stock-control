import {useEffect,useRef,useState} from 'react'
import {testDataApi} from './api'
import {isTestWorkspace,switchWorkspace} from './testWorkspace'

export default function TestData({onChange}:{onChange:()=>void}){
 const sandbox=isTestWorkspace()
 const [generated,setGenerated]=useState<boolean>()
 const [error,setError]=useState('')
 const [notice,setNotice]=useState('')
 const [busy,setBusy]=useState(false)
 const dialog=useRef<HTMLDialogElement>(null)
 useEffect(()=>{
  let active=true
  testDataApi.status().then(result=>{if(active)setGenerated(result.generated)}).catch(e=>{if(active)setError(e.message)})
  return ()=>{active=false}
 },[])
 const change=async(clear:boolean)=>{
  setBusy(true);setError('');setNotice('')
  try{
   const result=await (clear?testDataApi.clear():testDataApi.generate())
   setGenerated(result.generated)
   setNotice(clear?'Área de prueba vaciada. Tus datos reales no se modificaron.':'Datos generados. Entrá al área de prueba para explorarlos.')
   onChange()
  }catch(e){setError(e instanceof Error?e.message:'No se pudo completar la operación.')}
  finally{setBusy(false)}
 }
 const toggle=()=>{
  try{switchWorkspace(!sandbox)}catch(e){setError(e instanceof Error?e.message:'No se pudo cambiar de área.')}
 }
 return <div className="test-data">
  <section className="card">
   <div className="card-head"><h2>Datos de prueba</h2><span>{sandbox?'Área de prueba':'Área habitual'}</span></div>
   <p>Generá un ejemplo completo de BarStock para probar los módulos sin mezclarlo con tus registros reales. Solo los administradores pueden usar esta área.</p>
   <ul className="test-data-coverage">
    <li><strong>Bar Management:</strong> productos, stock y movimientos, proveedores, facturas, recetas y reportes de ventas.</li>
    <li><strong>General Management:</strong> empleados, turnos, objetivos de horas y reparto de propinas.</li>
    <li><strong>Usuarios:</strong> una cuenta ficticia sin acceso. Ambos dashboards se calculan con los ejemplos.</li>
   </ul>
   {error&&<p className="error" role="alert">{error}</p>}
   {notice&&<p role="status">{notice}</p>}
   <p className="section-copy">{generated===undefined?'Consultando estado…':generated?'Juego de datos generado.':'No se generó un juego de datos.'}</p>
   <div className="test-data-actions">
    <button className="primary" type="button" disabled={busy||generated!==false} onClick={()=>change(false)}>{busy?'Procesando…':'Generar datos de prueba'}</button>
    <button className="secondary" type="button" disabled={busy||(!sandbox&&!generated)} onClick={toggle}>{sandbox?'Volver a datos reales':'Entrar al área de prueba'}</button>
    <button className="secondary test-delete" type="button" disabled={busy||generated===undefined} onClick={()=>dialog.current?.showModal()}>Borrar todos los datos de prueba</button>
   </div>
  </section>
  <dialog className="card test-data-dialog" aria-labelledby="test-clear-title" ref={dialog}>
   <h2 id="test-clear-title">¿Borrar todos los datos de prueba?</h2>
   <p>Se borrarán los ejemplos y cualquier cambio que hayas hecho dentro del área de prueba. Los datos reales no se tocan.</p>
   <div className="test-data-actions">
    <button className="secondary" autoFocus onClick={()=>dialog.current?.close()}>Cancelar</button>
    <button className="secondary test-delete" onClick={()=>{dialog.current?.close();void change(true)}}>Sí, borrar datos de prueba</button>
   </div>
  </dialog>
 </div>
}
