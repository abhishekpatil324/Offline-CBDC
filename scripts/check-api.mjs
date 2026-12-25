import assert from 'node:assert/strict'
import {mkdir,writeFile} from 'node:fs/promises'
const base='http://127.0.0.1:8080'
async function get(path){
  const response=await fetch(base+path,{redirect:'error',signal:AbortSignal.timeout(15000)})
  assert.equal(response.status,200)
  return response.json()
}
assert.equal((await get('/api/mode')).mode,'SIMULATION')
const schema=await get('/v3/api-docs')
assert.ok(schema.openapi.startsWith('3.'))
const operations={
  '/api/mobile/register':'post','/api/mobile/login':'post','/api/mobile/state':'get',
  '/api/mobile/recipient':'post','/api/mobile/transfers':'post',
  '/api/peer/sync':'post','/api/peer/holds':'post','/api/peer/purchases/{purchase}':'get',
  '/api/peer/devices/{id}/rotate':'post','/api/peer/devices/{id}/revoke':'post',
  '/api/peer/operations':'get','/api/peer/devices/{id}/checkpoint':'post'
}
for(const [path,method] of Object.entries(operations))assert.ok(schema.paths[path]?.[method],path)
assert.ok(!Object.keys(schema.paths).some(path=>path.includes('/checkout')))
assert.equal((await fetch(base+'/api/peer/operations',{redirect:'error'})).status,401)
assert.equal((await fetch(base+'/api/mobile/state',{redirect:'error'})).status,401)
await mkdir('backend/target',{recursive:true})
await writeFile('backend/target/simulation-openapi.json',JSON.stringify(schema,null,2)+'\n')
console.log(Object.keys(schema.paths).length,'simulation routes documented. Guest access to Operations rejected.')
