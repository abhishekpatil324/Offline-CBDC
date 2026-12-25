import {useEffect,useRef,useState} from 'react'
import {ArrowDownLeft,ArrowRight,ArrowUpRight,Check,ChevronRight,Eye,EyeOff,LogOut,RefreshCw,Smartphone,WalletMinimal} from 'lucide-react'
import {Logotype,type Destination} from './Experience'
import {Amount,Sheet,WalletCard} from './WalletParts'
import {format,paise} from './wallet'
import {fullName,mobileNumber,request,Refused,validatePassword,type Account,type Activity,type Receipt,type Session,type Source,type Transfer} from './mobile'
import './member.css'

type Exit=(expired:boolean)=>void
type View='load'|'return'|'details'|'receipt'|'review'|'retry'|null
const value=(amount:number)=>format(amount,true)
const masked=(number:string)=>'+91 •••••• '+number.slice(-4)
const sourceName=(source:Source)=>source==='OFFLINE'?'Offline wallet':'Account'
const describe=(row:Activity)=>row.kind==='LOAD'?'To offline wallet':row.kind==='RETURN'?'Back to account':
  (row.kind==='RECEIVED'?'From ':'To ')+row.full_name

export function Access({close,onLogin}:{close:()=>void;onLogin:(s:Session)=>void}){
  const [creating,create]=useState(false)
  const [visible,reveal]=useState(false)
  const [busy,block]=useState(false)
  const [error,report]=useState('')
  const [number,change]=useState('')
  async function submit(form:HTMLFormElement){
    if(busy)return
    const fields=new FormData(form)
    block(true);report('')
    try{
      const mobile=mobileNumber(number)
      const password=String(fields.get('password'))
      const name=creating?fullName(String(fields.get('name'))):undefined
      if(creating)validatePassword(password,mobile)
      else if(!password)throw Error('Enter your password.')
      const session=await request<Session>(creating?'mobile/register':'mobile/login',undefined,{name,mobile,password})
      onLogin(session)
    }catch(e){report((e as Error).message)}finally{block(false)}
  }
  return <Sheet receipt={false} title={creating?'Create account':'Sign in'} close={()=>{if(!busy)close()}}>
    <form className="member-form" onSubmit={e=>{e.preventDefault();submit(e.currentTarget)}}>
      {creating&&<label>Full name<input name="name" autoComplete="name" placeholder="Your name" maxLength={80} required/></label>}
      <label>Mobile number<input name="mobile" type="tel" autoComplete="tel" placeholder="+91 9XXXX XXXXX" required
        maxLength={18} value={number} onChange={e=>change(e.target.value)}/></label>
      <label>Password<span className="password-input">
        <input name="password" autoComplete={creating?'new-password':'current-password'} required
          type={visible?'text':'password'} placeholder={creating?'12–64 characters':'Your password'} maxLength={64}/>
        <button type="button" aria-label={visible?'Hide password':'Show password'} onClick={()=>reveal(!visible)}>
          {visible?<EyeOff size={19}/>:<Eye size={19}/>}</button>
      </span></label>
      {creating&&<small>Include a letter and a number. Leave out your mobile number.</small>}
      {error&&<p role="alert">{error}</p>}
      <button className="primary" disabled={busy}>{busy?'Please wait…':creating?'Create account':'Sign in'} <ArrowRight size={20}/></button>
      <button type="button" className="switch-action" disabled={busy} onClick={()=>{
        create(!creating);report('');reveal(false)
      }}>{creating?'Already registered? Sign in':'Create account'}</button>
      <small>Local simulation · Use a test number and a unique test password. {creating?'New accounts start with ₹5,000 in simulated funds.':''}</small>
    </form>
  </Sheet>
}

function savedTransfer(key:string):Transfer|undefined{
  try{return JSON.parse(sessionStorage.getItem(key)??'null')??undefined}catch{return undefined}
}

