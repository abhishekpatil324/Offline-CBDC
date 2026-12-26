// Synthetic accounts only. The shared fixture uses loopback and refuses redirects.
import assert from 'node:assert/strict'
import {randomUUID,verify,createPublicKey} from 'node:crypto'
import {enroll,hash,epoch} from './peer-fixture.mjs'
const mobile=process.env.RELAY_MOBILE_LAB==='true'
const sender=await enroll({mobile,fund:mobile?85000:0}), receiver=await enroll({mobile}), alternate=await enroll({mobile})
if(mobile)console.log('Using signed mobile requests and a funded offline wallet.')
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
function exchange(to,grant,paise,purchase=randomUUID()){
  const request=restart(mobile?to.signed('R2',purchase,paise,epoch(),to.certificate,to.mobileProof)
    :to.signed('R1',purchase,paise,epoch(),to.certificate))
  const payment=restart(sender.signed('P1',hash(request),epoch(),sender.certificate,grant))
  const receipt=restart(to.signed('A1',hash(payment),epoch()))
  return restart({purchase,request,payment,receipt})
}
const queue=[exchange(receiver,grants[0],32000),exchange(receiver,grants[1],15075),exchange(receiver,grants[2],5000)]
const disputed=exchange(alternate,grants[0],12000)
const reusedId=exchange(alternate,grants[0],32000,queue[0].purchase)
const resigned={...queue[0],receipt:receiver.signed('A1',hash(queue[0].payment),epoch())}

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
assert.equal((await sender.request('sync',resigned,409)).error,'CONFLICTING_EVIDENCE')
const policy=(await sender.request('state')).policy
if(mobile)assert.equal(policy.reason,'OFFLINE_WALLET')
else assert.ok(policy.limit>0)
assert.equal((await sender.request('sync',reusedId,409)).error,'GRANT_ALREADY_SPENT')
assert.equal((await alternate.request('sync',disputed,409)).error,'GRANT_ALREADY_SPENT')
assert.equal((await alternate.request('state')).policy.reason,mobile?'OFFLINE_WALLET':'STANDARD')
assert.equal((await alternate.request('purchases/'+reusedId.purchase,undefined,409)).error,'NOT_SETTLED')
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
console.log('Three signed transfers, three recovered receipts, two conflicts blocked, zero duplicate debits.')
console.log('Replays',latency.length,'workers 12, seconds',seconds.toFixed(2),'p50 ms',latency[499].toFixed(1),
  'p95 ms',latency[949].toFixed(1),'responses/s',(latency.length/seconds).toFixed(1))
await Promise.all([sender.logout(),receiver.logout(),alternate.logout()])
