import type {PurchaseLine,PurchaseStatus} from './api'
import type {InvoiceProductOption} from './types'

export const offerKey=(productId:number,sku:string)=>JSON.stringify([productId,sku])
export const offerUnit=(offer:InvoiceProductOption)=>offer.unit.toLowerCase()==='keg'?offer.unit+' ('+offer.kegSizeLitres+' L)':offer.unit
export type Choice={quantity:string}
const discrete=new Set(['keg','bottle','unit','each','can','pack','box'])
export function validOrderQuantity(quantity:string,unit:string){
 return /^\d{1,6}(?:\.\d{1,3})?$/.test(quantity)&&Number(quantity)>0&&(!discrete.has(unit.toLowerCase())||Number.isInteger(Number(quantity)))
}
export function expiredDraft(status:PurchaseStatus,deliveryDate:string,today:string|undefined){
 return status==='DRAFT'&&today!==undefined&&deliveryDate<today
}
export function canDuplicateDraft(status:PurchaseStatus,deliveryDate:string,today:string|undefined,destinationChanged:boolean){
 return !!today&&status==='DRAFT'&&(destinationChanged||expiredDraft(status,deliveryDate,today))
}
export function availableDelivery(date:string,today:string|undefined){return !!today&&/^\d{4}-\d{2}-\d{2}$/.test(date)&&date>=today}
export function canSendDraft(status:PurchaseStatus,deliveryDate:string,today:string|undefined,confirmed:boolean,disabled:boolean){
 return status==='DRAFT'&&availableDelivery(deliveryDate,today)&&confirmed&&!disabled
}
// Match the exact current supplier offer and physical unit; do not silently substitute
// products or reuse quantities if a SKU disappears or a keg's capacity changes.
export function restoreDraftLines(lines:PurchaseLine[],catalog:InvoiceProductOption[]){
 const choices:Record<string,Choice>={};const unresolved:PurchaseLine[]=[]
 for(const line of lines){
  const item=catalog.find(i=>i.productId===line.productId&&i.supplierSku===line.sku)
  const quantity=String(line.quantity),key=offerKey(line.productId,line.sku)
  if(!item||offerUnit(item).toLowerCase()!==line.unit.toLowerCase()||!validOrderQuantity(quantity,item.unit)||choices[key]){unresolved.push(line);continue}
  choices[key]={quantity}
 }
 return {choices,unresolved}
}
