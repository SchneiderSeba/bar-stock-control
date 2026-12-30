import {useEffect,useRef,useState} from 'react'
import {purchaseOrdersApi} from './api'

// The display never calculates Dublin's date from the client's timezone. Revalidate on
// focus/visibility, near the server's actual rollover, and periodically while visible.
export function usePurchaseBusinessDate(){
 const [today,setToday]=useState<string>(),[error,setError]=useState(''),[revision,setRevision]=useState(0)
 const expiry=useRef(0)
 useEffect(()=>{
  let disposed=false,controller:AbortController|undefined,timer:ReturnType<typeof setTimeout>|undefined
  const clear=()=>{if(timer!==undefined)clearTimeout(timer);controller?.abort()}
  const load=()=>{
   clear();controller=new AbortController();const signal=controller.signal,start=performance.now()
   if(performance.now()>=expiry.current)setToday(undefined)
   purchaseOrdersApi.businessDate(signal).then(result=>{
    if(disposed||signal.aborted)return
    const remaining=Math.max(0,result.millisecondsUntilNextDay-(performance.now()-start))
    if(!/^\d{4}-\d{2}-\d{2}$/.test(result.today)||!Number.isFinite(remaining))throw Error('Fecha operativa no válida.')
    expiry.current=performance.now()+Math.min(remaining,60_000)
    setError('');setToday(remaining>0?result.today:undefined)
    timer=setTimeout(load,Math.max(100,Math.min(remaining,60_000)))
   }).catch(()=>{if(!disposed&&!signal.aborted){expiry.current=0;setToday(undefined);setError('No se pudo verificar la fecha operativa de Dublín.');timer=setTimeout(load,15_000)}})
  }
  const visible=()=>{if(document.visibilityState==='visible'){setToday(undefined);load()}}
  const focus=()=>{setToday(undefined);load()}
  const resume=()=>{setToday(undefined);load()}
  load();window.addEventListener('focus',focus);window.addEventListener('pageshow',resume);document.addEventListener('visibilitychange',visible)
  return()=>{disposed=true;clear();window.removeEventListener('focus',focus);window.removeEventListener('pageshow',resume);document.removeEventListener('visibilitychange',visible)}
 },[revision])
 return {today,error,refresh:()=>{setToday(undefined);setRevision(n=>n+1)}}
}
