import {test} from 'node:test'
import assert from 'node:assert/strict'
import {dashboardWeeks} from '../src/generalDashboardData.ts'
const start='2026-12-07'
const shifts=[{id:1,employeeId:10,employeeName:'Ficticio',day:start,hours:8}]
const people=[{id:10,hourlyCost:12}]
const targets=[{id:2,periodType:'WEEK',startDate:start,expectedHours:0}]

test('unavailable targets do not hide confirmed shifts or costs',()=>{
 const first=dashboardWeeks(start,shifts,people,undefined)[0]
 assert.equal(first.horas,8)
 assert.equal(first.costo,96)
 assert.equal(first.esperadas,undefined)
})
test('unavailable employee rates do not report false zero cost',()=>{
 const first=dashboardWeeks(start,shifts,undefined,targets)[0]
 assert.equal(first.horas,8)
 assert.equal(first.costo,undefined)
 assert.equal(first.esperadas,0)
})
test('unavailable shifts suppress hours and costs but retain confirmed zero goal',()=>{
 const first=dashboardWeeks(start,undefined,people,targets)[0]
 assert.equal(first.horas,undefined)
 assert.equal(first.costo,undefined)
 assert.equal(first.esperadas,0)
})
test('confirmed empty inputs produce zero hours and cost, not unavailable metrics',()=>{
 const first=dashboardWeeks(start,[],[],[])[0]
 assert.equal(first.horas,0)
 assert.equal(first.costo,0)
 assert.equal(first.missingRateCount,0)
 assert.equal(first.esperadas,undefined)
})
test('confirmed employees list missing a rate remains explicitly partial',()=>{
 const first=dashboardWeeks(start,shifts,[],targets)[0]
 assert.equal(first.missingRateCount,1)
 assert.equal(first.costo,0)
})
