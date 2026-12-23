import {useRef,useState,type ReactNode} from 'react'
import {useQuery} from '@tanstack/react-query'
import {ArrowUpRight,Check,LogOut,RefreshCw,ShieldCheck} from 'lucide-react'
import './checkout.css'

type Order={purchase:string,paise:number,state:string,orderId:string|null,paymentId:string|null,
  refundId:string|null,createdAt:string,version:number}
type Desk={orders:Order[],keyId:string}
type Evidence={state:string,recorded_at:string}
type Result={status:string,settlementId:string|null,netPaise:number|null}
type Props={token:string,user:string,logout:()=>void,brand:ReactNode,money:(paise:number)=>string,
  api:(path:string,token:string,body?:unknown)=>Promise<any>}
type Proof={razorpay_order_id:string,razorpay_payment_id:string,razorpay_signature:string}
type CheckoutSDK=new (options:Record<string,unknown>)=>{open:()=>void}
declare global {interface Window { Razorpay?: CheckoutSDK }}

const status:Record<string,string>={
  CREATING:'Looking for order', READY:'Ready to pay', ATTEMPTED:'Checking payment',
  FAILED:'Attempt failed', AUTHORIZED:'Awaiting capture', CAPTURED:'Captured',
  REFUND_PENDING:'Refund pending',REFUND_FAILED:'Refund failed',REFUNDED:'Refunded',REVIEW:'Needs review',
  MISMATCH:'Amount mismatch',NO_MATCH:'No match for this date',UNSETTLED:'Unsettled',
  MATCHED:'Test report matched',INCOMPLETE:'Report too large to confirm'
}
const messages:Record<string,string>={
  PROVIDER_UNAVAILABLE:'Razorpay did not confirm this request. Check the same order again.',
  SIGN_IN:'Session expired. Sign in again to recover your orders.',
  INVALID_SIGNATURE:'Signature check failed. Use Check status to retrieve the original payment.',
  PROVIDER_MISMATCH:'Razorpay returned inconsistent details. Review this order before continuing.',
  REFRESH_REQUIRED:'This order changed. Check its current status before continuing.',
  KEY_REUSED:'The saved amount differs from the original order. Check the original purchase.'
}
const dateTime=(s:string)=>new Date(s).toLocaleString('en-IN',{day:'numeric',month:'short',hour:'numeric',minute:'2-digit'})
function amount(text:string){
  if(!/^\d{1,5}(\.\d{1,2})?$/.test(text))return 0
  const [whole,fraction='']=text.split('.')
  const n=Number(whole)*100+Number(fraction.padEnd(2,'0'))
  return n>=100&&n<=1000000?n:0
}
async function sdk(){
  if(!window.Razorpay)await new Promise<void>((resolve,reject)=>{
    const script=document.createElement('script')
    script.src='https://checkout.razorpay.com/v1/checkout.js'
    script.onload=()=>resolve()
    script.onerror=()=>{script.remove();reject(Error('Could not load Razorpay checkout. Your order is saved.'))}
    document.head.appendChild(script)
  })
  if(!window.Razorpay)throw Error('Checkout is unavailable.')
  return window.Razorpay
}

