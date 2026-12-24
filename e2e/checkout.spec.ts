import {expect,test} from '@playwright/test'
import {randomUUID} from 'node:crypto'

test('test checkout recovers the saved purchase, checks capture, matches a report and refunds',async({page})=>{
  const user='shop_'+randomUUID().slice(0,8),password=randomUUID()
  const keyId='rzp_test_'+randomUUID().replaceAll('-','')
  const url='http://127.0.0.1:5174'
  let order:{purchase:string,paise:number,orderId:string|null,paymentId:string|null,state:string,
    version:number,createdAt:string}|undefined
  let scripts=0,refunds=0,creates=0
  const events:string[]=[]
  // All responses in this test, including the SDK, stay in Playwright.
  await page.route('https://checkout.razorpay.com/**',async route=>{
    scripts++
    await route.fulfill({contentType:'application/javascript',body:`
      window.Razorpay = class {
        constructor(options){this.opts=options}
        open(){
          if(this.opts.amount!==15075||this.opts.order_id!=='order_123'||this.opts.currency!=='INR'
             ||this.opts.key!==${JSON.stringify(keyId)}||this.opts.retry.enabled)throw Error('Incorrect checkout')
          this.opts.handler({razorpay_order_id:'order_123',razorpay_payment_id:'pay_123',razorpay_signature:'a'.repeat(64)})
        }
      }`})
  })
  await page.route(url+'/api/**',async route=>{
    const request=route.request(),path=new URL(request.url()).pathname.slice(5)
    const send=(json:unknown)=>route.fulfill({json})
    if(path==='mode')return send({mode:'RAZORPAY_TEST'})
    if(path==='login')return send({token:'local'})
    expect(request.headers()['authorization']).toBe('Bearer local')
    if(path==='logout')return send({signedOut:true})
    if(path==='checkout'&&request.method()==='GET')return send({orders:order?[order]:[],keyId})
    if(path==='checkout'){
      const requestBody=request.postDataJSON()
      creates++
      if(!order){
        order={...requestBody,state:'CREATING',version:0,createdAt:new Date().toISOString(),orderId:null,paymentId:null}
        events.push('CREATING')
        return route.fulfill({status:503,json:{error:'PROVIDER_UNAVAILABLE'}})
      }
      expect(requestBody).toEqual({purchase:order.purchase,paise:15075})
      return send(order)
    }
    expect(path.startsWith('checkout/'+order!.purchase+'/')).toBeTruthy()
    const update=(state:string)=>{events.push(state);order!.state=state;order!.version++}
    if(path.endsWith('/events'))return send(events.map(state=>({state,recorded_at:order!.createdAt})))
    if(path.endsWith('/refresh')&&!order!.orderId){order!.orderId='order_123';update('READY')}
    if(path.endsWith('/verify')){
      expect(request.postDataJSON()).toEqual({paymentId:'pay_123',signature:'a'.repeat(64)})
      order!.paymentId='pay_123';update('CAPTURED')
    }
    if(path.endsWith('/reconcile'))return send({status:'MATCHED',settlementId:'setl_123',netPaise:14800})
    if(path.endsWith('/refund')){refunds++;update('REFUNDED')}
    return send(order)
  })
  const click=(name:string)=>page.getByRole('button',{name,exact:true}).click()
  async function sign(){
    await page.getByLabel('Username').fill(user)
    await page.getByLabel('Password').fill(password)
    await click('Sign in')
  }
  await page.goto(url)
  await sign()
  await page.getByLabel('Order amount').fill('0.003')
  await expect(page.getByRole('button',{name:'Create test order'})).toBeDisabled()
  await page.getByLabel('Order amount').fill('150.75')
  await click('Create test order')
  await expect(page.getByRole('alert')).toContainText('did not confirm')
  await page.reload()
  await sign()
  await click('Recover saved request')
  await expect(page.getByRole('status')).toHaveText('Ready to pay')
  expect(creates).toBe(2)
  expect(scripts).toBe(0)
  await click('Pay in Test Mode')
  await expect(page.getByRole('status')).toHaveText('Captured')
  expect(scripts).toBe(1)
  await page.getByText('Check settlement report').click()
  await click('Match payment')
  await expect(page.getByText(/Test report matched/)).toContainText('₹148.00')
  await page.screenshot({path:'test-results/test-desk.png',fullPage:true})
  await page.setViewportSize({width:375,height:850})
  await expect.poll(()=>page.evaluate(()=>document.documentElement.scrollWidth)).toBe(375)
  await page.screenshot({path:'test-results/test-mobile.png',fullPage:true})
  await click('Full refund')
  await click('Cancel')
  expect(refunds).toBe(0)
  await click('Full refund')
  await click('Refund ₹150.75')
  await expect(page.locator('.ticket strong')).toHaveText('Refunded')
  expect(refunds).toBe(1)
  await expect(page.getByRole('button',{name:'Full refund'})).toHaveCount(0)
  await click('Sign out')
  await expect(page.getByLabel('Username')).toBeVisible()
})
