import {useState} from 'react'
import {useQuery} from '@tanstack/react-query'
import './peer.css'

type Event={id:number,kind:string,reference:string|null,happened:string,duration_ms:number|null,pending:boolean}
type Hold={id:string,device:string,paise:number,expires:number,expired:boolean,closable:boolean}
type Monitor={
  policy:{limit:number,active:number,recent:number,reason:string},strict:boolean,
  devices:{id:string,assurance:string,revoked:boolean,expires:number}[],
  timeline:Event[],holds:Hold[],integrity:{journals:number,invalid:number},
  settlements:{purchase:string,id:string,posted_at:string,paise:number,incoming:boolean}[]
}
type Props={user:string,token:string,api:(path:string,token:string,body?:unknown)=>Promise<any>,
  money:(n:number)=>string,refresh:()=>void}
type Action={path:string,label:string,explain:string}
const describe=(name:string)=>name.charAt(0)+name.slice(1).toLowerCase().replaceAll('_',' ')
const when=(value:number|string)=>new Date(typeof value==='number'?value*1000:value).toLocaleString('en-IN')

function Latency({events}:{events:Event[]}) {
  const samples=events.filter(e=>e.duration_ms!==null).sort((a,b)=>a.id-b.id).slice(-24)
  if(!samples.length)return <p>Waiting for a signed payment to settle.</p>
  const values=samples.map(e=>e.duration_ms!).sort((a,b)=>a-b)
  const max=Math.max(1,values[values.length-1])
  return <figure>
    <figcaption>Settlement processing · {values.length} samples · p95 {values[Math.ceil(values.length*.95)-1]} ms</figcaption>
    <div className="timings" aria-label="Server processing times, oldest first">
      {samples.map(e=><span key={e.id} style={{height:Math.max(3,100*e.duration_ms!/max)+'%'}}
        title={when(e.happened)+' · '+e.duration_ms+' ms'}/>)}
    </div><small>Oldest to newest · Server time before commit, excluding transport</small>
  </figure>
}

