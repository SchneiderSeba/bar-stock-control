import {test} from 'node:test'
import assert from 'node:assert/strict'
import {addDays,businessToday,endOfMonth,laborTotals,reviewTarget,startOfWeek} from '../src/businessCalendar.ts'

test('Dublin midnight follows summer and winter offsets', () => {
  assert.equal(businessToday(new Date('2026-07-12T22:59:59Z')), '2026-07-12')
  assert.equal(businessToday(new Date('2026-07-12T23:00:00Z')), '2026-07-13')
  assert.equal(businessToday(new Date('2026-12-31T23:59:59Z')), '2026-12-31')
  assert.equal(businessToday(new Date('2027-01-01T00:00:00Z')), '2027-01-01')
})

test('Sunday and Monday use different week starts, including across years', () => {
  assert.equal(startOfWeek('2027-01-03'), '2026-12-28')
  assert.equal(startOfWeek('2027-01-04'), '2027-01-04')
  assert.equal(addDays('2026-12-31', 1), '2027-01-01')
  assert.equal(endOfMonth('2028-02-01'), '2028-02-29')
})

test('a zero goal is distinct from an absent goal and never requires division by zero', () => {
  assert.deepEqual(reviewTarget(8,0), {difference:8,progress:undefined})
  assert.deepEqual(reviewTarget(8,undefined), {difference:undefined,progress:undefined})
  assert.deepEqual(reviewTarget(8,16), {difference:-8,progress:50})
})

test('zero rates count as known; missing rates make the estimate partial', () => {
  const shifts = [
    {day:'2026-07-13', employeeId:1, hours:4},
    {day:'2026-07-14', employeeId:2, hours:2},
    {day:'2026-07-14', employeeId:3, hours:3},
    {day:'2026-07-14', employeeId:3, hours:2},
    {day:'2026-07-14', employeeId:4, hours:0},
    {day:'2026-07-20', employeeId:4, hours:2},
  ]
  assert.deepEqual(laborTotals(shifts,new Map([[1,0],[2,17.50]]),'2026-07-13','2026-07-19'),
    {hours:11,cost:35,missingRateCount:1})
})
