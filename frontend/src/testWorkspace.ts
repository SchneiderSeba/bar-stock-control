import {supportAsset} from './companyScope'
const key='barstock-test-workspace'
const value='demo'
const stored=()=>{
 try{return sessionStorage.getItem(key)===value}catch{return false}
}
// Freeze routing for this document, including callbacks already in flight.
const testWorkspace=stored()
export const isTestWorkspace=()=>testWorkspace

export function switchWorkspace(test:boolean){
 if(test){
  sessionStorage.setItem(key,value)
  if(!stored())throw new Error('El navegador no pudo activar el área de prueba.')
 }else sessionStorage.removeItem(key)
 // Reload instead of reusing forms, record IDs or requests from the other workspace.
 window.location.assign(test?'/':'/test-data')
}

export function resetTestWorkspace(){
 if(!testWorkspace)return
 sessionStorage.removeItem(key)
 window.location.replace('/')
}

export function workspaceAsset(path:string){
 path=supportAsset(path)
 if(!testWorkspace)return path
 return path+(path.includes('?')?'&':'?')+'barstockDemo=1'
}

window.addEventListener('pageshow',event=>{
 if(event.persisted&&stored()!==testWorkspace)window.location.reload()
})
