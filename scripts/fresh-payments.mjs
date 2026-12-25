// Each cycle spends an independent allowance. Keep the default lab issuance caps intact.
import assert from 'node:assert/strict'
import {randomUUID,createPublicKey,verify} from 'node:crypto'
import {enroll,hash,epoch} from './peer-fixture.mjs'

const workers=10
const actors=[]
const journals=new Set()
const latency=[]
try {
  for(let i=0;i<workers*2;i++)actors.push(await enroll())
  const root=createPublicKey({key:Buffer.from(actors[0].issuer,'base64url'),type:'spki',format:'der'})
  const start=performance.now()
  await Promise.all(Array.from({length:workers},async(_,i)=>{
    const a=actors[2*i],b=actors[2*i+1]
    // Each side sends six times, then remains at its original balance.
    for(let n=0;n<12;n++){
      const [sender,receiver]=n%2?[b,a]:[a,b]
      const id=randomUUID(),device=sender.device,paise=2500+i,purchase=randomUUID()
      const {grant}=await sender.request('holds',{id,device,paise,proof:sender.signed('L1',id,device,paise)})
      const request=receiver.signed('R1',purchase,paise,epoch(),receiver.certificate)
      const payment=sender.signed('P1',hash(request),epoch(),sender.certificate,grant)
      const receipt=receiver.signed('A1',hash(payment),epoch())
      const tick=performance.now()
      const result=await receiver.request('sync',{purchase,request,payment,receipt})
      latency.push(performance.now()-tick)
      const body=['S1',result.id,purchase,paise,hash(payment),hash(receipt)].join('.')
      assert.ok(result.proof.startsWith(body+'.'))
      assert.ok(verify('sha256',Buffer.from(body),root,Buffer.from(result.proof.split('.').at(-1),'base64url')))
      assert.equal(result.purchase,purchase)
      assert.equal(result.paise,paise)
      journals.add(result.id)
    }
  }))
  const seconds=(performance.now()-start)/1000
  assert.equal(journals.size,workers*12)
  for(const actor of actors) {
    const state=await actor.request('state')
    assert.equal(state.available,500000)
    assert.equal(state.reserved,0)
    assert.equal(state.transfers.length,12)
    assert.equal(state.policy.limit,0)
  }
  latency.sort((a,b)=>a-b)
  console.log(JSON.stringify({workers,newJournals:journals.size,roundTripSeconds:+seconds.toFixed(3),
    syncP50ms:+latency[Math.ceil(latency.length*.50)-1].toFixed(2),
    syncP95ms:+latency[Math.ceil(latency.length*.95)-1].toFixed(2),balancedAccounts:actors.length}))
} finally {
  await Promise.allSettled(actors.map(a=>a.logout()))
}
