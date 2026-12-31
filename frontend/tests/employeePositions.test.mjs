import {test} from 'node:test'
import assert from 'node:assert/strict'
import {positionAllowed,positionOptions} from '../src/employeePositions.ts'
const catalog=['Bartender','Waiter','Cleaner','Commi Chef','Sub Chef','Kitchen Porter','Bar Manager','FOH Supervisor','Bar Supervisor','General Manager','Pub Manager']
test('new employees see exact choices and cannot submit a custom or empty position',()=>{
 assert.deepEqual(positionOptions(catalog,true).slice(1).map(o=>o.value),catalog)
 assert.equal(positionAllowed(catalog,'',true),false)
 assert.equal(positionAllowed(catalog,'Other role',true),false)
 assert.equal(positionAllowed(catalog,'Bar Manager',true),true)
})
test('an existing unknown label is visible and can only be kept in the same profile or explicitly replaced',()=>{
 const options=positionOptions(catalog,false,'Historical role')
 assert.equal(options.find(o=>o.value==='Historical role').label,'Historical role (histórico)')
 assert.equal(positionAllowed(catalog,'Historical role',false,'Historical role'),true)
 assert.equal(positionAllowed(catalog,'Invented role',false,'Historical role'),false)
 assert.equal(positionAllowed(catalog,'',false,'Historical role'),false)
 assert.equal(positionAllowed(catalog,'Waiter',false,'Historical role'),true)
 assert.equal(positionAllowed(catalog,'Historical role',false,'Waiter'),false)
 assert.equal(positionAllowed(catalog,'',false,null),true)
})
