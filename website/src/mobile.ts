import {parsePayee} from './recipient'

export type Session={token:string;alias:string}
export type Source='AVAILABLE'|'OFFLINE'
export type Transfer={purchase:string;action:'LOAD'|'RETURN'|'SEND';source:Source;paise:number;mobile?:string}
export type Receipt={journal:string;purchase:string;paise:number}
export type Activity={id:string;purchase:string;paise:number;posted_at:string;kind:'LOAD'|'RETURN'|'SENT'|'RECEIVED';full_name:string;digits:string;source:Source}
export type Account={name:string;mobile:string;available:number;offline:number;reserved:number;entries:Activity[]}

export function mobileNumber(input:string){
  if(input.length>18)throw Error('Enter a 10-digit Indian mobile number.')
  return parsePayee('Mobile Number',input).address.slice(4)
}
export function fullName(input:string){
  const value=input.normalize('NFC').trim().replace(/ +/g,' ')
  if([...value].length>80 || (value.match(/\p{L}/gu)?.length??0)<2 ||
    !/^\p{L}[\p{M}\p{L}]*(?:[ .’'-]\p{L}[\p{M}\p{L}]*)*$/u.test(value))
    throw Error('Enter a name with 2–80 characters and no numbers.')
  return value
}
export function validatePassword(password:string,mobile:string){
  if(!/^[ -~]{12,64}$/.test(password)||!/[A-Za-z]/.test(password)||!/[0-9]/.test(password)||password.includes(mobile))
    throw Error('Use 12–64 characters with a letter and a number. Leave out your mobile number.')
}
const messages:Record<string,string>={
  MOBILE_NOT_REGISTERED:'Mobile number not registered.',
  MOBILE_TAKEN:'This mobile number is already registered. Sign in instead.',
  RECIPIENT_SIGNED_OUT:'The recipient is signed out. Ask them to sign in before you send.',
  SELF_TRANSFER:'Enter another person’s mobile number.',
  INVALID_MOBILE:'Enter a 10-digit Indian mobile number.',
  INVALID_NAME:'Enter a valid name.',
  INVALID_PASSWORD:'Choose a password with 12–64 characters, a letter and a number.',
  BAD_LOGIN:'Check your mobile number and password.',
  INSUFFICIENT_FUNDS:'This balance is too low. Try a smaller amount.',
  RESERVE_CAP:'Your offline wallet and reserved funds together cannot exceed ₹2,000.',
  RISK_HOLD:'This account needs review before you can send money.',
  SLOW_DOWN:'Too many requests. Please wait a minute.',
  SIGN_IN:'Your session expired. Sign in again.',
  KEY_REUSED:'This payment reference has different details. Check your activity.',
  INVALID_INPUT:'Check your entries and try again.'
}
export class Refused extends Error {
  constructor(readonly code:string,readonly status:number){
    super(messages[code]??'This action is unavailable. Check your account and try again.')
  }
}

export async function request<T>(path:string,session?:Session,body?:unknown):Promise<T>{
  const headers:Record<string,string>={}
  if(session)headers.Authorization='Bearer '+session.token
  if(body!==undefined)headers['Content-Type']='application/json'
  const controller=new AbortController()
  const timer=setTimeout(()=>controller.abort(),15000)
  try{
    const res=await fetch('/api/'+path,{method:body===undefined?'GET':'POST',headers,
      redirect:'error',cache:'no-store',credentials:'omit',signal:controller.signal,body:JSON.stringify(body)})
    const reply=await res.json()
    if(res.status>=500) throw Error()
    if(!res.ok)throw new Refused(reply.error,res.status)
    return reply as T
  }catch(error){
    if(error instanceof Refused)throw error
    throw Error('Unable to reach RELAY. Check the local connection and try again.')
  }finally{clearTimeout(timer)}
}
