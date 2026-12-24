import {ArrowDownLeft,UserRound} from 'lucide-react'

export function Merchant({name}:{name:string}) {
  return <span aria-hidden="true" className="sign sign-1">{name?<UserRound/>:<ArrowDownLeft/>}</span>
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
