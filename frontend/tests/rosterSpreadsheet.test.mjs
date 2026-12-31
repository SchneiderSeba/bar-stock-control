import {test} from 'node:test'
import assert from 'node:assert/strict'
import {clockInput,planDraft,planInput,samePlanSlot,spreadsheetRows,validatePlanDraft} from '../src/rosterSpreadsheet.ts'
import {weeklyRoster} from '../src/weeklyRoster.ts'
import {saveAndRefreshShift} from '../src/shiftSave.ts'

const person={id:1,name:'Demo Employee',position:'Bar',active:true,team:'FLOOR'}
const plan=(id,startsAt,endsAt,plannedMinutes,note)=>({id,version:3,employeeId:1,employeeName:person.name,startsAt,endsAt,plannedMinutes,note})
const first=plan(1,'2026-12-28T09:00:00','2026-12-28T11:00:00',120,'Preserve note')
const second=plan(2,'2026-12-28T17:00:00','2026-12-29T00:30:00',450)
const following=plan(3,'2027-01-10T12:00:00','2027-01-10T18:00:00',360)

test('fortnight crosses year and maintains all split shifts, original weekly view and real hours',()=>{
 const fixture=[first,second,following]
 const actual=[{id:7,employeeId:1,employeeName:person.name,day:'2026-12-28',hours:6}]
 const full=weeklyRoster('2026-12-28',actual,[person],fixture,14)
 assert.equal(full.days.length,14);assert.equal(full.days[13],'2027-01-10')
 assert.equal(full.rows[0].hours,6);assert.equal(full.rows[0].plannedMinutes,930)
 const rows=spreadsheetRows(full.rows[0],full.days,null)
 assert.equal(rows.length,2);assert.equal(rows[0][0].existing.id,1);assert.equal(rows[1][0].existing.id,2)
 assert.equal(rows[0][13].existing.id,3);assert.equal(rows[1][13].showPair,false)
 assert.equal(rows[0][1].showPair,true);assert.equal(rows[1][1].showPair,false)
 assert.equal(rows[1][0].canAdd,true)
 assert.equal(weeklyRoster('2026-12-28',actual,[person],fixture).rows[0].plannedMinutes,570)
})
test('explicit additional interval is separate and does not change existing shift IDs, versions, notes',()=>{
 const full=weeklyRoster('2026-12-28',[],[person],[first,second],14)
 const draft=planDraft(person.id,full.days[0])
 const rows=spreadsheetRows(full.rows[0],full.days,draft)
 assert.equal(rows.length,3);assert.deepEqual(rows.map(row=>row[0].existing?.id),[1,2,undefined]);assert.equal(rows[2][0].showPair,true)
 assert.equal(samePlanSlot(draft,planDraft(person.id,full.days[0],first)),false)
 assert.equal(samePlanSlot(draft,planDraft(person.id,full.days[1])),false)
 assert.deepEqual(planInput({...planDraft(person.id,full.days[0],first),end:'12:00'}),{employeeId:1,startsAt:'2026-12-28T09:00',endsAt:'2026-12-28T12:00',note:'Preserve note',version:3})
})
test('empty and partial drafts are never valid; overnight requires explicit +1 and respects 24 h',()=>{
 const draft=planDraft(1,'2026-12-31')
 assert.ok(validatePlanDraft(draft));assert.ok(validatePlanDraft({...draft,start:'17:00'}))
 assert.ok(validatePlanDraft({...draft,start:'17:00',end:'00:30'}))
 assert.ok(validatePlanDraft({...draft,start:'17:00',end:'18:00',overnight:true}))
 assert.ok(validatePlanDraft({...draft,start:'24:00',end:'18:00'}))
 const overnight={...draft,start:'17:00',end:'00:30',overnight:true}
 assert.equal(validatePlanDraft(overnight),undefined);assert.equal(planInput(overnight).endsAt,'2027-01-01T00:30')
 assert.equal(validatePlanDraft({...draft,start:'17:00',end:'17:00',overnight:true}),undefined)
 assert.ok(validatePlanDraft({...draft,start:'17:00',end:'17:00'}))
})
test('ambiguous planned writes require reload and never repeat an unacknowledged mutation',async()=>{
 let writes=0,refreshes=0
 const result=await saveAndRefreshShift(async()=>{writes++;throw new Error('Connection interrupted')},async()=>{refreshes++},()=>true)
 assert.deepEqual(result,{status:'write-failed',message:'Connection interrupted',retryRequiresReload:true})
 assert.equal(writes,1);assert.equal(refreshes,0)
})

 test('numeric clock entry remains 24-hour and permits partial input before validation',()=>{
  assert.equal(clockInput('1'),'1');assert.equal(clockInput('17'),'17');assert.equal(clockInput('173'),'17:3');assert.equal(clockInput('1730'),'17:30');assert.equal(clockInput('00:15'),'00:15');assert.equal(clockInput('2400'),'24:00');assert.ok(validatePlanDraft({...planDraft(1,'2026-12-31'),start:clockInput('2400'),end:'23:00'}))
 })
