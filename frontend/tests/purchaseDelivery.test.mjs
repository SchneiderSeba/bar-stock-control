import {test} from 'node:test'
import assert from 'node:assert/strict'
import {purchaseLabel,lookupError,validReceipt} from '../src/purchaseDelivery.ts'
test('acceptance and delivery are distinct, uncertain dispatch never appears delivered',()=>{
 assert.match(purchaseLabel('SENT','ACCEPTED'),/sin verificar/)
 assert.match(purchaseLabel('SENT','DELIVERED'),/Entregado/)
 assert.equal(purchaseLabel('SENT','BOUNCED'),'Rebotado')
 assert.match(purchaseLabel('UNCERTAIN','DELIVERED'),/no reenviar/)
 assert.match(purchaseLabel('SENT'),/sin verificar/)
 assert.match(purchaseLabel('SENT','ACTIVITY'),/sin verificar/)
})
test('receipt validation and failed lookups are conservative',()=>{
 assert.ok(validReceipt('12345678-0000-4000-8000-000000000001'))
 assert.equal(validReceipt('../send'),false)
 assert.match(lookupError('lookup_unavailable'),/último resultado/)
})
