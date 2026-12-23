import {expect,test} from '@playwright/test'
import {randomUUID} from 'node:crypto'

test('server commits just one merchant collection',async({page})=>{
  await page.goto('http://127.0.0.1:5174')
  const user='lab_'+randomUUID().slice(0,8),password=randomUUID()
  async function login(action:string){
    await page.getByLabel('Username').fill(user)
    await page.getByLabel('Password').fill(password)
    await page.getByRole('button',{name:action}).click()
    await expect(page.getByText('Payment lab')).toBeVisible()
  }
  const button=(name:string)=>page.getByRole('button',{name,exact:true}).click()
  await login('Create account')
  await button('Reserve funds')
  await expect(page.getByRole('cell',{name:'RESERVE',exact:true})).toBeVisible()
  await button('Send payment')
  await button('Accept and lose ACK')
  await expect(page.getByText('UNCERTAIN',{exact:true})).toBeVisible()
  await page.reload()
  await login('Sign in')
  await button('Recover via QR')
  await button('Sync merchant')
  await button('Retry sync')
  await expect(page.getByRole('cell',{name:'SETTLE',exact:true})).toHaveCount(1)
  await expect(page.getByText('Merchant settled').locator('strong')).toHaveText('₹150.00')
  await page.screenshot({path:'docs/design/dashboard.png',fullPage:true})
  await button('Simulate refund')
  await expect(page.getByRole('cell',{name:'REFUND',exact:true})).toBeVisible()
})
