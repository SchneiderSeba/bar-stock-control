import {useEffect,useState} from 'react'

type State<T> = {status:'loading'} | {status:'success';data:T} | {status:'error'}
type ResourceState<T> = {key:string;attempt:number;state:State<T>}

export function useDashboardResource<T>(key:string,load:()=>Promise<T>){
 const [attempt,setAttempt]=useState(0)
 const [result,setResult]=useState<ResourceState<T>>()
 useEffect(()=>{
   let active=true
   Promise.resolve().then(load).then(data=>{
     if(active)setResult({key,attempt,state:{status:'success',data}})
   }).catch(()=>{
     if(active)setResult({key,attempt,state:{status:'error'}})
   })
   return()=>{active=false}
 },[key,load,attempt])
 // Never display an earlier range or attempt while the new effect is pending.
 const state:State<T>=result?.key===key&&result.attempt===attempt ? result.state : {status:'loading'}
 return {
   status:state.status,
   data:state.status==='success'?state.data:undefined,
   retry:()=>setAttempt(value=>value+1),
 }
}
