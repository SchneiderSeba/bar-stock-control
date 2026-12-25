import {test} from 'node:test'
import assert from 'node:assert/strict'
import {readStockAdjustment,stockAdjustmentKey} from '../src/stockAdjustment.ts'
test('pending intent is scoped to account and workspace and rejects malformed data',()=>{
 const data=new Map(),storage={getItem:k=>data.get(k)??null}
 const intent={productId:1,productName:'Test',unit:'bottle',requestId:'024fe765-5008-4d4a-aae5-b711ce67af62',quantity:-2,reason:'Rotura',expectedActor:'owner@example.test'}
 const key=stockAdjustmentKey(1,false)
 data.set(key,JSON.stringify(intent))
 assert.deepEqual(readStockAdjustment(storage,key,intent.expectedActor),intent)
 assert.equal(readStockAdjustment(storage,stockAdjustmentKey(2,false),'other@example.test'),undefined)
 assert.equal(readStockAdjustment(storage,stockAdjustmentKey(1,true),intent.expectedActor),undefined)
 assert.throws(()=>readStockAdjustment(storage,key,'other@example.test'))
 data.set(key,JSON.stringify({...intent,quantity:2}))
 assert.throws(()=>readStockAdjustment(storage,key,intent.expectedActor))
})
