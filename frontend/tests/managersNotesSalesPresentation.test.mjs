import {test} from 'node:test'
import assert from 'node:assert/strict'
import {weekSalesSummary,formatSalesMoney,formatSalesDelta} from '../src/managersNotesSalesPresentation.ts'
test('absence is not zero; only final verified days enter weekly subtotal',()=>{
 assert.deepEqual(weekSalesSummary([{state:'UNAVAILABLE',todayFood:null,todayTotal:null,priorTotal:null},{state:'PROVISIONAL',todayFood:30,todayTotal:50,priorTotal:70}]),{coverage:0,food:null,total:null,prior:null})
 assert.deepEqual(weekSalesSummary([{state:'FINAL',todayFood:0,todayTotal:0,priorTotal:0},{state:'FINAL',todayFood:0.1,todayTotal:0.2,priorTotal:0.3},{state:'FINAL',todayFood:0.2,todayTotal:0.1,priorTotal:0.2}]),{coverage:3,food:0.3,total:0.3,prior:0.5})
 assert.equal(formatSalesMoney(null),'—')
 assert.equal(formatSalesMoney(0),'€0.00')
 assert.equal(formatSalesDelta(2.5),'+€2.50')
})

test('variance preserves signed euro amounts and distinguishes missing from zero',()=>{
 assert.equal(formatSalesDelta(25.75),'+€25.75')
 assert.equal(formatSalesDelta(-10.75),'-€10.75')
 assert.equal(formatSalesDelta(0),'€0.00')
 assert.equal(formatSalesDelta(null),'—')
})
