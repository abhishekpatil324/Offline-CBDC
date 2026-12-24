// Synthetic accounts only. Never send test evidence to a non-local destination.
import assert from 'node:assert/strict'
import {generateKeyPairSync,createHash,randomUUID,sign,verify,createPublicKey} from 'node:crypto'

const base='http://127.0.0.1:8080/api/'
const hash=text=>createHash('sha256').update(text).digest('base64url')
const epoch=()=>Math.floor(Date.now()/1000)
async function call(route,token,data,expected=200) {
  const response=await fetch(base+route,{method:data?'POST':'GET',redirect:'error',signal:AbortSignal.timeout(30000),
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},
    body:data?JSON.stringify(data):undefined})
  const result=await response.json()
  assert.equal(response.status,expected,route+' '+(result.error??response.status))
  return result
}
assert.equal((await call('mode')).mode,'SIMULATION')
async function enroll(){
  const username='t_'+randomUUID().replaceAll('-','')
  const {token}=await call('register',null,{username,password:randomUUID()})
  const request=(route,data,expected)=>call('peer/'+route,token,data,expected)
  const {issuer}=await request('issuer')
  const {privateKey,publicKey}=generateKeyPairSync('ec',{namedCurve:'prime256v1'})
  const device=randomUUID()
  const signed=(...fields)=>{
    const body=fields.join('.')
    return body+'.'+sign('sha256',Buffer.from(body),privateKey).toString('base64url')
  }
  const proof=signed('E1',device,username,publicKey.export({format:'der',type:'spki'}).toString('base64url'),hash(issuer))
  const {certificate}=await request('devices',{proof})
  return {issuer,device,signed,certificate,request,logout:()=>call('logout',token,{})}
}
const sender=await enroll(), receiver=await enroll(), alternate=await enroll()
assert.equal(sender.issuer,receiver.issuer)
const root=createPublicKey({key:Buffer.from(sender.issuer,'base64url'),type:'spki',format:'der'})
const check=(reply,packet)=>{
  assert.equal(reply.purchase,packet.purchase)
  assert.equal(reply.paymentHash,hash(packet.payment))
  assert.equal(reply.receipt,packet.receipt)
  const body=['S1',reply.id,packet.purchase,reply.paise,hash(packet.payment),hash(packet.receipt)].join('.')
  assert.ok(reply.proof.startsWith(body+'.'))
  assert.ok(verify('sha256',Buffer.from(body),root,Buffer.from(reply.proof.split('.').at(-1),'base64url')))
  return reply.id
}
const grants=[]
for(const paise of [50000,25000,10000]){
  const id=randomUUID(), device=sender.device
  const data={id,device,paise,proof:sender.signed('L1',id,device,paise)}
  assert.equal((await sender.request('state')).policy.limit,paise)
  const issued=await sender.request('holds',data)
  assert.equal((await sender.request('holds',data)).grant,issued.grant)
  grants.push(issued.grant)
}
assert.equal((await sender.request('state')).policy.limit,0)

// No HTTP between the first invoice and the last receipt. Copy state at each handoff.
const restart=value=>JSON.parse(JSON.stringify(value))
function exchange(to,grant,paise){
  const purchase=randomUUID()
  const request=restart(to.signed('R1',purchase,paise,epoch(),to.certificate))
  const payment=restart(sender.signed('P1',hash(request),epoch(),sender.certificate,grant))
  const receipt=restart(to.signed('A1',hash(payment),epoch()))
  return restart({purchase,request,payment,receipt})
}
const queue=[exchange(receiver,grants[0],32000),exchange(receiver,grants[1],15075),exchange(receiver,grants[2],5000)]
const disputed=exchange(alternate,grants[0],12000)

const before=await sender.request('state')
assert.equal(before.reserved,85000)
assert.equal((await sender.request('purchases/'+queue[0].purchase,undefined,409)).error,'NOT_SETTLED')
assert.equal((await sender.request('state')).reserved,before.reserved)
const damaged={...queue[1],receipt:queue[2].receipt}
await receiver.request('sync',damaged,409)
assert.equal((await receiver.request('state')).available,500000)
const journal=new Set()
for(const p of [...queue].reverse()){
  await receiver.request('sync',p) // first response lost
  const restored=await sender.request('purchases/'+p.purchase)
  const id=check(restored,p)
  assert.equal(check(await receiver.request('sync',restart(p)),p),id)
  journal.add(id)
}
assert.equal(journal.size,3)
assert.equal((await sender.request('sync',disputed,409)).error,'GRANT_ALREADY_SPENT')
assert.equal((await sender.request('state')).policy.reason,'RISK_HOLD')
assert.equal((await alternate.request('state')).available,500000)

// 1,000 duplicate submissions with a bounded in-flight workload on the local server.
let i=0
const latency=[]
const started=performance.now()
await Promise.all(Array.from({length:12},async()=>{
  while(i<1000){
    const seq=i++, packet=queue[seq%3], user=seq%2?sender:receiver
    const t=performance.now()
    const reply=await user.request('sync',packet)
    latency.push(performance.now()-t)
    assert.ok(journal.has(check(reply,packet)))
  }
}))
const seconds=(performance.now()-started)/1000
latency.sort((a,b)=>a-b)
const a=await sender.request('state'), b=await receiver.request('state')
assert.equal(a.available,447925)
assert.equal(a.reserved,0)
assert.equal(b.available,552075)
assert.equal(a.transfers.length,3)
assert.equal(b.transfers.length,3)
assert.equal(a.available+b.available,1000000)
console.log('Three signed transfers, three recovered receipts, one conflict blocked, zero duplicate debits.')
console.log('Replays',latency.length,'workers 12, seconds',seconds.toFixed(2),'p50 ms',latency[499].toFixed(1),
  'p95 ms',latency[949].toFixed(1),'responses/s',(latency.length/seconds).toFixed(1))
await Promise.all([sender.logout(),receiver.logout(),alternate.logout()])
