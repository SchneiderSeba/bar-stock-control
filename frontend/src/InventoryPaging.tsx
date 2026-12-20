import {useEffect,useState} from 'react'
import {inventoryRead} from './api'
import type {ListPage} from './types'

function useListPage<T>(read:(page:number,filter:string,signal:AbortSignal)=>Promise<ListPage<T>>,search=''){
 const [page,setPage]=useState(0),[filter,setFilter]=useState(search),[revision,setRevision]=useState(0)
 const [result,setResult]=useState<ListPage<T>>(),[error,setError]=useState(''),[loading,setLoading]=useState(true)
 useEffect(()=>{
  if(search===filter)return
  const timer=window.setTimeout(()=>{setPage(0);setFilter(search)},220)
  return ()=>window.clearTimeout(timer)
 },[search,filter])
 useEffect(()=>{
  const request=new AbortController()
  setLoading(true);setError('');setResult(undefined)
  read(page,filter,request.signal).then(result=>{
   if(request.signal.aborted)return
   if(page>0&&!result.items.length)setPage(page-1)
   else setResult(result)
  }).catch((cause:unknown)=>{
   if(!request.signal.aborted)setError(cause instanceof Error?cause.message:'No se pudo cargar la lista.')
  }).finally(()=>{if(!request.signal.aborted)setLoading(false)})
  return ()=>request.abort()
 },[read,page,filter,revision])
 return {page,setPage,result,error,loading,refresh:()=>setRevision(value=>value+1)}
}

const readInvoices=(page:number,_filter:string,signal:AbortSignal)=>inventoryRead.invoicePage(page,signal)
export const useProductPage=(search?:string)=>useListPage(inventoryRead.productPage,search)
export const useInvoicePage=()=>useListPage(readInvoices)

export function PageButtons({page,hasNext,loading,onPage}:{page:number;hasNext:boolean;loading:boolean;onPage:(next:number)=>void}){
 return <nav className="form-actions" aria-label="Paginación">
  <button className="secondary" disabled={loading||page===0} onClick={()=>onPage(page-1)}>Anterior</button>
  <span aria-live="polite">Página {page+1}</span>
  <button className="secondary" disabled={loading||!hasNext} onClick={()=>onPage(page+1)}>Siguiente</button>
 </nav>
}
