import {useCallback,useEffect,useRef,useState} from 'react'

import {failedRead,loadingRead,visibleRead,type ReadState} from './scopedReadState'

/** A read keeps only a confirmed snapshot for this exact scope; old responses cannot replace it. */
export function useScopedRead<T>(key:string,fetchData:()=>Promise<T>){
 const [state,setState]=useState<ReadState<T>>({key,status:'loading'})
 const generation=useRef(0)
 const reload=useCallback(async()=>{
  const read=++generation.current
  setState(previous=>loadingRead(previous,key))
  try{
   const data=await fetchData()
   if(read===generation.current)setState({key,status:'ready',data})
  }catch(error){
   if(read===generation.current){
    const message=error instanceof Error?error.message:'No se pudieron cargar los datos'
    setState(previous=>failedRead(previous,key,message))
    throw error
   }
  }
 },[key,fetchData])
 useEffect(()=>{
  void reload().catch(()=>{})
  return ()=>{++generation.current}
 },[reload])
 // Render the new range as pending immediately, before its effect starts.
 const visible=visibleRead(state,key)
 return {...visible,reload,retry:()=>void reload().catch(()=>{})}
}
