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

import {visibleRead,loadingRead,failedRead} from '../src/scopedReadState.ts'

test('range change hides previous confirmed rows before and after the new load',()=>{
 const december={key:'december',status:'ready',data:[{hours:8}]}
 assert.deepEqual(visibleRead(december,'january'),{key:'january',status:'loading'})
 assert.equal(loadingRead(december,'january').data,undefined)
 assert.equal(failedRead(december,'january','503').data,undefined)
})
test('same-range loading or failure retains last confirmed data; empty is not unavailable',()=>{
 const ready={key:'range',status:'ready',data:[]}
 assert.deepEqual(loadingRead(ready,'range'),{key:'range',status:'loading',data:[]})
 assert.deepEqual(failedRead(ready,'range','503'),{key:'range',status:'error',data:[],error:'503'})
})
