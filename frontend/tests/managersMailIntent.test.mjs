import {test} from 'node:test'
import assert from 'node:assert/strict'
import {remainingRecipients,readyToSend} from '../src/managersMailIntent.ts'
const base={reportId:21,reportRevision:3,reportState:'FINALIZED',fingerprint:'test-hash',canSend:true,
 recipients:['first@example.invalid','second@example.invalid','third@example.invalid','fourth@example.invalid'],
 deliveries:[{recipient:'first@example.invalid',status:'SENT'},{recipient:'second@example.invalid',status:'UNCERTAIN'},
 {recipient:'third@example.invalid',status:'READY'}]}
test('only untouched and known pre-provider rejections are selectable; old receipts stay immutable',()=>{
 assert.deepEqual(remainingRecipients(base),['third@example.invalid','fourth@example.invalid'])
 assert.deepEqual(remainingRecipients({...base,deliveries:[...base.deliveries,{recipient:'fourth@example.invalid',status:'SENDING'}]}),['third@example.invalid'])
})
test('real send requires explicit confirmation, exact report state, fingerprint and server enable',()=>{
 assert.equal(readyToSend(base,21,3,'FINALIZED','test-hash',true),true)
 assert.equal(readyToSend(base,21,3,'FINALIZED','test-hash',false),false)
 assert.equal(readyToSend(base,21,4,'FINALIZED','test-hash',true),false)
 assert.equal(readyToSend(base,22,3,'FINALIZED','test-hash',true),false)
 assert.equal(readyToSend(base,21,3,'FINALIZED','stale-pdf',true),false)
 assert.equal(readyToSend(base,21,3,'DRAFT','test-hash',true),false)
 assert.equal(readyToSend({...base,canSend:false},21,3,'FINALIZED','test-hash',true),false)
 assert.equal(readyToSend({...base,recipients:['first@example.invalid','second@example.invalid']},21,3,'FINALIZED','test-hash',true),false)
})
