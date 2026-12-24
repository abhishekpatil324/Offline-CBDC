import React,{useState} from 'react'
import {createRoot} from 'react-dom/client'
import {QueryClient,QueryClientProvider,useQuery} from '@tanstack/react-query'
import {ArrowUpRight,RefreshCw,LogOut} from 'lucide-react'
import '@fontsource-variable/manrope'
import mark from '../../website/public/relay.svg'
import './style.css'
import {CheckoutDesk} from './CheckoutDesk'
import {PeerMonitor} from './PeerMonitor'

type Payment={id:string,purchase:string,paise:number,state:string,channel:string,receipt:string|null,settlement:string|null,created_at:string}
type Snapshot={
  peerDevices:{id:string,revoked:boolean,expires:number}[],
  available:number,reserved:number,merchant:number,terminal:{remaining:number},
  grants:{id:string,remaining:number,expires:string}[],payments:Payment[],
  events:{intent:string,event:string,version:number,channel:string,occurred_at:string}[],
  journals:{id:string,purpose:string,source:string,destination:string,paise:number,reference:string}[]
}
const query=new QueryClient()
const eventName=(state:string)=>state.charAt(0)+state.slice(1).toLowerCase().replaceAll('_',' ')
const brand=<b className="wordmark"><img src={mark} width={34} alt=""/>RELAY <span>Operations</span></b>
const money=(n:number)=>'₹'+Math.floor(n/100).toLocaleString('en-IN')+'.'+String(n%100).padStart(2,'0')
async function api(path:string,token='',body?:unknown){
  const response=await fetch('/api/'+path,{method:body===undefined?'GET':'POST',
    headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},
    body:JSON.stringify(body)})
  const data=await response.json().catch(()=>null)
  if(!response.ok||!data) throw Error(data?.error||'Unable to reach the local RELAY service')
  return data
}
function Console({token,user,logout}:{token:string,user:string,logout:()=>void}){
  const {data,error,refetch}=useQuery<Snapshot>({queryKey:['snapshot',user],queryFn:()=>api('state',token),retry:false,refetchInterval:10000})
  const refreshAll=()=>Promise.all([refetch(),query.invalidateQueries({queryKey:['operations',user]})])
  const [busy,setBusy]=useState(false),[issue,setIssue]=useState('')
  const [selected,select]=useState(''),[filter,search]=useState('')
  const [revoking,review]=useState('')
  const [amount,price]=useState('150'),[channel,via]=useState('BLE')
  const active=data?.payments.find(p=>p.id===selected)??data?.payments[0]
  const pendingKey='relay.pending.'+user
  const [pending,setPending]=useState(()=>localStorage.getItem(pendingKey))
  async function execute(fn:()=>Promise<void>){
    setBusy(true);setIssue('')
    try {await fn();await refreshAll()}catch(e){setIssue((e as Error).message)}
    finally{setBusy(false)}
  }
  function submit(kind:'reserve'|'payments'){
    return execute(async()=>{
      const paise=Number(amount)*100
      if(!pending&&(!/^[1-9][0-9]{0,3}$/.test(amount)||!Number.isSafeInteger(paise))) throw Error('Enter whole rupees from 1 to 9999')
      const grant=data?.grants.find(g=>g.remaining>=paise&&Date.parse(g.expires)>Date.now())
      if(!pending&&kind==='payments'&&!grant)throw Error('Reserve enough funds in one active allowance first')
      const saved=pending??JSON.stringify({kind,body:kind==='reserve'
        ?{id:crypto.randomUUID(),device:crypto.randomUUID(),paise}
        :{purchase:crypto.randomUUID(),authorization:grant?.id,paise,channel}})
      localStorage.setItem(pendingKey,saved);setPending(saved)
      const op=JSON.parse(saved)
      const clear=()=>{localStorage.removeItem(pendingKey);setPending(null)}
      try{
        if(op.kind==='reserve')await api('devices/'+op.body.device,token,{})
        const id=await api(op.kind,token,op.body)
        if(op.kind==='payments')select(id)
        clear()
      }catch(e){
        if(['RESERVE_CAP','EXCEEDS_LIMIT','RISK_HOLD','AUTHORIZATION_INVALID','INVALID_INPUT'].includes((e as Error).message))clear()
        throw e
      }
    })
  }
  const command=(operation:string)=>execute(async()=>{
    if(active)await api('payments/'+active.id,token,{operation,channel:operation==='RECOVER'?(active.channel==='BLE'?'QR':'BLE'):active.channel})
  })
  return <>
    <header>{brand}<span>Local simulation · {user}</span>
    <button aria-label="Refresh" onClick={()=>void refreshAll()}><RefreshCw size={17}/></button>
    <button onClick={logout}><LogOut size={16}/> Sign out</button></header>
    {(issue||error)&&<p role="alert">{issue||error?.message}</p>}
    {!data&&!error&&<p>Loading ledger…</p>}
    {data&&<>
      <div className="metrics">{Object.entries({'Available':data.available,'Reserved':data.reserved,'Merchant settled':data.merchant,'Terminal headroom':data.terminal.remaining}).map(([k,v])=><div key={k}>{k}<strong>{money(v)}</strong></div>)}</div>
      <section className="lab"><div><h2>Payment lab</h2>
      <p>Reserve funds first, then send a simulated payment.</p></div>
      <fieldset disabled={busy}>
      {pending?<button onClick={()=>submit('payments')}>Retry saved request</button>:<>
      <label className="rupees">₹<input aria-label="Rupees" inputMode="numeric" value={amount} onChange={e=>price(e.target.value)}/></label>
      <button onClick={()=>submit('reserve')}>Reserve funds</button>
      <select aria-label="Channel" value={channel} onChange={e=>via(e.target.value)}><option>BLE</option><option>QR</option></select>
      <button className="primary" onClick={()=>submit('payments')}>Send payment <ArrowUpRight size={17}/></button></>}
      </fieldset></section>
      <div className="split"><section><h2>Purchases</h2>
      <input type="search" aria-label="Filter purchases" placeholder="Filter by ID, status or channel" value={filter} onChange={e=>search(e.target.value)}/>
      {!data.payments.length&&<p>Reserve funds and send your first payment.</p>}
      {data.payments.filter(p=>[p.id,p.purchase,p.state,p.channel].join(' ').toLowerCase().includes(filter.toLowerCase())).map(p=>
      <button className="transaction" key={p.id} aria-pressed={active?.id===p.id} onClick={()=>select(p.id)}>
        <code>{p.purchase.slice(0,8)}</code> {p.channel}<small>{p.state}</small><b>{money(p.paise)}</b>
      </button>)}</section>
      <section><h2>Intent timeline</h2>{active?<>
        <code>{active.id}</code>
        <ol>{data.events.filter(e=>e.intent===active.id).map(e=><li key={e.version} className={e.event}>{eventName(e.event)} · {e.channel}<small>{new Date(e.occurred_at).toLocaleTimeString()}</small></li>)}</ol>
        {active.receipt&&<code>Receipt {active.receipt}</code>}
        {active.settlement&&<code>Settlement {active.settlement}</code>}
        <fieldset disabled={busy}>
        {active.state==='TRANSMITTED'&&<><button onClick={()=>command('ACCEPT')}>Accept</button><button onClick={()=>command('ACCEPT_LOSE_ACK')}>Accept and lose ACK</button></>}
        {active.state==='UNCERTAIN'&&<button className="primary" onClick={()=>command('RECOVER')}>Recover via {active.channel==='BLE'?'QR':'BLE'}</button>}
        {['ACKNOWLEDGED','UNCERTAIN','SETTLED'].includes(active.state)&&<button onClick={()=>command('SYNC')}>{active.state==='SETTLED'?'Retry sync':'Sync merchant'}</button>}
        {active.state==='SETTLED'&&<button onClick={()=>command('REFUND')}>Simulate refund</button>}
        </fieldset>
      </>:<p>Select a purchase to inspect the evidence.</p>}</section></div>
      <PeerMonitor user={user} token={token} api={api} money={money} refresh={()=>void refetch()}/>
      {!!data.peerDevices?.length&&<section>
        <h2>Offline devices</h2>
        <p>Match the ID shown on the phone. Revocation blocks new settlements from that device and ends all your sessions.</p>
        {data.peerDevices.map(d=><div className="transaction" key={d.id}>
          <code>{d.id}</code><small>{d.revoked?'Revoked':'Certificate expires '+new Date(d.expires*1000).toLocaleDateString()}</small>
          {!d.revoked&&(revoking===d.id?<><button className="primary" disabled={busy} onClick={async()=>{
            setBusy(true)
            try {await api('peer/devices/'+d.id+'/revoke',token,{});logout()}
            catch(e){setIssue((e as Error).message)}
            finally{setBusy(false)}
          }}>Confirm revocation</button><button onClick={()=>review('')}>Cancel</button></>:
          <button onClick={()=>review(d.id)}>Revoke device</button>)}
        </div>)}
        {data.journals.filter(j=>j.purpose==='PEER_SEND'||j.purpose==='PEER_RECEIVE').map(j=>
          <div className="transaction" key={j.id}><code>Purchase {j.reference}</code>
            <small>{j.purpose==='PEER_SEND'?'Sent':'Received'} · {money(j.paise)}</small><code>Journal {j.id}</code></div>)}
      </section>}
      <h2>Ledger journals</h2>
      <div className="scroll"><table><thead><tr><th>Journal</th><th>Purpose</th><th>From</th><th>To</th><th>Amount</th></tr></thead>
      <tbody>{data.journals.map(j=><tr key={j.id}><td>{j.id.slice(0,8)}</td><td>{j.purpose}</td><td>{j.source}</td><td>{j.destination}</td><td>{money(j.paise)}</td></tr>)}</tbody></table></div>
    </>}
  </>
}
function App(){
  const mode=useQuery<{mode:string}>({queryKey:['mode'],queryFn:()=>api('mode'),retry:false,staleTime:Infinity})
  const test=mode.data?.mode==='RAZORPAY_TEST'
  const [token,set]=useState(''),[user,name]=useState(''),[issue,report]=useState(''),[busy,block]=useState(false)
  async function sign(e:React.FormEvent<HTMLFormElement>){
    e.preventDefault()
    const form=new FormData(e.currentTarget)
    const action=(e.nativeEvent as SubmitEvent).submitter as HTMLButtonElement
    block(true);report('')
    try{set((await api(action.value,'',{username:user,password:form.get('password')})).token)}
    catch(e){report((e as Error).message)}finally{block(false)}
  }
  const logout=()=>{
    void api('logout',token,{}).catch((e:Error)=>{
      if(e.message!=='SIGN_IN')report('Signed out locally. Could not confirm session removal on the server.')
    })
    query.clear();set('');name('');report('')
  }
  if(mode.isPending)return <p>Checking local service…</p>
  if(!test&&mode.data?.mode!=='SIMULATION')return <form onSubmit={e=>{e.preventDefault();mode.refetch()}}>{brand}
    <p role="alert">Start the RELAY API on this computer, then try again.</p><button>Reconnect</button></form>
  if(token)return test?<CheckoutDesk {...{token,user,logout,api,brand,money}}/>:<Console {...{token,user,logout}}/>
  return <form onSubmit={sign}>{brand}<h1>{test?'Razorpay Test Mode':'Simulation console'}</h1>
    <p>{test?'Use a separate local test account and fictional details. No real funds move.':'Local test accounts only. Use a disposable password. Each account has a separate synthetic ledger.'}</p>
    <label>Username<input value={user} onChange={e=>name(e.target.value)} required pattern="[a-z0-9_]{3,40}" placeholder="Lowercase letters, numbers or _"/></label>
    <label>Password<input type="password" name="password" required minLength={12} maxLength={64} placeholder="12–64 printable ASCII characters"/></label>
    <fieldset disabled={busy}><button className="primary" value="login">Sign in</button><button value="register">Create account</button></fieldset>
    {issue&&<p role="alert">{issue}</p>}</form>
}
createRoot(document.getElementById('root')!).render(<QueryClientProvider client={query}><App/></QueryClientProvider>)
