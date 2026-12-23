import { useEffect, useRef, useState, type ReactNode } from 'react'
import { createRoot } from 'react-dom/client'
import {
  ArrowRight, ArrowUpRight, Banknote, Bluetooth, Check, ChevronDown, ChevronRight,
  Eye, EyeOff, Info, Plus, QrCode, ReceiptText, Signal,
  Wifi, WifiOff, X, Clock3, CircleAlert
} from 'lucide-react'
import '@fontsource-variable/manrope'
import { Merchant, Ridges } from './Artwork'
import { BalanceSheet, CashCounter, Purse, TransferPath } from './Money'
import { transact } from './store'
import { available, format, paise, recipients, remaining, type Channel, type Command, type Entry, type Wallet } from './wallet'
import './style.css'
import './studio.css'
import { Experience, finishes, Logotype, type Destination, type Preset } from './Experience'

const repo = 'https://github.com/abhishekpatil324/Offline-CBDC'
const methods = { Online: Wifi, Bluetooth, QR: QrCode }
const names = { Online: 'Online', Bluetooth: 'Bluetooth', QR: 'QR code', Deposit: 'Wallet credit' }
const status = { settled: 'Settled', pending: 'Pending settlement', uncertain: 'Receipt missing' }
type Modal = 'help' | 'fund' | 'method' | 'recipient' | 'receipt' | 'allowance' | 'balance' | 'cash' | null
const updated = 'relay:updated'
function timestamp(e: Entry) {
  return new Date(e.at).toLocaleString('en-IN', {day:'numeric',month:'short',hour:'numeric',minute:'2-digit'})
}

function Sheet({title,children,close,receipt}:{title:string;children:ReactNode;close:()=>void;receipt:boolean}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const el = dialog.current!
    el.showModal()
    return () => el.close()
  }, [])
  return <dialog className={receipt?'ticket':''} ref={dialog} aria-label={title} onCancel={close} onClick={e=>{
    if (e.target === dialog.current) close()
  }}>
    <section className="sheet">
      <div className="row"><h2>{title}</h2>
        <button className="icon" aria-label="Close" onClick={close}><X/></button>
      </div>
      {children}
    </section>
  </dialog>
}

function Amount({value,setValue,choices,count}:{value:string;setValue:(v:string)=>void;choices:number[];count?:()=>void}) {
  return <div className="amount">
    {count&&<button type="button" className="count-cash" onClick={count}><Banknote size={19}/> Count cash</button>}
    <label>Amount
      <span className="field"><span>₹</span>
        <input aria-label="Amount in rupees" inputMode="decimal" placeholder="0" value={value}
          maxLength={9} onFocus={e=>e.target.select()} onChange={e=>setValue(e.target.value)}/>
        <small>INR</small>
      </span>
    </label>
    <div className="quick">{choices.map(n=><button type="button" key={n}
      aria-pressed={paise(value)===n*100} onClick={()=>setValue(String(n))}>{format(n*100)}</button>)}</div>
  </div>
}

function WalletCard({wallet,show,hide,onAdd,details}:{wallet:Wallet;show:boolean;hide:()=>void;onAdd:()=>void;details:()=>void}) {
  return <section className="card" aria-label="Your wallet" onPointerMove={e=>{
    if(e.pointerType==='mouse') {
      const box=e.currentTarget.getBoundingClientRect()
      e.currentTarget.style.setProperty('--cursor',((e.clientX-box.left)/box.width)*100+'%')
    }
  }}>
    <Ridges/>
    <div className="card-brand"><Logotype/><span>₹</span></div>
    <div className="balance">
      <button onClick={hide} aria-label={show?'Hide balances':'Reveal balances'}>
        Available balance {show?<Eye size={18}/>:<EyeOff size={18}/>}
      </button>
      <strong className={available(wallet)>=1000000?'long':''} data-testid="balance">{show?format(available(wallet),true):'₹ ••••••'}</strong>
    </div>
    <button className="add" onClick={onAdd}><Plus size={17}/> Add money</button>
    <button className="wallet-detail" onClick={details} aria-label="Balance details">
      <Purse/><span>Details <ChevronRight size={14}/></span>
    </button>
  </section>
}

