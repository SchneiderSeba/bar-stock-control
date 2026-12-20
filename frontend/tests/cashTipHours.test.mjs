import assert from 'node:assert/strict'
import test from 'node:test'
import { indexTipHours } from '../src/cashTipHours.ts'

test('indexes the same day independently for each employee and retains zero hours', () => {
  const hours = indexTipHours([
    { employeeId: 1, day: '2026-12-14', hours: 2.5 },
    { employeeId: 1, day: '2026-12-15', hours: 0 },
    { employeeId: 2, day: '2026-12-14', hours: 6 }
  ])
  assert.equal(hours.get(1)?.get('2026-12-14'), 2.5)
  assert.equal(hours.get(1)?.get('2026-12-15'), 0)
  assert.equal(hours.get(2)?.get('2026-12-14'), 6)
  assert.equal(hours.get(2)?.get('2026-12-15'), undefined)
  assert.equal(hours.has(3), false)
})

test('retains the first value if a legacy payload repeats an employee/day', () => {
  const hours = indexTipHours([
    { employeeId: 1, day: '2027-01-03', hours: 1 },
    { employeeId: 1, day: '2027-01-03', hours: 4 }
  ])
  assert.equal(hours.get(1)?.get('2027-01-03'), 1)
})