export function MemberWallet({session,finish,activity,onExit,go}:{
  session:Session;finish:number;activity:boolean;onExit:Exit;go:(page:Destination)=>void
}){
  const storageKey='relay.pending.'+session.alias
  const [account,update]=useState<Account>()
  const [view,open]=useState<View>(()=>savedTransfer(storageKey)?'retry':null)
  const [pending,retain]=useState<Transfer|undefined>(()=>savedTransfer(storageKey))
  const [number,change]=useState('')
  const [payee,choose]=useState<{name:string;mobile:string}>()
  const [amount,price]=useState('')
  const [funding,fund]=useState('500')
  const [source,select]=useState<Source>('AVAILABLE')
  const [show,reveal]=useState(true)
  const [busy,block]=useState(false)
  const [error,report]=useState('')
  const [unavailable,offline]=useState(false)
  const [receipt,ticket]=useState<Activity>()
  const [review,prepare]=useState<Transfer>()
  const lock=useRef(false)
  const latest=useRef(0)
  const active=useRef(true)
  const exit=useRef(onExit)
  exit.current=onExit
  const visible=(n:number)=>show?value(n):'••••'
  function expired(e:unknown){
    if(e instanceof Refused && e.status===401){
      if(active.current)exit.current(true)
      return true
    }
    return false
  }
  async function refresh(){
    const seq=++latest.current
    try{
      const data=await request<Account>('mobile/state',session)
      if(active.current && latest.current===seq){update(data);offline(false)}
    }catch(e){
      if(active.current && latest.current===seq && !expired(e))offline(true)
    }
  }
  useEffect(()=>{
    active.current=true
    refresh()
    const timer=setInterval(()=>{if(!document.hidden && !lock.current)refresh()},5000)
    window.addEventListener('focus',refresh)
    return ()=>{active.current=false;clearInterval(timer);window.removeEventListener('focus',refresh)}
  },[session])
  function sheet(v:View){if(!lock.current){report('');open(v)}}
  async function run(work:()=>Promise<void>){
    if(lock.current)return
    lock.current=true;block(true);report('')
    try{await work()}catch(e){if(!expired(e))report((e as Error).message)}
    finally{lock.current=false;block(false)}
  }
  function signOut(){run(async()=>{await request('logout',session,{});onExit(false)})}
  function verify(){run(async()=>{
    const mobile=mobileNumber(number)
    const result=await request<{name:string}>('mobile/recipient',session,{mobile})
    choose({mobile,name:result.name})
  })}
  function submit(input:Transfer){
    run(async()=>{
      if(pending && input.purchase!==pending.purchase)throw Error('Resolve your last payment first.')
      // Persist the original request before sending. A lost response must keep its purchase ID.
      try{sessionStorage.setItem(storageKey,JSON.stringify(input))}
      catch{throw Error('Allow tab storage to protect your payment if the connection drops.')}
      retain(input)
      let result:Receipt
      try{
        result=await request<Receipt>('mobile/transfers',session,input)
        if(result.purchase!==input.purchase || result.paise!==input.paise || !result.journal)throw Error()
      }catch(e){
        if(!(e instanceof Refused) || e.status===429 || e.status===401){
          open('retry')
          if(e instanceof Refused)throw e
          throw Error('Confirmation unavailable. Check the original transfer before sending anything else.')
        }
        sessionStorage.removeItem(storageKey);retain(undefined)
        if(input.action==='SEND'){open(null);choose(undefined)}
        else open(input.action==='LOAD'?'load':'return')
        await refresh()
        throw e
      }
      sessionStorage.removeItem(storageKey);retain(undefined)
      const target=input.mobile
      ticket({id:result.journal,purchase:input.purchase,paise:input.paise,posted_at:new Date().toISOString(),
        kind:input.action==='SEND'?'SENT':input.action,full_name:target===payee?.mobile?payee?.name??'mobile':'mobile',
        digits:target?.slice(-4)??'',source:input.source})
      open('receipt');prepare(undefined)
      if(target){choose(undefined);change('');price('')}
      await refresh()
    })
  }
  const total=paise(amount)
  const available=account?(source==='AVAILABLE'?account.available:account.offline):0
  const invalid=amount && (!total?'Enter a positive amount with up to two decimal places.':total>available?'This balance is too low.':'')
  const loading=view==='load'
  const move=paise(funding)
  const maximum=account?(loading?Math.min(account.available,Math.max(0,200000-account.offline-account.reserved)):account.offline):0
  const rows=account?.entries??[]
  const confirmation=receipt && (rows.find(r=>r.id===receipt.id)??receipt)
  function moveSheet(v:'load'|'return'){
    const max=v==='load'?Math.min(account!.available,Math.max(0,200000-account!.offline-account!.reserved)):account!.offline
    fund(max?String(Math.min(50000,max)/100):'');sheet(v)
  }
  return <div className="app-shell member" data-finish={finish}>
    <header><div className="bar">
      <button className="brand" aria-label="Relay home" onClick={()=>go('overview')}><Logotype/></button>
      <nav aria-label="Main">
        <button aria-current={!activity?'page':undefined} onClick={()=>go('wallet')}>Wallet</button>
        <button aria-current={activity?'page':undefined} onClick={()=>go('activity')}>Activity</button>
      </nav>
      <div className="controls">
        <button className="member-name" disabled={!account} onClick={()=>sheet('details')}>{account?.name}</button>
        <button className="sign-out" disabled={busy} onClick={signOut}><LogOut size={17}/>Sign out</button>
      </div>
    </div></header>
    {unavailable&&<div className="account-error" role="alert">Connection lost. Balances may be out of date. <button onClick={refresh}>Retry</button></div>}
    {pending&&view!=='retry'&&<button className="account-error" onClick={()=>sheet('retry')}>Check your previous transfer <ArrowRight size={18}/></button>}
    {!account?<p className="account-error">{error||(!unavailable?'Opening your account…':'')}</p>:<main className={activity?'expanded':''}>
      {!activity&&<>
        <section className="wallet">
          <WalletCard member balance={account.available} show={show} hide={()=>reveal(!show)}
            onAdd={()=>moveSheet('load')} details={()=>sheet('details')}/>
          <button className="allowance" onClick={()=>sheet('details')}>
            <WalletMinimal size={19}/> Offline wallet <strong data-testid="offline-balance">{visible(account.offline)}</strong><ChevronRight size={17}/>
          </button>
        </section>
        <section className="transfer">
          <h1>Send money</h1>
          <form className="number-check" onSubmit={e=>{e.preventDefault();verify()}}>
            <label htmlFor="recipient-mobile">Mobile number</label>
            <div><Smartphone size={20}/><input id="recipient-mobile" type="tel" autoComplete="off" maxLength={18} required
              placeholder="+91 9XXXX XXXXX" disabled={busy} value={number} onChange={e=>{change(e.target.value);choose(undefined);report('')}}/>
              <button disabled={busy||!number||!!payee}>{payee?<><Check size={16}/>Signed in</>:'Check number'}</button>
            </div>
          </form>
          {payee&&<p className="member-payee" role="status">{payee.name}</p>}
          <Amount value={amount} setValue={price} choices={[50,100,200,500]}/>
          <fieldset className="sources"><legend>Pay from</legend>
            {(['AVAILABLE','OFFLINE'] as const).map(s=><button key={s} aria-pressed={source===s} onClick={()=>select(s)}>
              <span>{sourceName(s)}<strong>{visible(s==='AVAILABLE'?account.available:account.offline)}</strong></span>
              {source===s&&<Check size={17}/>}
            </button>)}
          </fieldset>
          {invalid&&<p role="alert">{invalid}</p>}
          <button className="primary" disabled={!payee||!total||!!invalid||busy||!!pending||unavailable} onClick={()=>{
            prepare({action:'SEND',purchase:crypto.randomUUID(),source,paise:total,mobile:payee!.mobile});sheet('review')
          }}>Review payment <ArrowRight size={20}/></button>
          {!view&&error&&<p role="alert">{error}</p>}
        </section>
      </>}
      <section className="history">
        <div className="row"><h2>{activity?'Activity':'Recent activity'}</h2>
          <button onClick={()=>activity?refresh():go('activity')}>{activity?<><RefreshCw size={16}/>Refresh</>:<>View all <ArrowRight size={16}/></>}</button>
        </div>
        {!rows.length&&<p>Your transfers will appear here.</p>}
        {(activity?rows:rows.slice(0,3)).map(r=>{
          const incoming=r.kind==='RECEIVED',internal=r.kind==='LOAD'||r.kind==='RETURN'
          const Mark=internal?WalletMinimal:incoming?ArrowDownLeft:ArrowUpRight
          return <button className="entry" key={r.id} onClick={()=>{ticket(r);sheet('receipt')}}>
            <Mark size={20}/><span>{describe(r)}<small>{new Date(r.posted_at).toLocaleString('en-IN',{day:'numeric',month:'short',hour:'numeric',minute:'2-digit'})}</small></span>
            <b className={incoming?'credit':''}>{show?(internal?'':incoming?'+':'−')+value(r.paise):'••••'}</b><ChevronRight size={16}/>
          </button>
        })}
      </section>
    </main>}
    <footer>Simulated funds only <span>·</span> Mobile transfers require both users to be signed in.</footer>
    {view&&account&&<Sheet title={({details:'Balance details',receipt:'Receipt',load:'Fund offline wallet',return:'Return to account',review:'Review payment',retry:'Check transfer'})[view]}
      receipt={view==='receipt'} close={()=>sheet(null)}>
      {view==='details'&&<>
        <p>{account.name} · {masked(account.mobile)}</p>
        <dl><dt>Account</dt><dd>{visible(account.available)}</dd><dt>Offline wallet</dt><dd>{visible(account.offline)}</dd>
          <dt>Reserved</dt><dd>{visible(account.reserved)}</dd></dl>
        <p>Sign in on Android with this number and reserve funds before going offline. Unused change returns to your account after settlement.</p>
        <button className="primary" onClick={()=>moveSheet('load')}>Fund offline wallet</button>
        <button className="switch-action" disabled={!account.offline} onClick={()=>moveSheet('return')}>Return to account</button>
      </>}
      {(loading||view==='return')&&<>
        <p>{loading?'Account → Offline wallet':'Offline wallet → Account'} · {value(maximum)} available</p>
        <Amount value={funding} setValue={fund} choices={[100,250,500,1000]}/>
        {loading&&<p>Your wallet and reserved funds can hold up to ₹2,000 together.</p>}
        {funding&&(!move||move>maximum)&&<p role="alert">Choose a positive amount up to {value(maximum)}.</p>}
        <button className="primary" disabled={busy||!!pending||!move||move>maximum||unavailable} onClick={()=>submit({
          purchase:crypto.randomUUID(),paise:move,source:loading?'AVAILABLE':'OFFLINE',action:loading?'LOAD':'RETURN'
        })}>Move {format(move)} <ArrowRight size={19}/></button>
      </>}
      {view==='review'&&review&&payee&&<>
        <p className="member-payee">{payee.name} · {masked(payee.mobile)}</p>
        <h3 className="total">{value(review.paise)}</h3>
        <p>From {sourceName(review.source).toLowerCase()} · Simulated funds</p>
        <button className="primary" disabled={busy} onClick={()=>submit(review)}>Send {format(review.paise)} <ArrowUpRight size={19}/></button>
      </>}
      {view==='retry'&&pending&&<>
        <p>{value(pending.paise)} {pending.mobile?'to '+masked(pending.mobile):pending.action==='LOAD'?'to offline wallet':'back to account'}</p>
        <p>Retry with the same reference. If it already went through, RELAY will return the original receipt.</p>
        <button className="primary" disabled={busy} onClick={()=>submit(pending)}>Retry original transfer</button>
      </>}
      {view==='receipt'&&confirmation&&<>
        <div className="stamp settled"><Check/> Settled</div>
        <h3 className="total">{value(confirmation.paise)}</h3>
        <p className="recipient-name">{describe(confirmation)}</p>
        <dl>
          {['SENT','RECEIVED'].includes(confirmation.kind)&&<><dt>Mobile</dt><dd>•••• {confirmation.digits}</dd></>}
          {confirmation.kind!=='RECEIVED'&&<><dt>From</dt><dd>{sourceName(confirmation.source)}</dd></>}
          <dt>Purchase ID</dt><dd data-testid="purchase">{confirmation.purchase}</dd>
          <dt>Journal ID</dt><dd data-testid="journal">{confirmation.id}</dd>
        </dl>
        <button className="primary" disabled={busy} onClick={()=>sheet(null)}>Done</button>
      </>}
      {error&&<p role="alert">{error}</p>}
    </Sheet>}
  </div>
}