function HistoryList({wallet,expanded,open,all,show}:{
  wallet:Wallet;expanded:boolean;open:(id:string)=>void;all:()=>void;show:boolean
}) {
  const [query,search] = useState('')
  const rows = expanded ? wallet.entries.filter(e=>
    [e.recipient,e.id,names[e.channel],status[e.phase]].join(' ').toLowerCase().includes(query.toLowerCase())
  ) : wallet.entries.slice(0,3)
  return <section className="history">
    <div className="row"><h2>{expanded?'Activity':'Recent activity'}</h2>
      {!expanded&&<button onClick={all}>View all <ArrowRight size={16}/></button>}
    </div>
    {expanded&&<input type="search" aria-label="Search activity" placeholder="Search payments, methods or IDs" value={query} onChange={e=>search(e.target.value)}/>}
    {!rows.length&&<p>No matching payments.</p>}
    {rows.map(e=><button key={e.id} className="entry" onClick={()=>open(e.id)}>
      <Merchant name={e.channel==='Deposit'?'':e.recipient}/>
      <span>{e.recipient}<small>{e.phase==='settled'?timestamp(e):status[e.phase]}</small></span>
      <b className={e.channel==='Deposit'?'credit':''}>{show?(e.channel==='Deposit'?'+':'−')+format(e.amount,true):'••••'}</b>
      <ChevronRight size={16}/>
    </button>)}
  </section>
}

