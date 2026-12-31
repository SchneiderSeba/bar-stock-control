import {test} from 'node:test'
import assert from 'node:assert/strict'
import {initialChecklist,selectionFor,changeSelection,managerOptions,hasUnconfirmedSelection} from '../src/managersChecklist.ts'
const base={key:'TILLS',label:'Tills counted',category:'CLOSING',completed:false,author:null,initials:null,completedAt:null}
const choices=[{id:1,name:'Alice Manager',initials:'AM'},{id:2,name:'Andrew Manager',initials:'AM'}]
test('blank task and duplicate initials produce distinct ID options and exact completed tasks',()=>{
 assert.deepEqual(managerOptions(base,choices),[{value:'',label:'Sin completar'},{value:'1',label:'AM — Alice Manager'},{value:'2',label:'AM — Andrew Manager'}]);
 let state=initialChecklist([base]);assert.equal(selectionFor(state,'TILLS'),'');
 state=changeSelection(state,'TILLS','2');assert.deepEqual(state,{completedTasks:['TILLS'],taskAssignments:[{key:'TILLS',managerId:2}]});
 state=changeSelection(state,'TILLS','1');assert.equal(selectionFor(state,'TILLS'),'1');
 state=changeSelection(state,'TILLS','');assert.deepEqual(state,initialChecklist([base]));
})
test('old manager name and initials remain visible after deactivation or rename',()=>{
 const saved={...base,completed:true,managerId:1,managerName:'Old Manager',managerInitials:'OM',author:'Recorder',initials:'R',completedAt:'2026-01-01T00:00:00Z'}
 assert.deepEqual(managerOptions(saved,choices).filter(o=>o.value==='1'),[{value:'1',label:'OM — Old Manager (guardado)'}]);
 assert.ok(managerOptions(saved,choices.slice(1)).some(o=>o.label==='OM — Old Manager (guardado)'));
 assert.equal(selectionFor(initialChecklist([saved]),'TILLS'),'1');
})
test('legacy actor-only completion is represented without fabricating a manager',()=>{
 const saved={...base,completed:true,author:'Historical Actor',initials:'HA'};
 const state=initialChecklist([saved]);assert.deepEqual(state,{completedTasks:['TILLS'],taskAssignments:[]});
 assert.equal(selectionFor(state,'TILLS'),'legacy');assert.ok(managerOptions(saved,choices).some(o=>o.value==='legacy'&&o.label.includes('histórico')));
 assert.equal(changeSelection(state,'TILLS','2').taskAssignments[0].managerId,2);
 assert.equal(managerOptions(base,choices).some(o=>o.value==='legacy'),false);
})

test('new unavailable choice blocks save while an existing snapshot remains valid',()=>{
 const saved={...base,completed:true,managerId:1,managerName:'Old Manager',managerInitials:'OM'};
 const state=initialChecklist([saved]);assert.equal(hasUnconfirmedSelection(state,[saved],undefined),false);
 const pending=changeSelection(state,'TILLS','2');assert.equal(hasUnconfirmedSelection(pending,[saved],choices),false);
 assert.equal(hasUnconfirmedSelection(pending,[saved],choices.slice(0,1)),true);
 assert.equal(hasUnconfirmedSelection(pending,[saved],undefined),true);
})
