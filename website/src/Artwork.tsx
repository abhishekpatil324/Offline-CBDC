import { Plus, ArrowDownLeft, UserRound } from 'lucide-react'
import { recipients } from './wallet'

// Miniature merchant signs. Only the surrounding button supplies the accessible name.
export function Merchant({name}:{name:string}) {
  const i = recipients.findIndex(r => r === name)
  const artwork = [
    <g><path fill="#fff3da" d="M7 20h28v5c0 10-6 15-14 15S7 34 7 25z"/>
      <path fill="none" d="M35 22q11-1 7 6-2 4-9 4M6 41h32M16 15c5-4-5-5 0-10m7 10c6-5-4-5 0-11m6 11c4-3-2-4 0-8"/>
      <ellipse cx="21" cy="20" rx="14" ry="3" fill="#632d1c"/>
      <path fill="#e14b2b" stroke="none" d="M13 26h17q-2 10-8 10t-9-10"/></g>,
    <g><path d="M11 41V16h26v25z" fill="#fff7de"/><path d="M16 41V28h7v13m5-13h5v6h-5z" fill="#518780"/>
      <path d="M6 17l6-9h24l6 9v4q-4 5-9 0-5 5-9 0-5 5-9 0-5 5-9 0z" fill="#468776"/>
      <path d="M15 17l3-8h4l-1 8v4q-3 4-6 0zm11 0-1-8h4l3 8v4q-3 4-6 0z" fill="#fbf5d5" stroke="none"/><path d="M6 17h36M8 41h32" fill="none"/></g>,
    <g><path d="M16 34l-7 9m23-9 7 9M12 40h24" fill="none"/><rect x="10" y="6" width="28" height="30" rx="7" fill="#f5f4e5"/>
      <rect x="13" y="13" width="22" height="11" rx="2" fill="#579ac8"/><path d="M24 14v9M21 10h6"/>
      <path d="M12 28h24v3H12z" fill="#cc3525" stroke="none"/><circle cx="17" cy="30" r="2.4" fill="#fdde7a"/><circle cx="31" cy="30" r="2.4" fill="#fdde7a"/></g>,
    <g><path d="M6 13q11-3 18 3 9-6 18-3v25q-11-3-18 2-8-5-18-2z" fill="#bd5060"/>
      <path d="M9 9q10-2 15 4 6-6 15-4v26q-9-1-15 4-6-5-15-4z" fill="#fff8d9"/>
      <path fill="none" d="M24 13v25m-11-22 7 2m-7 3 7 2m-7 3 7 2m8-10 7-2m-7 7 7-2m-7 7 7-2"/></g>
  ]
  return <span aria-hidden="true" className={'sign sign'+i}>
    {i>=0?<svg viewBox="0 0 48 48" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinejoin="round" strokeLinecap="round">{artwork[i]}</svg>
      :name==='+'?<Plus/>:name===''?<ArrowDownLeft/>:<UserRound/>}
  </span>
}

// Engraved lines wrap the edge of the browser wallet in the selected metal.
export function Ridges(){
  return <svg className="ridges" aria-hidden="true" viewBox="0 0 500 300" preserveAspectRatio="none">
    <defs>
      <linearGradient id="foil" x1="0" y1="0" x2="0.8" y2="1">
        <stop stopColor="white" stopOpacity="0"/>
        <stop offset=".37" stopColor="white" stopOpacity=".74"/>
        <stop offset=".74" stopColor="white" stopOpacity=".04"/>
        <stop offset=".98" stopColor="white" stopOpacity=".56"/>
      </linearGradient>
    </defs>
    <g fill="none" stroke="url(#foil)" strokeWidth="1.6">
      {Array.from({length:48},(_,i)=><path key={i} d={
        'M '+(232+i*6)+' -5 C '+(481+i*1.2)+' 156 '+(148+i*7)+' 167 '+(245+i*6)+' 310'
      }/>)}
    </g>
  </svg>
}
