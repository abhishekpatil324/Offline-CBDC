import { describe,expect,it } from 'vitest'
import { available,format,openWallet,paise,remaining,transition,type Command } from './wallet'

const send = {type:'send',id:'purchase-one',amount:15000,recipient:'Test merchant',
  channel:'Bluetooth',interrupt:true} as const
const online = {type:'connect',online:true} as const
const offline = () => transition(openWallet(),{type:'connect',online:false})

describe('local simulation',()=>{
  it('parses whole and fractional rupees without binary rounding',()=>{
    expect(paise('0.01')).toBe(1)
    expect(paise('9.1')).toBe(910)
    expect(format(paise('1000.01'))).toBe('₹1,000.01')
    for(const invalid of ['1.005','15e2','-0.99',' ','3,000','10000000','NaN'])
      expect(paise(invalid)).toBe(0)
  })
  it('cannot spend held funds or issue the same purchase twice',()=>{
    const held=transition(offline(),send)
    expect(available(held)).toBe(485000)
    expect(remaining(held)).toBe(35000)
    expect(transition(held,send)).toBe(held)
    expect(()=>transition(held,{...send,amount:20000})).toThrow('already used')
    expect(()=>transition(held,{...send,id:'new'})).toThrow('Recover')
    const connected=transition(held,online)
    expect(connected.entries[0].phase).toBe('uncertain')
    const recover:Command={type:'recover',id:send.id}
    const result=transition(connected,recover)
    expect(transition(result,recover)).toBe(result)
    expect(transition(result,send)).toBe(result)
    expect(remaining(result)).toBe(50000)
    expect(available(result)).toBe(485000)
  })
  it('holds the offline cap until a receipt settles',()=>{
    const w=transition(offline(),{...send,interrupt:false,amount:50000})
    expect(()=>transition(w,{...send,id:'new'})).toThrow('allowance')
    expect(()=>transition(w,{type:'fund',id:'top-up',amount:100})).toThrow('Reconnect')
    expect(transition(w,online).entries[0].phase).toBe('settled')
  })
  it('rejects unexpected channels, nonpositive paise and overdraw',()=>{
    expect(()=>transition(openWallet(),send)).toThrow('Connection')
    for(const amount of [0,-1,NaN,.01,500001])
      expect(()=>transition(openWallet(),{...send,channel:'Online',amount})).toThrow()
  })
})
