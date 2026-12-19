import assert from 'node:assert/strict'
import test from 'node:test'
import {oppositeTheme,resolveTheme,readTheme} from '../src/theme.ts'

test('uses the saved theme',()=>{
 assert.equal(resolveTheme('light'),'light')
 assert.equal(resolveTheme('dark'),'dark')
})

test('starts in dark mode when no valid theme is saved',()=>{
 assert.equal(resolveTheme(null),'dark')
 assert.equal(resolveTheme('unknown'),'dark')
})

test('toggles between light and dark themes',()=>{
 assert.equal(oppositeTheme('light'),'dark')
 assert.equal(oppositeTheme('dark'),'light')
})

test('defaults to dark when reading browser storage fails',()=>{
 assert.equal(readTheme(()=>{throw new Error('Storage disabled')}),'dark')
})
