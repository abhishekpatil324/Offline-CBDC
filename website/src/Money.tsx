import {useState} from 'react'
import {Check, CircleAlert, Clock3, Undo2} from 'lucide-react'
import {available, format, remaining, type Entry, type Wallet} from './wallet'
import './money.css'

// A pocket and two overlapping inserts. No real currency artwork or identifiers.
export function Purse(){
  return <span className="purse" aria-hidden="true">
    <span className="wallet-back"/>
    <span className="insert slip">₹</span>
    <span className="insert foil">RELAY</span>
    <span className="wallet-front"><i/></span>
  </span>
}

export function BalanceSheet({wallet,show,toggle,open}:{
  wallet:Wallet;show:boolean;toggle:()=>void;open:(id:string)=>void
}){
  const held=wallet.entries.filter(item=>item.phase!=='settled')
  const amount=(value:number)=>show?format(value,true):'••••'
  return <div className="breakdown">
    <Purse/>
    <h3>{amount(available(wallet))}</h3>
    <button className="toggle-amounts" onClick={toggle}>{show?'Hide amounts':'Show amounts'}</button>
    <dl>
      <dt>Available offline</dt><dd>{amount(remaining(wallet))}</dd>
      <dt>On hold</dt><dd>{amount(held.reduce((sum,e)=>sum+e.amount,0))}</dd>
    </dl>
    <p>Offline spending comes out of your available balance. Funds on hold have already been deducted.</p>
    {held.map(e=><button key={e.id} className="choice" onClick={()=>open(e.id)}>
      {e.phase==='uncertain'?<CircleAlert/>:<Clock3/>}
      <span>{e.recipient}<small>{e.phase==='uncertain'?'Recover receipt':'Pending settlement'}</small></span>
      <strong>{amount(e.amount)}</strong>
    </button>)}
  </div>
}

const denominations=[50,100,200,500]
export function CashCounter({maximum,show,onUse}:{maximum:number;show:boolean;onUse:(value:string)=>void}){
  const [stack,change]=useState<number[]>([])
  const total=stack.reduce((sum,n)=>sum+n,0)
  return <div className="cash">
    <p>Tap a note to add it to the amount. {show&&<>You can use up to {format(maximum)}.</>}</p>
    <div className="cash-sum">
      <output aria-label="Cash total" aria-live="polite">{format(total*100)}</output>
      <button disabled={!stack.length} onClick={()=>change(s=>s.slice(0,-1))}><Undo2 size={18}/> Undo</button>
    </div>
    <div className="notes">
      {denominations.map(value=>{
        const count=stack.filter(n=>n===value).length
        return <button className={'note n'+value} key={value} aria-label={'Add '+format(value*100)+' note'}
          disabled={(value+total)*100>maximum} onClick={()=>change(s=>[...s,value])}>
          <span>RELAY</span><b>₹{value}</b><small>DEMO</small>
          <svg viewBox="-60 -60 120 120" fill="none" stroke="currentColor" strokeWidth=".75" aria-hidden="true">
            {Array.from({length:28},(_,i)=><ellipse key={i} rx="18" ry="53" transform={'rotate('+i*180/28+')'}/>)}
          </svg>
          {count>0&&<em key={count}>×{count}</em>}
        </button>
      })}
    </div>
    {maximum<5000&&<p>No note fits the available amount. Close this window to type a smaller amount.</p>}
    <button className="primary" disabled={!total||total*100>maximum} onClick={()=>onUse(String(total))}>
      {total?'Use '+format(total*100):'Choose notes'}
    </button>
  </div>
}

// Infer only stages the stored receipt actually attests to.
export function TransferPath({entry}:{entry:Entry}){
  if(entry.channel==='Deposit')return null
  const missing=entry.phase==='uncertain'
  const settled=entry.phase==='settled'
  const stages=[
    {label:entry.channel==='Online'?'Sent':'Reserved',done:true},
    {label:missing?'Missing receipt':entry.recoveredVia?'Recovered':'Receipt saved',done:!missing},
    {label:settled?'Settled':missing?'On hold':'Awaiting sync',done:settled}
  ]
  return <ol className="journey" aria-label="Transfer progress">
    {stages.map(({label,done},index)=><li key={label} className={done?'reached':''}>
      <span>{done?<Check/>:missing&&index===1?<CircleAlert/>:<Clock3/>}</span>
      {label}
    </li>)}
  </ol>
}
