// Synthetic accounts only. Never send test evidence to a non-local destination.
import assert from 'node:assert/strict'
import {readFileSync} from 'node:fs'
import {join} from 'node:path'
import {generateKeyPairSync,createHash,randomUUID,randomInt,sign} from 'node:crypto'

const base='http://127.0.0.1:8080/api/'
export const hash=text=>createHash('sha256').update(text).digest('base64url')
export const epoch=()=>Math.floor(Date.now()/1000)
async function call(route,token,data,expected=200) {
  const response=await fetch(base+route,{method:data?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(30000),
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},
    body:data?JSON.stringify(data):undefined})
  const result=await response.json()
  assert.equal(response.status,expected,route+' '+(result.error??response.status))
  return result
}
assert.equal((await call('mode')).mode,'SIMULATION')
export async function enroll({mobile=false,fund=0}={}){
  const number=mobile?String(randomInt(6000000000,10000000000)):null
  const alias='t_'+randomUUID().replaceAll('-','')
  const account=mobile
    ?await call('mobile/register',null,{mobile:number,name:'Lab Member',password:'Lab9'+randomUUID()})
    :await call('register',null,{username:alias,password:randomUUID()})
  const {token}=account,username=mobile?account.alias:alias
  if(fund)await call('mobile/transfers',token,{purchase:randomUUID(),action:'LOAD',source:'AVAILABLE',paise:fund})
  const request=(route,data,expected)=>call('peer/'+route,token,data,expected)
  const {issuer}=await request('issuer')
  const {privateKey,publicKey}=generateKeyPairSync('ec',{namedCurve:'prime256v1'})
  const device=randomUUID()
  const signed=(...fields)=>{
    const body=fields.join('.')
    return body+'.'+sign('sha256',Buffer.from(body),privateKey).toString('base64url')
  }
  const proof=signed('E1',device,username,publicKey.export({format:'der',type:'spki'}).toString('base64url'),hash(issuer))
  const enrollment={proof}
  if(mobile && process.env.RELAY_ENROLLMENT_OTP_DIR){
    const challenge=await request('devices/'+device+'/challenge',{})
    assert.equal(challenge.codeRequired,true)
    assert.match(challenge.nonce,/^[a-f0-9-]{36}$/)
    const message=readFileSync(join(process.env.RELAY_ENROLLMENT_OTP_DIR,challenge.nonce+'.relay-otp'),'utf8')
    if(!message.startsWith(number.slice(-4)+' '))throw Error('Wrong local test inbox')
    enrollment.nonce=challenge.nonce
    enrollment.code=message.slice(5)
  }
  const {certificate}=await request('devices',enrollment)
  let mobileProof
  if(mobile){
    const stamp=await request('devices/'+device+'/checkpoint',{nonce:randomUUID()})
    mobileProof=stamp.mobileProof
    const binding=hash(certificate)
    assert.equal(mobileProof.split('.').slice(0,4).join('.'),
      ['M1',binding,hash('RELAY.mobile.v1.'+binding+'.'+number),stamp.time].join('.'))
  }
  return {issuer,device,signed,certificate,request,mobileProof,logout:()=>call('logout',token,{})}
}
