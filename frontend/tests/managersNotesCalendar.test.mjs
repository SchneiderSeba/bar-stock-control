import {test} from 'node:test'
import assert from 'node:assert/strict'
import {managersPeriodStart,managersPeriodDays,managersWeekSummary} from '../src/managersNotesCalendar.ts'

test('matches reference fortnight and crosses month, year and negative offset',()=>{
 assert.equal(managersPeriodStart('2026-12-20'),'2026-12-07')
 assert.equal(managersPeriodStart('2026-12-21'),'2026-12-21')
 assert.equal(managersPeriodStart('2027-01-03'),'2026-12-21')
 assert.equal(managersPeriodStart('2027-01-04'),'2027-01-04')
 assert.equal(managersPeriodStart('2026-12-06'),'2026-11-23')
 assert.deepEqual(managersPeriodDays('2026-12-21').filter((_,i)=>[0,6,7,13].includes(i)),['2026-12-21','2026-12-27','2026-12-28','2027-01-03'])
})
test('weekly summary ignores other week and missing days',()=>{
 const report=[{date:'2026-12-21',state:'DRAFT',completedTasks:3},{date:'2026-12-27',state:'FINALIZED',completedTasks:14},{date:'2026-12-28',state:'FINALIZED',completedTasks:4}]
 assert.deepEqual(managersWeekSummary(report,'2026-12-21'),{saved:2,finalized:1,completedTasks:17})
 assert.deepEqual(managersWeekSummary(report,'2026-12-28'),{saved:1,finalized:1,completedTasks:4})
})
