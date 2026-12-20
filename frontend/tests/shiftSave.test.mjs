import {test} from 'node:test'
import assert from 'node:assert/strict'
import {refreshAfterShiftWrite,saveAndRefreshShift} from '../src/shiftSave.ts'

test('a rejected write never refreshes and exposes the server message', async () => {
  const result = await saveAndRefreshShift(
    async () => {throw new Error('Turno rechazado')},
    async () => assert.fail('refresh must not run'),
  )
  assert.deepEqual(result, {status:'write-failed',message:'Turno rechazado'})
})

test('retry after a successful write only refreshes', async () => {
  let writes = 0, reads = 0
  const refresh = async () => {if (++reads === 1) throw new Error('Sin conexión')}
  assert.deepEqual(await saveAndRefreshShift(async () => {++writes}, refresh),
    {status:'refresh-failed',message:'Sin conexión'})
  assert.deepEqual(await refreshAfterShiftWrite(refresh), {status:'saved'})
  assert.equal(writes, 1)
  assert.equal(reads, 2)
})
