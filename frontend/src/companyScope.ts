import type {User} from './types'
const key='barstock-support-company'
let identity:Pick<User,'id'|'multiTenant'>|undefined
export function bindIdentity(user:User){identity={id:user.id,multiTenant:user.multiTenant};return user}
export function clearIdentity(){identity=undefined}
type Support={id:number;name:string;reason:string}
function read():Support|null{
 try{const x=JSON.parse(sessionStorage.getItem(key)||'null');return x&&Number.isSafeInteger(x.id)&&x.id>0&&typeof x.name==='string'&&typeof x.reason==='string'&&x.reason.length>=5?x:null}catch{return null}
}
// Frozen per document: stale requests cannot move into a newly selected company.
export const support=read()
export function enterSupport(company:{id:number;name:string},reason:string){
 sessionStorage.setItem(key,JSON.stringify({...company,reason:reason.trim()}))
 sessionStorage.removeItem('barstock-test-workspace')
 window.location.assign('/')
}
export function leaveSupport(){
 sessionStorage.removeItem(key)
 sessionStorage.removeItem('barstock-test-workspace')
 window.location.assign('/')
}
export function supportHeaders(headers:Headers,path:string){
 if(identity?.multiTenant&&!path.startsWith('/auth/'))headers.set('X-BarStock-Actor',String(identity.id))
 if(support&&!path.startsWith('/auth/')&&!path.startsWith('/master/')){
  headers.set('X-BarStock-Company',String(support.id))
  headers.set('X-BarStock-Support-Reason',support.reason)
 }
}
export function supportAsset(path:string){
 const actor=identity?.multiTenant?path+(path.includes('?')?'&':'?')+'barstockActor='+identity.id:path
 return support?actor+(actor.includes('?')?'&':'?')+'barstockCompany='+support.id:actor
}
export function clearSupport(){sessionStorage.removeItem(key)}
window.addEventListener('pageshow',e=>{if(e.persisted&&JSON.stringify(read())!==JSON.stringify(support))window.location.reload()})
