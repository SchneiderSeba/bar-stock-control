import test from 'node:test'
import assert from 'node:assert/strict'
import {invoiceLineCents, invoiceTotalCents} from '../src/invoiceMoney.ts'
test('round persisted line before summing two half-cent values', () => {
  const line = {quantity: '0.335', unitCost:'1'}
  assert.equal(invoiceLineCents(line.quantity,line.unitCost),34n)
  assert.equal(invoiceTotalCents([line,line]),68n)
  assert.equal(invoiceLineCents('1.005','1'),101n)
  assert.equal(invoiceLineCents('0.001','0.01'),0n)
})
test('reject out of scale and overflow rather than silently round inputs', () => {
  assert.equal(invoiceLineCents('0.0001','1'),null)
  assert.equal(invoiceLineCents('1','1.001'),null)
  assert.equal(invoiceLineCents('999999999.999','9999999999.99'),null)
  assert.equal(invoiceTotalCents([{quantity:'999999999','unitCost':'1000'},{quantity:'999999999','unitCost':'1000'}]),null)
})
