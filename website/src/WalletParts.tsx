import { useEffect, useRef, type ReactNode } from 'react'
import { Banknote, ChevronRight, Eye, EyeOff, Plus, X } from 'lucide-react'
import { Ridges } from './Artwork'
import { Purse } from './Money'
import { Logotype } from './Experience'
import { format, paise } from './wallet'

export function Sheet({title,children,close,receipt}:{title:string;children:ReactNode;close:()=>void;receipt:boolean}) {
  const dialog = useRef<HTMLDialogElement>(null)
  useEffect(() => {
    const el = dialog.current!
    el.showModal()
    return () => el.close()
  }, [])
  return <dialog className={receipt?'ticket':''} ref={dialog} aria-label={title} onCancel={e=>{e.preventDefault();close()}} onClick={e=>{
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

export function Amount({value,setValue,choices,count}:{value:string;setValue:(v:string)=>void;choices:number[];count?:()=>void}) {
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

export function WalletCard({balance,show,hide,onAdd,details,member=false}:{balance:number;member?:boolean;show:boolean;hide:()=>void;onAdd:()=>void;details:()=>void}) {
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
        {member?'Account balance':'Demo balance'} {show?<Eye size={18}/>:<EyeOff size={18}/>}
      </button>
      <strong className={balance>=1000000?'long':''} data-testid="balance">{show?format(balance,true):'₹ ••••••'}</strong>
    </div>
    <button className="add" onClick={onAdd}><Plus size={17}/> {member?'Fund offline wallet':'Add money'}</button>
    <button className="wallet-detail" onClick={details} aria-label="Balance details">
      <Purse/><span>Details <ChevronRight size={14}/></span>
    </button>
  </section>
}
