import test from 'node:test'
import assert from 'node:assert/strict'
import { selectedTipPeriod, updateTipPeriodSummary } from '../src/cashTipPeriods.ts'

const newest = { id: 2, startDate: '2034-01-16', status: 'DRAFT' }
const oldest = { id: 1, startDate: '2034-01-02', status: 'PAID' }

test('a valid deep link selects one period, otherwise defaults to the latest', () => {
  const history = [newest, oldest]
  assert.equal(selectedTipPeriod(history, '?period=1'), 1)
  assert.equal(selectedTipPeriod(history, '?period=99'), 2)
  assert.equal(selectedTipPeriod(history, ''), 2)
  assert.equal(selectedTipPeriod([], ''), undefined)
})

test('writing only replaces the matching summary and does not store detailed fields in history', () => {
  const history = [newest, oldest]
  const result = updateTipPeriodSummary(history, {
    ...newest, status: 'CONFIRMED', hours: [], payouts: []
  })
  assert.deepEqual(result, [{ ...newest, status: 'CONFIRMED' }, oldest])
  assert.equal(result[1], oldest)
  assert.equal(history[0], newest)
})

test('a newly created period is inserted in reverse date order', () => {
  const newPeriod = { id: 3, startDate: '2033-12-19', status: 'DRAFT' }
  assert.deepEqual(updateTipPeriodSummary([newest, oldest], newPeriod), [newest, oldest, newPeriod])
})
