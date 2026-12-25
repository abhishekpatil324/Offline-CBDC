import {it,expect} from 'vitest'
import {mobileNumber,fullName,validatePassword} from './mobile'

it('normalizes Indian mobile numbers without accepting another country code',()=>{
  expect(mobileNumber('+91 87654-32109')).toBe('8765432109')
  for(const invalid of ['+44 8765432109','1234567890','999999','9e00000000','98765432100'])
    expect(()=>mobileNumber(invalid)).toThrow()
})
it('keeps Unicode names and rejects numbers or markup',()=>{
  expect(fullName('  मीरा   देशमुख ')).toBe('मीरा देशमुख')
  expect(fullName('Jo-Anne O’Neil')).toBe('Jo-Anne O’Neil')
  for(const invalid of ['1','M','Test123','<Test>','a'.repeat(81)])
    expect(()=>fullName(invalid)).toThrow()
})
it('checks password length and excludes the mobile number',()=>{
  const mobile='8765432109'
  expect(()=>validatePassword('Example '+crypto.randomUUID(),mobile)).not.toThrow()
  for(const invalid of ['pass1','a'.repeat(20),'123456789012','Name'+mobile,'aa2'.repeat(22)])
    expect(()=>validatePassword(invalid,mobile)).toThrow()
})