export function CheckoutDesk({token,user,logout,api,brand,money}:Props){
  const call=(path='',body?:unknown)=>api('checkout'+path,token,body)
  const {data,error,refetch}=useQuery<Desk>({queryKey:['test-orders',user],queryFn:()=>call(),retry:false})
  const saved='relay.test.request.'+user
  const [draft,setDraft]=useState(()=>localStorage.getItem(saved))
  const [price,setPrice]=useState('150'),[selected,select]=useState('')
  const [busy,block]=useState(false),[issue,report]=useState(''),[confirm,ask]=useState(false)
  const [result,setResult]=useState<Result>()
  const [day,setDay]=useState(()=>new Intl.DateTimeFormat('sv-SE',{timeZone:'Asia/Kolkata'}).format(new Date()))
  const lock=useRef(false)
  const active=data?.orders.find(o=>o.purchase===selected)??data?.orders[0]
  const path='/'+active?.purchase
  const history=useQuery<Evidence[]>({queryKey:['events',user,active?.purchase,active?.version],
    queryFn:()=>call(path+'/events'),enabled:!!active,retry:false})

  function choose(id:string){
    select(id);ask(false);setResult(undefined);report('')
  }
  async function run(action:()=>Promise<void>){
    if(lock.current)return
    lock.current=true;block(true);report('');ask(false)
    try{await action()}
    catch(e){const message=(e as Error).message;report(messages[message]??message)}
    finally{await refetch();lock.current=false;block(false)}
  }
  function create(){
    return run(async()=>{
      const pending=draft??JSON.stringify({purchase:crypto.randomUUID(),paise:amount(price)})
      localStorage.setItem(saved,pending);setDraft(pending)
      const request=JSON.parse(pending)
      const order:Order=await call('',request)
      localStorage.removeItem(saved);setDraft(null);choose(order.purchase)
      if(order.state==='CREATING')await call('/'+order.purchase+'/refresh',{})
    })
  }
  async function open(){
    const key=data?.keyId
    if(!active||!key?.match(/^rzp_test_[A-Za-z0-9]+$/))throw Error('Test checkout is unavailable.')
    const current:Order=await call(path+'/refresh',{})
    if(current.state!=='READY'||!current.orderId||current.orderId!==active.orderId||current.paise!==active.paise)return
    const Razorpay=await sdk()
    const proof=await new Promise<Proof|undefined>(resolve=>{
      const instance=new Razorpay({key,amount:current.paise,currency:'INR',order_id:current.orderId,
        name:'RELAY Test',description:'Test purchase · No real funds',theme:{color:'#135651'},
        retry:{enabled:false},handler:resolve,modal:{ondismiss:()=>resolve(undefined)}})
      instance.open()
    })
    if(!proof){await call(path+'/refresh',{});return}
    if(proof.razorpay_order_id!==current.orderId)throw Error('Unexpected order. Check the saved payment.')
    await call(path+'/verify',{paymentId:proof.razorpay_payment_id,signature:proof.razorpay_signature})
  }
  const problem=issue||error?.message||history.error?.message
  return <main className="desk">
    <header>{brand}<span>{user}</span>
      <button aria-label="Reload orders" disabled={busy} onClick={()=>run(async()=>{})}><RefreshCw size={16}/></button>
      <button onClick={logout} disabled={busy}><LogOut size={16}/> Sign out</button></header>
    <div className="testTitle"><div><small>RAZORPAY TEST MODE</small><h1>Merchant checkout</h1></div>
      <p><ShieldCheck size={18}/> Test orders only. No money moves.</p></div>
    {problem&&<p role="alert">{messages[problem]??problem}</p>}
    <section className="counter">
      <div><h2>New order</h2><p>Pay here or open the same order on Android.</p></div>
      <fieldset disabled={busy||!data}>
        {draft?<button onClick={create}>Recover saved request</button>:<>
          <label className="rupees">₹<input aria-label="Order amount" inputMode="decimal" value={price} onChange={e=>setPrice(e.target.value)}/></label>
          <button className="primary" disabled={!amount(price)} onClick={create}>Create test order <ArrowUpRight size={18}/></button>
          {!amount(price)&&<small>Enter ₹1–₹10,000 with up to two decimals.</small>}
        </>}
      </fieldset>
    </section>
    <div className="split">
      <section><h2>Orders</h2>
        {data?.orders.length===0&&<p>Your first test order will appear here.</p>}
        <div className="orders">{data?.orders.map(o=><button className="transaction" key={o.purchase}
          aria-pressed={active?.purchase===o.purchase} disabled={busy} onClick={()=>choose(o.purchase)}>
          <span><b>{money(o.paise)}</b><small>{dateTime(o.createdAt)} · {o.purchase.slice(0,8)}</small></span>
          <span>{status[o.state]}</span></button>)}</div>
      </section>
      {active&&<section className="ticket" aria-busy={busy}>
        <small>TEST RECEIPT</small>
        <h2>{money(active.paise)}</h2>
        <strong role="status">{busy?'Checking…':status[active.state]}</strong>
        {['FAILED','AUTHORIZED','ATTEMPTED','CREATING'].includes(active.state)&&
          <p>Confirmation can arrive later. Keep this order and check again.</p>}
        <fieldset disabled={busy}>
          {active.state==='READY'&&<button className="primary" onClick={()=>run(open)}>Pay in Test Mode <ArrowUpRight size={17}/></button>}
          <button onClick={()=>run(()=>call(path+'/refresh',{}))}>Check status</button>
          {(active.state==='CAPTURED'||(active.state==='REFUND_PENDING'&&!active.refundId))&&
            (confirm?<><button className="primary" onClick={()=>run(()=>call(path+'/refund',{}))}>
              <Check size={16}/> Refund {money(active.paise)}</button><button onClick={()=>ask(false)}>Cancel</button></>:
              <button onClick={()=>ask(true)}>{active.state==='CAPTURED'?'Full refund':'Retry saved refund'}</button>)}
        </fieldset>
        <code>Purchase {active.purchase}</code>
        {active.orderId&&<code>Order {active.orderId}</code>}
        {active.paymentId&&<code>Payment {active.paymentId}</code>}
        {active.refundId&&<code>Refund {active.refundId}</code>}
        <ol>{history.data?.map((e,i)=><li key={i}>{status[e.state]} <small>{dateTime(e.recorded_at)}</small></li>)}</ol>
        {active.paymentId&&<details><summary>Check settlement report</summary>
          <p>Match the original payment against a test report. This cannot confirm a bank credit.</p>
          <fieldset disabled={busy}>
            <input type="date" aria-label="Report date" value={day} onChange={e=>{setDay(e.target.value);setResult(undefined)}}/>
            <button disabled={!day} onClick={()=>run(async()=>{setResult(undefined);setResult(await call(path+'/reconcile?day='+day))})}>Match payment</button>
          </fieldset>
          {result&&<p role="status">{status[result.status]} {result.netPaise!=null&&money(result.netPaise)} {result.settlementId}</p>}
        </details>}
      </section>}
    </div>
  </main>
}
