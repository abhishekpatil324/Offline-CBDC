import {test,expect} from '@playwright/test'

test('purchase identity survives recovery',async({page})=>{
  const errors:string[]=[]
  page.on('pageerror',e=>errors.push(e.message))
  page.on('console',e=>{if(e.type()==='error') errors.push(e.text())})
  await page.setViewportSize({width:1360,height:820})
  await page.goto('http://127.0.0.1:5173')
  await page.waitForSelector('.art canvas,.ring')
  await page.waitForLoadState('networkidle')
  await page.waitForTimeout(1500)
  await page.screenshot({path:'docs/design/website.png'})
  await page.getByText('Try the simulation').click()
  const id=await page.locator('code').textContent()
  for(const name of ['Disconnect internet','Send via Bluetooth','Drop acknowledgement','Recover via QR','Reconnect merchant']){
    await page.getByRole('button',{name}).click()
    expect(await page.locator('code').textContent()).toBe(id)
  }
  await expect(page.getByText('Settled once')).toBeVisible()
  await page.emulateMedia({reducedMotion:'reduce'})
  await page.setViewportSize({width:390,height:844})
  await page.reload()
  await page.evaluate(()=>scrollTo(0,0))
  await page.waitForTimeout(1200)
  await page.screenshot({path:'docs/design/mobile.png'})
  expect(await page.evaluate(()=>document.body.scrollWidth)).toBe(390)
  expect(errors).toEqual([])
})
