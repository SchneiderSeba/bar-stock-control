import {Fragment,memo,useEffect,useRef,useState} from 'react'
import {createPortal} from 'react-dom'
import {documentDate,documentFilename,documentPages,documentPeriod,rosterDocument,type RosterSheetDocument} from './rosterSheetDocument'
import type {RosterPerson} from './weeklyRoster'
import './roster-sheet-print.css'

function PrintDocument({doc}:{doc:RosterSheetDocument}){
  // Allocate generous row space and repeat names and column headers on each A3 page.
  const pages=documentPages(doc,30,(person,continued)=>Math.max(1,Math.ceil((person.name.length+(continued?8:0)+(person.inactive?12:0))/28)))
  return createPortal(<article className="roster-print-document" aria-hidden="true">
    {pages.map((rows,index)=><section className="roster-print-page" key={index}>
      <header><h1>BARSTOCK | Horarios planificados</h1><p>{documentPeriod(doc.days)} · Europe/Dublin · +1 = salida al día siguiente</p><p>{doc.filter?'Filtro: '+doc.filter:'Todos los empleados visibles'}</p></header>
      <table><colgroup><col className="roster-print-name"/>{doc.days.map(day=><Fragment key={day}><col/><col/></Fragment>)}</colgroup>
        <thead><tr><th rowSpan={2}>Empleado</th>{doc.days.map(day=><th key={day} colSpan={2}>{documentDate(day)}</th>)}</tr>
          <tr>{doc.days.map(day=><Fragment key={day}><th>Inicio</th><th>Fin</th></Fragment>)}</tr></thead>
        <tbody>
          {rows.map((row,rowIndex)=><tr key={rowIndex} style={{height:6*row.weight+'mm'}}>
            <th scope="row">{row.showName?row.person.name+(row.person.inactive?' (inactivo)':'')+(row.continued?' (cont.)':''):''}</th>
            {row.cells.map((cell,d)=><Fragment key={d}><td className={cell.start?'roster-print-filled':''}>{cell.start}</td><td className={cell.end?'roster-print-filled':''}>{cell.end}</td></Fragment>)}
          </tr>)}
          {!rows.length&&<tr><td colSpan={29}>No hay empleados para este filtro.</td></tr>}
        </tbody>
      </table>
      <footer><span>Horario planificado · No representa fichajes ni horas reales.</span><span>Página {index+1} de {pages.length}</span></footer>
    </section>)}
  </article>,document.body)
}

function RosterSheetExport({days,rows,filter,ready}:{days:string[];rows:RosterPerson[];filter:string;ready:boolean}){
  const [busy,setBusy]=useState(false),[error,setError]=useState('')
  const running=useRef(false),mounted=useRef(true)
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false}},[])
  const canExport=ready&&days.length===14
  const doc=canExport?rosterDocument(days,rows,filter):null
  async function download(){
    if(!doc||running.current)return
    running.current=true;setBusy(true);setError('')
    try{
      const {rosterPdf}=await import('./rosterSheetPdf')
      const bytes=await rosterPdf(doc)
      if(!mounted.current)return
      const url=URL.createObjectURL(new Blob([new Uint8Array(bytes).buffer],{type:'application/pdf'}))
      const link=document.createElement('a');link.href=url;link.download=documentFilename(doc.days);document.body.append(link);link.click();link.remove()
      setTimeout(()=>URL.revokeObjectURL(url),2000)
    }catch{if(mounted.current)setError('No se pudo generar el PDF. Intenta nuevamente.')}
    finally{running.current=false;if(mounted.current)setBusy(false)}
  }
  return <div className="roster-sheet-export">
    <div className="roster-sheet-export-actions">
      <button type="button" className="secondary" disabled={!canExport||busy} onClick={()=>{if(doc)window.print()}}>Imprimir</button>
      <button type="button" className="secondary" disabled={!canExport||busy} onClick={()=>void download()}>{busy?'Generando PDF…':'Exportar PDF'}</button>
    </div>
    {!canExport&&<small role="status">Guarda o cancela los cambios y espera la actualización para imprimir o exportar.</small>}
    {error&&<small className="error" role="alert">{error}</small>}
    {doc&&<PrintDocument doc={doc}/>}
  </div>
}

export default memo(RosterSheetExport)