function route():Destination{
  return location.hash==='#activity'?'activity':location.hash==='#wallet'?'wallet':'overview'
}
function App(){
  const [wallet,setWallet] = useState<Wallet>()
  const [issue,alert] = useState('')
  const [busy,block] = useState(false)
  const [modal,popup] = useState<Modal>(null)
  const [page,navigate] = useState(route)
  const [finish,setFinish] = useState(()=>{
    try { return Math.max(0, finishes.indexOf(localStorage.getItem('relay.finish')??'')) }
    catch { return 0 }
  })
  function paint(i:number) {
    setFinish(i)
    try { localStorage.setItem('relay.finish',finishes[i]) } catch { /* The current tab still works. */ }
  }
  const activity=page==='activity'
  const [show,reveal] = useState(true)
  const [recipient,choose] = useState<string>(recipients[0])
  const [other,custom] = useState('')
  const [amount,price] = useState('150')
  const [funding,fund] = useState('500')
  const [channel,via] = useState<'QR'|'Bluetooth'>('Bluetooth')
  const [interrupt,simulate] = useState(false)
  const [selected,select] = useState('')
  const lock = useRef(false)
  const intent = useRef(crypto.randomUUID())

  function refresh(){
    transact().then(w=>setWallet(old=>old && old.revision>w.revision ? old : w)).catch(e=>alert(e.message))
  }
  useEffect(()=>{
    function routeChanged(){navigate(route());open(null);window.scrollTo(0,0)}
    window.addEventListener('hashchange',routeChanged)
    return ()=>window.removeEventListener('hashchange',routeChanged)
  },[])
  useEffect(()=>{
    function storage(e:StorageEvent){if(e.key===updated) refresh()}
    refresh()
    window.addEventListener('storage',storage)
    window.addEventListener('focus',refresh)
    return ()=>{window.removeEventListener('storage',storage);window.removeEventListener('focus',refresh)}
  },[])

  function open(view:Modal){ alert('');popup(view) }
  function receipt(id:string){select(id);open('receipt')}
  function browse(all:boolean){go(all?'activity':'wallet')}
  function go(dest:Destination,preset?:Preset){
    const change=()=>{
      location.hash=dest
      navigate(dest)
      window.scrollTo(0,0)
    }
    if (preset && wallet) {
      perform({type:'connect',online:false},()=>{
        via('Bluetooth')
        simulate(preset==='recovery')
        price(String(Math.min(15000,remaining(wallet))/100))
        change()
      })
    } else change()
  }
  async function perform(action:Command,done:()=>void){
    if (lock.current || !wallet) return
    lock.current=true
    block(true)
    alert('')
    try {
      const next=await transact(action,wallet.revision)
      setWallet(next)
      try {localStorage.setItem(updated, String(next.revision))} catch { /* Refresh on focus instead. */ }
      done()
    } catch(error) {
      alert((error as Error).message)
      refresh()
    } finally {lock.current=false;block(false)}
  }
  if (!wallet) return <main className="loading">{issue||'Opening your demo wallet…'}</main>
  if(page==='overview') return <><Experience wallet={wallet} finish={finish} onFinish={paint} go={go}/>
    {issue&&<p className="studio-error" role="alert">{issue}</p>}</>
  const current=wallet.entries.find(e=>e.id===selected)
  const lost=wallet.entries.find(e=>e.phase==='uncertain')
  const method:Channel=wallet.online?'Online':channel
  const Method=methods[method]
  const pay=paise(amount)
  const invalid=!pay?'Enter a positive amount with up to two decimal places.'
    :pay>available(wallet)?'Amount exceeds your available balance.'
    :!wallet.online&&pay>remaining(wallet)?'Offline allowance remaining is '+format(remaining(wallet))+'.':''
  const pending=wallet.entries.filter(e=>e.phase==='pending').length
  const added=paise(funding)
  const send=()=>{
    if (invalid || lost) return
    const id=intent.current
    perform({type:'send',id,recipient,amount:pay,channel:method,interrupt},()=>{
      intent.current=crypto.randomUUID()
      simulate(false)
      receipt(id)
    })
  }
  function connect(next:Channel,after:()=>void=()=>open(null)){
    perform({type:'connect',online:next==='Online'},()=>{
      if(next!=='Online') via(next)
      simulate(false)
      after()
    })
  }

  return <div className="app-shell" data-finish={finish}>
    <header><div className="bar">
      <button className="brand" aria-label="Relay home" onClick={()=>go('overview')}><Logotype/></button>
      <nav aria-label="Main">
        <button aria-current={!activity?'page':undefined} onClick={()=>browse(false)}>Wallet</button>
        <button aria-current={activity?'page':undefined} onClick={()=>browse(true)}>Activity</button>
        <button onClick={()=>open('help')}>How it works</button>
      </nav>
      <div className="controls"><span className="demo">Demo mode</span>
        <button className={'network '+(wallet.online?'':'offline')} onClick={()=>open('method')} aria-label="Change connection">
          {wallet.online?<Wifi/>:<WifiOff/>}{wallet.online?'Online':'Offline'}<ChevronDown size={15}/>
        </button>
      </div>
    </div></header>
    <main className={activity?'expanded':''}>
      {!activity&&<>
        <section className="wallet">
          <WalletCard wallet={wallet} show={show} hide={()=>reveal(!show)} onAdd={()=>open('fund')} details={()=>open('balance')}/>
          <button className="allowance" onClick={()=>open('allowance')}>
            <Signal size={19}/> Offline allowance <Info size={15}/>
            <strong>{show?format(remaining(wallet),true):'••••'}</strong>
          </button>
        </section>
        <section className="transfer">
          {lost?<div className="recovery"><CircleAlert size={36}/><h1>Receipt missing</h1>
            <p>{show?format(lost.amount):'Payment'} for {lost.recipient} is on hold. Recover the original receipt before sending again.</p>
            <button className="primary" onClick={()=>receipt(lost.id)}>Open recovery <ArrowRight/></button>
          </div>:<>
            <h1>Send money</h1>
            <fieldset><legend>Send to</legend>
              <div className="recipients">
              {recipients.map(name=><button key={name} aria-pressed={recipient===name} onClick={()=>choose(name)}>
                <Merchant name={name}/><span>{name}</span>{recipient===name&&<Check className="tick"/>}
              </button>)}
              <button aria-label="New recipient" aria-pressed={recipient===other} onClick={()=>open('recipient')}>
                <Merchant name={other&&recipient===other?other:'+'}/><span>{other&&recipient===other?other:'New'}</span>
              </button></div>
              {recipient===other&&<p className="custom-name">Sending to {recipient}</p>}
            </fieldset>
            <Amount value={amount} setValue={price} choices={[50,100,200,500]} count={()=>open('cash')}/>
            <div className="payment-method">
              Payment method
              <button className="select" onClick={()=>open('method')}>
                <Method size={20}/>{names[method]}<ChevronDown size={18}/>
              </button>
              {!wallet.online&&<label className="interrupt"><input type="checkbox" checked={interrupt} onChange={e=>simulate(e.target.checked)}/> Simulate a lost receipt</label>}
            </div>
            {invalid&&<div role="alert">{invalid}</div>}
            <button className="primary" disabled={!!invalid||busy} onClick={send}>
              {pay?'Send '+format(pay):'Send money'} <ArrowUpRight size={21}/>
            </button>
          </>}
          {!modal&&issue&&<p role="alert">{issue}</p>}
        </section>
      </>}
      <HistoryList key={String(activity)} wallet={wallet} expanded={activity} all={()=>browse(true)} show={show} open={receipt}/>
    </main>
    <footer>Simulated funds only <span>·</span> Offline-CBDC <a href={repo}>GitHub <ArrowUpRight size={14}/></a></footer>
    {modal&&<Sheet receipt={modal==='receipt'} close={()=>open(null)} title={({help:'How it works',fund:'Add demo money',method:'Payment method',recipient:'New recipient',
      receipt:current?.phase==='uncertain'?'Recover payment':'Receipt',allowance:'Offline allowance',
      balance:'Available balance',cash:'Count demo cash'})[modal]}>
      {modal==='balance'&&<BalanceSheet wallet={wallet} show={show} toggle={()=>reveal(!show)} open={receipt}/>}
      {modal==='cash'&&<CashCounter show={show} maximum={wallet.online?available(wallet):remaining(wallet)}
        onUse={value=>{price(value);open(null)}}/>}
      {modal==='help'&&<>
        <p>This is a local demo with simulated rupees. Choose a recipient and amount, then send. No bank or payment provider is involved.</p>
        <h3>Try a network failure</h3>
        <p>Choose Bluetooth or QR code to go offline. Turn on “Simulate a lost receipt” and send. Recover using the other method, then reconnect to settle the original purchase.</p>
        <p>Activity is saved in this browser. Clearing site data clears the simulation. The operations console and Android app use separate demo wallets.</p>
        <div className="links"><a href={repo+'/tree/main/docs/research'}>Research <ArrowUpRight/></a>
        <a href={repo+'#local-setup'}>Run locally <ArrowUpRight/></a>
        {location.hostname==='127.0.0.1'&&<a href="http://127.0.0.1:5174" target="_blank" rel="noopener noreferrer">Operations &amp; test checkout <ArrowUpRight/></a>}</div>
      </>}
      {modal==='method'&&<>
        <p>Choose a simulated connection. Offline payments use your remaining allowance{show?' of '+format(remaining(wallet)):''}.</p>
        {(Object.keys(methods) as Channel[]).map(c=>{
          const Symbol=methods[c]
          return <button key={c} className="choice" disabled={busy} aria-pressed={method===c} onClick={()=>connect(c)}>
            <Symbol/><span>{names[c]}<small>{c==='Online'?(pending?'Reconnect and settle pending payments':'Settle immediately'):'Offline · settle on reconnect'}</small></span>
            {method===c&&<Check/>}
          </button>
        })}
      </>}
      {modal==='fund'&&(wallet.online?<><Amount value={funding} setValue={fund} choices={[100,500,1000,2000]}/>
        <p>Add simulated funds up to a balance of ₹10,000.</p>
        <button className="primary" disabled={!added||busy} onClick={()=>{
          const id=crypto.randomUUID()
          perform({type:'fund',id,amount:added},()=>receipt(id))
        }}>Add {format(added)}</button></>:<>
          <p>Reconnect to add demo funds. Pending receipts will settle.</p>
          <button className="primary" onClick={()=>connect('Online',()=>open('fund'))}>Reconnect</button></>)}
      {modal==='recipient'&&<form onSubmit={e=>{
        e.preventDefault()
        const name=String(new FormData(e.currentTarget).get('recipient')).trim()
        if(!name || name==='+'){alert('Enter a demo name.');return}
        choose(name);custom(name);open(null)
      }}>
        <label>Demo name<input name="recipient" autoComplete="off" maxLength={28} required defaultValue={other} placeholder="e.g. Corner Bakery"/></label>
        <p>Use a fictional name. This demo cannot pay a real account.</p>
        <button className="primary">Use recipient</button>
      </form>}
      {modal==='allowance'&&<>
        <p>Up to ₹500 of your available balance can be used offline. Each pending payment reduces that limit. Reconnecting settles acknowledged payments.</p>
        <p>Missing receipts need recovery. A timeout never releases those funds.</p>
        <button className="primary" onClick={()=>open('method')}>Choose payment method</button>
      </>}
      {modal==='receipt'&&current&&<>
        <div className={'stamp '+current.phase}>
          {current.phase==='settled'?<Check/>:current.phase==='pending'?<Clock3/>:<CircleAlert/>}
          {status[current.phase]}
        </div>
        <h3 className="total">{format(current.amount,true)}</h3>
        <p className="recipient-name">{current.recipient}</p>
        <TransferPath entry={current}/>
        <dl><dt>Method</dt><dd>{names[current.channel]}</dd>
        {current.recoveredVia&&<><dt>Recovered via</dt><dd>{names[current.recoveredVia]}</dd></>}
        <dt>Created</dt><dd>{timestamp(current)}</dd>
        <dt>Purchase ID</dt><dd data-testid="purchase">{current.id}</dd></dl>
        {current.phase==='uncertain'?<>
          <p>The acknowledgement was lost. Recover the original receipt without a second debit.</p>
          <button className="primary" disabled={busy} onClick={()=>perform({type:'recover',id:current.id},()=>{})}>
            Recover via {current.channel==='Bluetooth'?'QR':'Bluetooth'} <ReceiptText/>
          </button>
        </>:current.phase==='pending'?<>
          <p>Receipt saved. Funds remain reserved until you reconnect.</p>
          <button className="primary" disabled={busy} onClick={()=>connect('Online',()=>{})}>Reconnect and settle <Wifi/></button>
        </>:<button className="primary" onClick={()=>open(null)}>Done</button>}
      </>}
      {issue&&<p role="alert">{issue}</p>}
    </Sheet>}
  </div>
}
createRoot(document.getElementById('root')!).render(<App/>)
