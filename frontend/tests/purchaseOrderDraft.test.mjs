import {test} from 'node:test'
import assert from 'node:assert/strict'
import {availableDelivery,canSendDraft,canDuplicateDraft,expiredDraft,restoreDraftLines,offerKey} from '../src/purchaseOrderDraft.ts'
const draft={status:'DRAFT',deliveryDate:'2026-12-29'}
test('today becomes expired at server Dublin midnight; unknown date blocks creation/send',()=>{
 assert.equal(expiredDraft(draft.status,draft.deliveryDate,'2026-12-29'),false)
 assert.equal(canSendDraft(draft.status,draft.deliveryDate,'2026-12-29',true,false),true)
 assert.equal(expiredDraft(draft.status,draft.deliveryDate,'2026-12-30'),true)
 assert.equal(canSendDraft(draft.status,draft.deliveryDate,'2026-12-30',true,false),false)
 assert.equal(availableDelivery('2026-12-30',undefined),false)
 assert.equal(canSendDraft('DRAFT','2026-12-30',undefined,true,false),false)
 assert.equal(canSendDraft('DRAFT','2026-12-30','2026-12-30',false,false),false)
 assert.equal(canSendDraft('DRAFT','2026-12-30','2026-12-30',true,true),false)
})
test('historical sent, uncertain and pending sends are never labeled expired or resent',()=>{
 for(const status of ['SENT','SENDING','UNCERTAIN']){
  assert.equal(expiredDraft(status,'2026-12-29','2026-12-30'),false)
  assert.equal(canSendDraft(status,'2026-12-30','2026-12-30',true,false),false)
 }
})
test('copy only exact current SKU/product and physical unit; no silent substitution or capacity change',()=>{
 const catalog=[{productId:1,supplierSku:'A',unit:'keg',kegSizeLitres:50},{productId:2,supplierSku:'B',unit:'bottle'},{productId:7,supplierSku:'C',unit:'bottle'},{productId:4,supplierSku:'D',unit:'bottle'}]
 const lines=[{productId:1,sku:'A',unit:'keg (30 L)',quantity:2},{productId:2,sku:'B',unit:'bottle',quantity:3},{productId:3,sku:'C',unit:'bottle',quantity:1},{productId:4,sku:'D',unit:'bottle',quantity:1.5}]
 const result=restoreDraftLines(lines,catalog)
 assert.deepEqual(result.choices,{[offerKey(2,'B')]:{quantity:'3'}})
 assert.deepEqual(result.unresolved,[lines[0],lines[2],lines[3]])
 assert.equal(lines[0].quantity,2)
})

test('a current-date stale destination can only be duplicated from DRAFT and requires confirmed business date',()=>{
 assert.equal(canDuplicateDraft('DRAFT','2026-12-30','2026-12-30',true),true)
 assert.equal(canDuplicateDraft('DRAFT','2026-12-30','2026-12-30',false),false)
 assert.equal(canDuplicateDraft('DRAFT','2026-12-29','2026-12-30',false),true)
 assert.equal(canDuplicateDraft('DRAFT','2026-12-30',undefined,true),false)
 assert.equal(canSendDraft('DRAFT','2026-12-30','2026-12-30',true,true),false)
 for(const status of ['SENT','SENDING','UNCERTAIN'])assert.equal(canDuplicateDraft(status,'2026-12-29','2026-12-30',true),false)
})
