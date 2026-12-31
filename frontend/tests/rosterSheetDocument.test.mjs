import test from 'node:test'
import assert from 'node:assert/strict'
import {documentFilename,documentPages,rosterDocument} from '../src/rosterSheetDocument.ts'
import {weeklyRoster} from '../src/weeklyRoster.ts'
const start='2026-12-28'
const people=[{id:1,name:'Ana Demo',position:'Bar',active:true,hourlyCost:17},{id:2,name:'Hidden employee',active:true}]
const plans=[
 {id:1,version:2,employeeId:1,employeeName:'Ana Demo',startsAt:start+'T09:00',endsAt:start+'T11:00',plannedMinutes:120,note:'SECRET NOTE'},
 {id:2,version:5,employeeId:1,employeeName:'Ana Demo',startsAt:start+'T17:00',endsAt:'2026-12-29T00:30',plannedMinutes:450},
 {id:3,version:1,employeeId:1,employeeName:'Ana Demo',startsAt:'2027-01-10T12:00',endsAt:'2027-01-10T18:00',plannedMinutes:360},
]
test('document contains all 14 dates, multiple shifts, overnight, only filtered employees and authorized plan fields',()=>{
 const data=weeklyRoster(start,[{day:start,employeeId:1,hours:7,employeeName:'Ana Demo'}],people,plans,14)
 const doc=rosterDocument(data.days,data.rows.filter(r=>r.id===1),'Ana')
 assert.equal(doc.days.length,14);assert.equal(doc.days[13],'2027-01-10');assert.equal(doc.people.length,1)
 assert.equal(doc.people[0].intervalRows.length,2)
 assert.deepEqual(doc.people[0].intervalRows[0][0],{start:'09:00',end:'11:00'})
 assert.deepEqual(doc.people[0].intervalRows[1][0],{start:'17:00',end:'00:30 +1'})
 assert.deepEqual(doc.people[0].intervalRows[0][13],{start:'12:00',end:'18:00'})
 assert.deepEqual(doc.people[0].intervalRows[1][13],{start:'',end:''})
 assert.ok(!JSON.stringify(doc).includes('SECRET NOTE'))
 assert.ok(!JSON.stringify(doc).includes('Hidden employee'))
 assert.deepEqual(Object.keys(doc.people[0]),['name','inactive','intervalRows'])
 assert.equal(documentFilename(doc.days),'BarStock-Horarios-2026-12-28_2027-01-10.pdf')
})
test('pagination repeats continuation names and preserves every interval and employee without splitting a row',()=>{
 const cell={start:'09:00',end:'10:00'}
 const split={name:'Split worker',inactive:false,intervalRows:Array.from({length:51},()=>[cell])}
 const one={name:'Single worker',inactive:false,intervalRows:[[cell]]}
 const doc={days:[],filter:'',people:[one,split,...Array.from({length:25},(_,i)=>({...one,name:'Person '+i}))]}
 const pages=documentPages(doc,12,()=>2)
 assert.equal(pages.flat().length,77)
 assert.ok(pages.every(page=>page.reduce((total,row)=>total+row.weight,0)<=12))
 assert.ok(pages.every(page=>page[0].showName))
 assert.ok(pages.flat().filter(row=>row.continued).length>0)
 assert.equal(pages.flat().filter(row=>row.person===split).length,51)
})
