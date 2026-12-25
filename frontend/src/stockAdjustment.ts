export type StockAdjustmentIntent = {
 productId:number; productName:string; unit:string;
 requestId:string; quantity:number; reason:string; expectedActor:string
}
export function stockAdjustmentKey(ownerId:number,demo:boolean){
 return 'barstock-stock-adjustment:' + (demo?'demo':'live') + ':' + ownerId
}
export function readStockAdjustment(storage:Pick<Storage,'getItem'>, key:string, actor:string):StockAdjustmentIntent|undefined{
 const raw=storage.getItem(key)
 if(raw===null)return
 const value:unknown=JSON.parse(raw)
 if(!value || typeof value!=='object')throw new Error('No se pudo leer el ajuste pendiente')
 const v=value as StockAdjustmentIntent
 if(!Number.isSafeInteger(v.productId)||v.productId<=0||typeof v.productName!=='string'||typeof v.unit!=='string'||
   typeof v.requestId!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v.requestId)||
   typeof v.quantity!=='number'||!Number.isFinite(v.quantity)||v.quantity>=0||
   typeof v.reason!=='string'||!v.reason.trim()||v.reason.length>255||v.expectedActor!==actor)
   throw new Error('No se pudo leer el ajuste pendiente')
 return v
}
