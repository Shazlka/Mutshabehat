import { chromium } from '@playwright/test'
import assert from 'node:assert/strict'

// Run the actual emitted browser modules, locally or on a Firebase preview.
const base = process.env.PWA_URL || 'http://127.0.0.1:4179'
const browser = await chromium.launch({
  ...(process.env.CHROME_PATH ? {executablePath:process.env.CHROME_PATH} : {}),
  headless:true,
})
try {
  const context = await browser.newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true,deviceScaleFactor:2})
  const page = await context.newPage()
  const errors = []
  page.on('pageerror', error => errors.push(error.message))
  page.on('console', message => { if(message.type()==='error') console.log('console error',message.text().slice(0,180)) })
  for (const [route, selector, expected] of [
    ['/mushaf-1441/?page=1','.mushaf-reader-root','الفاتحة'],
    ['/mushaf-1441/?page=302','.mushaf-reader-root','الكهف'],
    ['/memorization','h1','حفظ القرآن'],
    ['/reading','h1','القراءة والختمة'],
  ]) {
    const response = await page.goto(base+route)
    assert.ok(response?.ok(),`${route}: HTTP ${response?.status()}`)
    await page.locator(selector).waitFor({state:'visible',timeout:30000})
    assert.ok((await page.locator(selector).first().innerText()).includes(expected),`${route}: expected ${expected}`)
    assert.equal(await page.locator('.pwa-loading').count(),0,`${route}: still loading or error fallback`)
    assert.deepEqual(errors,[],`${route}: uncaught browser errors`)
    console.log('PASS',route)
  }
} finally { await browser.close() }
