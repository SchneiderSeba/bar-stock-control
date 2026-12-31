import test from 'node:test'
import assert from 'node:assert/strict'
import {guideKind,resolveGuide} from '../src/rosterSheetGuide.ts'

test('directional guide stops at selected column and selected split row; never shades right or below',()=>{
 const active=resolveGuide({personId:22,slot:1,column:5},[11,22,33],28,[2,3,1])
 assert.equal(guideKind(active,1,1,5),'selected')
 assert.equal(guideKind(active,1,1,0),'row')
 assert.equal(guideKind(active,1,1,4),'row')
 assert.equal(guideKind(active,1,1,6),'')
 assert.equal(guideKind(active,1,2,5),'')
 assert.equal(guideKind(active,2,0,5),'')
 assert.equal(guideKind(active,1,0,5),'column')
 assert.equal(guideKind(active,0,1,5),'column')
 assert.equal(guideKind(active,0,1,4),'')
 assert.equal(guideKind(active,1,0,4),'')
})
test('filter and layout invalidation never point to a different person or out-of-range interval',()=>{
 assert.equal(resolveGuide({personId:22,slot:1,column:5},[11,33],28,[2,3]),null)
 assert.equal(resolveGuide({personId:22,slot:3,column:5},[11,22],28,[2,3]),null)
 assert.equal(resolveGuide({personId:22,slot:1,column:28},[11,22],28,[2,3]),null)
 assert.equal(resolveGuide({personId:22,slot:1,column:5},[22,11],28,[2,3])?.personIndex,0)
})
