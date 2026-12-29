import test from 'node:test'
import assert from 'node:assert/strict'
import {weeklyRoster,plannedHours,plannedRange,rosterHours} from '../src/weeklyRoster.ts'
const people=[{id:1,name:'Ana Demo',position:'Bar',active:true,team:'FLOOR'},{id:2,name:'Beto Demo',active:true,team:'KITCHEN'},{id:3,name:'Caro Demo',active:false,team:'MANAGER'}]
const plan=(id,employeeId,startsAt,endsAt,plannedMinutes)=>({id,version:0,employeeId,employeeName:'Otro',startsAt,endsAt,plannedMinutes})
test('week spans year boundary and holds planned and recorded hours separately',()=>{
 const overnight=plan(1,1,'2026-12-28T17:00:00','2026-12-29T00:30:00',450)
 const next=plan(2,1,'2026-12-28T09:00:00','2026-12-28T11:00:00',120)
 const result=weeklyRoster('2027-01-02',[{id:1,employeeId:1,employeeName:'Ana',day:'2026-12-28',hours:6.25},{id:2,employeeId:3,employeeName:'Caro',day:'2027-01-01',hours:5},{id:3,employeeId:2,employeeName:'Beto',day:'2027-01-04',hours:8}],people,[overnight,next,plan(3,3,'2027-01-04T10:00','2027-01-04T11:00',60)])
 assert.equal(result.days[0],'2026-12-28')
 assert.equal(result.days[6],'2027-01-03')
 const [ana,beto,caro]=result.rows
 assert.equal(ana.hours,6.25);assert.equal(ana.plannedMinutes,570)
 assert.deepEqual(ana.plans.get('2026-12-28').map(p=>p.id),[2,1])
 assert.equal(ana.plans.has('2026-12-29'),false)
 assert.equal(beto.hours,0); assert.equal(beto.plannedMinutes,0)
 assert.equal(caro.active,false);assert.equal(caro.hours,5)
 assert.equal(plannedRange(overnight),'17:00 – 00:30 +1')
 assert.equal(plannedHours(570),'9 h 30 min')
})
test('unknown source is not zero, inactive history and fallback identity remain visible',()=>{
 const result=weeklyRoster('2026-12-28',undefined,undefined,[plan(1,1,'2026-12-28T09:00','2026-12-28T11:00',120)])
 assert.equal(result.rows[0].name,'Otro')
 assert.equal(result.rows[0].hours,undefined)
 assert.equal(result.rows[0].active,undefined)
 assert.equal(result.rows[0].plannedMinutes,120)
 assert.equal(rosterHours(undefined),'—')
 assert.equal(plannedHours(undefined),'—')
 assert.equal(weeklyRoster('2026-12-28',[],people,undefined).rows[0].plannedMinutes,undefined)
})
