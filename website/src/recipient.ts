import {paise} from './wallet'

export const methodsToPay=['Scan & Pay','Mobile Number','UPI ID'] as const
export type Method=typeof methodsToPay[number]
export type Payee={method:Method,address:string,masked:string,amount?:string}

export function parsePayee(method:Method,input:string):Payee {
  let address=input.trim(),amount:string|undefined
  if(method==='Mobile Number'){
    address=address.replace(/[ -]/g,'').replace(/^\+91/,'')
    if(!/^[6-9]\d{9}$/.test(address))throw Error('Enter a 10-digit Indian mobile number.')
    return {method,address:'+91 '+address,masked:'Mobile •••• '+address.slice(-4)}
  }
  if(method==='Scan & Pay'){
    if(input.length>2048||!/^upi:\/\/pay\?/i.test(input)||input.includes('#'))throw Error('Choose a UPI payment QR code.')
    const params=new URLSearchParams(input.slice(10))
    if(['pa','cu','am'].some(k=>params.getAll(k).length>1)||params.get('cu')&&params.get('cu')!=='INR')
      throw Error('Ambiguous or unsupported payment QR.')
    address=params.get('pa')??''
    if(params.has('am')){
      amount=params.get('am')!
      if(!paise(amount))throw Error('The QR amount is invalid.')
    }
  }
  if(!/^[a-zA-Z0-9][a-zA-Z0-9._-]{1,63}@[a-zA-Z0-9][a-zA-Z0-9.-]{1,31}$/.test(address))
    throw Error('Enter a UPI ID such as name@bank.')
  const [name,handle]=address.split('@')
  return {method,address,masked:name.slice(0,2)+'•••@'+handle,amount}
}
