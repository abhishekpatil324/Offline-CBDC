import {test,expect} from '@playwright/test'
import {createHash,generateKeyPairSync,randomUUID,sign} from 'node:crypto'

test('a lost lab device can be revoked and its open sessions stop working',async({page,request})=>{
  test.skip(process.env.RELAY_PEER_LAB!=='true','Requires an explicitly enabled simulation issuer')
  const host='http://127.0.0.1:5174'
  const credentials={username:'lab_'+randomUUID().replaceAll('-',''),password:randomUUID()}
  expect((await (await request.get(host+'/api/mode')).json()).mode).toBe('SIMULATION')
  const signup=await request.post(host+'/api/register',{data:credentials})
  expect(signup.ok()).toBeTruthy()
  const headers={Authorization:'Bearer '+(await signup.json()).token}
  const issuer=await request.get(host+'/api/peer/issuer',{headers})
  expect(issuer.ok()).toBeTruthy()
  const pin=createHash('sha256').update((await issuer.json()).issuer).digest('base64url')
  const device=randomUUID()
  const {privateKey,publicKey}=generateKeyPairSync('ec',{namedCurve:'prime256v1'})
  const publicPart=publicKey.export({type:'spki',format:'der'}).toString('base64url')
  const message=['E1',device,credentials.username,publicPart,pin].join('.')
  const proof=message+'.'+sign('sha256',Buffer.from(message),privateKey).toString('base64url')
  const enrollment=await request.post(host+'/api/peer/devices',{headers,data:{proof}})
  expect(enrollment.ok()).toBeTruthy()
  await page.goto(host)
  await page.getByLabel('Username').fill(credentials.username)
  await page.getByLabel('Password').fill(credentials.password)
  await page.getByRole('button',{name:'Sign in'}).click()
  await expect(page.getByText(device)).toBeVisible()
  await page.getByRole('button',{name:'Revoke device'}).click()
  await page.getByRole('button',{name:'Cancel'}).click()
  expect((await request.get(host+'/api/peer/state',{headers})).ok()).toBeTruthy()
  await page.getByRole('button',{name:'Revoke device'}).click()
  await page.getByRole('button',{name:'Confirm revocation'}).click()
  await expect(page.getByLabel('Username')).toBeVisible()
  expect((await request.get(host+'/api/peer/state',{headers})).status()).toBe(401)
})
