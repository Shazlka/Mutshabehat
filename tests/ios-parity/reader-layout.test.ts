import test from 'node:test'
import assert from 'node:assert/strict'
import { isSpreadSize, isFoldableLandscape, supportsLandscapeSpread } from '../../src/app/mushaf-1441/_components/readerLayout'

test('iPhone Duo inner screen shows two pages even with browser toolbars eating height', () => {
  for (const h of [669, 620, 580, 540, 500, 480]) assert.equal(isSpreadSize(951, h), true, `951x${h}`)
  assert.equal(isFoldableLandscape(951, 540), true)
})
test('portrait Duo, outer screen and regular phones stay single page', () => {
  assert.equal(isSpreadSize(669, 951), false)
  assert.equal(isSpreadSize(466, 678), false)
  assert.equal(isSpreadSize(932, 430), false) // phone landscape
  assert.equal(isSpreadSize(932, 380), false) // phone landscape in a browser tab
  assert.equal(supportsLandscapeSpread(390, 844), false)
})
test('iPad and desktop landscape keep two pages', () => {
  assert.equal(isSpreadSize(1024, 768), true)
  assert.equal(isSpreadSize(1440, 900), true)
})