export function PeerMonitor({user,token,api,money,refresh}:Props) {
  const [action,select]=useState<Action>()
  const [busy,setBusy]=useState(false)
  const [notice,report]=useState('')
  const [filter,search]=useState('')
  const {data,error,refetch,dataUpdatedAt}=useQuery<Monitor>({queryKey:['operations',user],
    queryFn:()=>api('peer/operations',token),retry:false,refetchInterval:10000})
  if(!data)return <p role="status">{error?'Offline monitoring unavailable. Sign in again or refresh.':'Reading offline activity…'}</p>
  const alerts=data.timeline.filter(e=>e.pending)
  const disputed=(ref:string)=>data.timeline.some(e=>e.kind==='DISPUTE'&&e.reference===ref)
  const dispute=(ref:string)=>select({path:'disputes/'+ref,label:'Flag for review',
    explain:'Flag '+ref+' for review. This records a case without changing its balance.'})
  async function confirm(){
    if(!action||busy)return
    setBusy(true)
    try{
      await api('peer/'+action.path,token,{})
      report(action.label+' recorded.')
      select(undefined)
      refresh()
      await refetch()
    }catch(e){report((e as Error).message)}
    finally{setBusy(false)}
  }
  const events=data.timeline.filter(e=>(e.kind+' '+(e.reference??'')).toLowerCase().includes(filter.toLowerCase().replaceAll(' ','_')))
  return <section className="peer-monitor" aria-labelledby="monitor-title">
    <div className="monitor-heading">
      <h2 id="monitor-title">Offline activity</h2>
      <small>{error?'Refresh failed · Showing last snapshot':'Updated '+new Date(dataUpdatedAt).toLocaleTimeString()}</small>
      <button onClick={()=>{refetch();refresh()}}>Refresh activity</button>
    </div>
    <p>{data.integrity.journals} journals checked · <strong className={data.integrity.invalid?'attention':'verified'}>
      {data.integrity.invalid?data.integrity.invalid+' ledger exceptions':'Balanced'}</strong>
      {' · '+data.holds.length} open holds · {money(data.holds.reduce((s,h)=>s+h.paise,0))} reserved for offline use
    </p>
    {action&&<div role="alertdialog" aria-label="Confirm review action" className="decision">
      <p>{action.explain}</p>
      <button disabled={busy} className="primary" onClick={confirm}>Confirm</button>
      <button disabled={busy} onClick={()=>select(undefined)}>Cancel</button>
    </div>}
    {notice&&<p role="status">{notice}</p>}
    {!!alerts.length&&<><h3 className="attention">Needs review · {alerts.length}</h3>
      {alerts.map(e=><div className="monitor-line" key={e.id}><strong>{describe(e.kind)}</strong>
      <code>{e.reference??'Enrollment'}</code><small>{when(e.happened)}</small>
      <button disabled={busy} onClick={()=>select({path:'reviews/'+e.id+'/ack',label:'Acknowledgment',
        explain:'Acknowledge '+describe(e.kind)+' after checking the original evidence. This can clear a policy pause. No ledger entries change.'})}>Acknowledge</button></div>)}</>}
    <div className="monitor-pair">
      <div><h3>Next reservation</h3><strong className="maximum">{money(data.policy.limit)}</strong>
        <p>{describe(data.policy.reason)} · {data.policy.recent} issued in the last 10 minutes</p>
        <small>Only server-visible holds and claims appear here. Offline receipts stay on the phones until sync.</small>
      </div>
      <div><h3>Device trust</h3><small>{data.strict?'Hardware evidence required':'Simulation keys allowed · No hardware assurance for lab keys'}</small>
        {data.devices.length===0?<p>No enrolled devices.</p>:data.devices.map(d=><p key={d.id}>
          <strong>{d.revoked?'Revoked':d.assurance==='LAB'?'Unattested':d.assurance}</strong> · {d.id.slice(0,8)} · Expires {when(d.expires)}</p>)}
      </div>
    </div>
    {data.holds.length>0&&<><h3>Outstanding allowances</h3>
      {data.holds.map(h=><div className="monitor-line" key={h.id}>
        <strong>{money(h.paise)}</strong><code>{h.id}</code>
        <small>{h.expired?'Expired':'Expires'} {when(h.expires)}</small>
        {!disputed(h.id)&&<button disabled={busy} onClick={()=>dispute(h.id)}>Flag hold</button>}
        {h.closable&&<button disabled={busy} onClick={()=>select({path:'holds/'+h.id+'/close',label:'Closure',
          explain:'Close '+h.id+' and return '+money(h.paise)+' to available funds. Late claims against this grant cannot settle. Check both phones first.'})}>Review release</button>}
      </div>)}</>}
    {!!data.settlements.length&&<details><summary>Confirmed transfers · latest {data.settlements.length}</summary>
      {data.settlements.map(s=><div className="monitor-line" key={s.id}>
        <strong>{s.incoming?'Received':'Sent'} {money(s.paise)}</strong>
        <code>{s.purchase}</code><small>{when(s.posted_at)}</small>
        {!disputed(s.purchase)&&<button disabled={busy} onClick={()=>dispute(s.purchase)}>Flag transfer</button>}
      </div>)}</details>}
    <details><summary>Security timeline and performance</summary>
      <Latency events={data.timeline}/>
      <input type="search" aria-label="Filter security events" placeholder="Find an event or ID" value={filter} onChange={e=>search(e.target.value)}/>
      {!events.length&&<p>No matching events in the latest snapshot.</p>}
      {events.map(e=><div className="monitor-line" key={e.id}><strong>{describe(e.kind)}</strong>
        <code>{e.reference}</code><small>{when(e.happened)}{e.duration_ms===null?'':' · '+e.duration_ms+' ms'}</small>
      </div>)}
    </details>
  </section>
}
