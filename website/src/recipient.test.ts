import {it,expect} from 'vitest'
import {parsePayee} from './recipient'

it('normalises an Indian number and retains only a masked label for activity',()=>{
  expect(parsePayee('Mobile Number','+91 90000-00001').masked).toBe('Mobile •••• 0001')
  for(const bad of ['1234','+1 9000000001','9000000001x'])expect(()=>parsePayee('Mobile Number',bad)).toThrow()
})
it('rejects invalid payment identifiers and ambiguous QRs',()=>{
  for(const bad of ['http://pay','name','name@','name@@bank','name@bank\u202e'])expect(()=>parsePayee('UPI ID',bad)).toThrow()
  for(const bad of ['&pa=other@demo','&cu=USD','&am=0','&am=5&am=7','&am=1e4'])
    expect(()=>parsePayee('Scan & Pay','upi://pay?pa=sample@demo'+bad)).toThrow()
})
