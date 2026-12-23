import { lazy,Suspense,useState } from 'react'
import { createRoot } from 'react-dom/client'
import { ArrowUpRight,ArrowDown,ArrowRight,RotateCcw,WifiOff,Bluetooth,QrCode,Check,Wifi } from 'lucide-react'
import '@fontsource-variable/manrope'
import './style.css'

const Chrome=lazy(()=>import('./Chrome'))
const repo='https://github.com/abhishekpatil324/Offline-CBDC'
const gl=!!document.createElement('canvas').getContext('webgl2')
const steps=[
  [Wifi,'Online','A merchant requests ₹150. The customer has already reserved simulated offline funds.','Disconnect internet'],
  [WifiOff,'Offline','The gateway is unreachable. No earlier online attempt is pending. Both devices have enough allowance.','Send via Bluetooth'],
  [Bluetooth,'Merchant accepted','The merchant stored the transfer and created a receipt. Interrupt delivery before the customer receives it.','Drop acknowledgement'],
  [QrCode,'Payment uncertain','Keep the funds reserved. Read the merchant’s receipt over QR using the original purchase ID.','Recover via QR'],
  [Check,'Receipt recovered','The customer now has acknowledgement. The merchant still needs to synchronize.','Reconnect merchant'],
  [Check,'Settled once','One simulated debit and one credit. Retrying sync returns the same settlement.','Replay simulation']
] as const
function Demo(){
  const [step,set]=useState(0)
  const [id,identify]=useState(()=>crypto.randomUUID())
  const [Icon,title,body,action]=steps[step]
  const reset=()=>{identify(crypto.randomUUID());set(0)}
  return <section id="demo">
    <div><span className="caption">Interactive simulation</span><h2>One purchase.<br/>Two channels.</h2><p>Follow a ₹150 payment when the connection drops halfway through.</p></div>
    <article aria-live="polite">
      <div className="row"><Icon size={32}/><span>{step+1} / {steps.length}</span></div>
      <h3>{title}</h3><p>{body}</p>
      <code>Purchase · {id.slice(0,8)}</code>
      <div className="row"><button onClick={()=>step===5?reset():set(step+1)}>{action} <ArrowRight size={18}/></button>
      {step>0&&<button aria-label="Reset simulation" className="reset" onClick={reset}><RotateCcw size={19}/></button>}</div>
    </article>
  </section>
}
const topics=[
 ['Route a payment','Check the gateway and the purchase history. If an earlier attempt might still succeed, wait for an authoritative answer.'],
 ['Reserve offline funds','Bind an allowance to the customer device. Limit each purchase by both the customer’s remaining reserve and the terminal’s remaining budget.'],
 ['Recover a receipt','An interruption can hide an accepted payment. Reuse the original receipt over another channel without moving funds again.'],
 ['Reconcile the ledger','Commit both ledger entries together. A unique settlement reference lets the merchant safely retry synchronization.']
]
function App(){
  return <main>
    <header>
      <a className="logo" href="#home" aria-label="Relay home"><svg viewBox="0 0 54 32" width="43" fill="currentColor"><path d="M0 30 17 2h10L10 30zm16 0L33 2h10L26 30zm16 0 10-16 10 16z"/></svg>RELAY</a>
      <nav><a href="#demo">Demo</a><a href="#engineering">Engineering</a><a href="#research">Research</a></nav>
      <a href={repo} className="github">GitHub <ArrowUpRight size={17}/></a>
    </header>
    <div className="hero" id="home">
      <div className="art" aria-hidden="true">
      {gl?<Suspense fallback={<div className="ring"/>}><Chrome/></Suspense>:<div className="ring"/>}
      </div>
      <div className="copy"><h1>RELAY</h1><p>Payments that survive<br/>network failures.</p>
      <a className="primary" href="#demo">Try the simulation <ArrowRight size={20}/></a></div>
      <div className="baseline"><a href="#demo"><ArrowDown size={17}/> Scroll to explore</a><span>Offline-CBDC &nbsp; / &nbsp; Research prototype</span></div>
    </div>
    <Demo/>
    <section id="engineering"><h2>How it works</h2><div>{topics.map(([name,body],i)=><details key={name} open={i===0}><summary>{name}</summary><p>{body}</p></details>)}</div></section>
    <section id="research"><h2>Recovery lab</h2><div><p>Can switching channels resolve more uncertain payments without increasing duplicate debits? Compare four routing policies under matched synthetic failures.</p>
    <a href={repo+'/tree/main/docs/research'}>Read the research <ArrowUpRight size={18}/></a>
    <a href={repo+'#local-setup'}>Run Offline-CBDC locally <ArrowUpRight size={18}/></a></div></section>
    <footer>RELAY · Offline-CBDC &nbsp; / &nbsp; Simulation only. No real funds.</footer>
  </main>
}
createRoot(document.getElementById('root')!).render(<App/>)
