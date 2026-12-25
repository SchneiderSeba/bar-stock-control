export type ReadState<T> = {
 key:string
 status:'loading'|'ready'|'error'
 data?:T
 error?:string
}

/** Never display a snapshot assigned to a different range. */
export function visibleRead<T>(state:ReadState<T>, key:string):ReadState<T>{
 return state.key===key?state:{key,status:'loading'}
}

export function loadingRead<T>(state:ReadState<T>, key:string):ReadState<T>{
 return {key,status:'loading',data:visibleRead(state,key).data}
}

export function failedRead<T>(state:ReadState<T>, key:string,error:string):ReadState<T>{
 return {key,status:'error',error,data:visibleRead(state,key).data}
}
