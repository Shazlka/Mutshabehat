import { chromium } from '@playwright/test'
const browser=await chromium.launch({executablePath:process.env.CHROME_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', headless:true, args:['--no-sandbox']})
const context=await browser.newContext({viewport:{width:390,height:844},isMobile:true,hasTouch:true,deviceScaleFactor:2})
const page=await context.newPage(); const errors=[]
page.on('pageerror',e=>errors.push(e.message)); page.on('console',m=>{if(m.type()==='error')console.log('console error',m.text().slice(0,180))})
await page.goto('http://127.0.0.1:4179/mushaf-1441/?page=2'); await page.waitForTimeout(4500)
console.log('BODY', (await page.locator('body').innerText()).slice(0,450));console.log('fonts',await page.evaluate(()=>[...document.fonts].map(f=>[f.family,f.status]).slice(0,10))); console.log('errors',errors)
await page.screenshot({path:'/tmp/qiraat-pwa-reader.png'})
for (const route of ['/memorization','/reading']){await page.goto('http://127.0.0.1:4179'+route);await page.waitForTimeout(2000);console.log(route,(await page.locator('body').innerText()).slice(0,180));await page.screenshot({path:'/tmp/qiraat-pwa-'+route.slice(1)+'.png'})}
console.log('errors',errors);await browser.close(); if(errors.length) process.exitCode=1
