import {useEffect, useRef, useState, type CSSProperties, type PointerEvent} from 'react'
import { ArrowDown, ArrowLeft, ArrowUp, ArrowUpRight, ArrowRight, Bluetooth, MoveHorizontal, QrCode, RotateCcw, WalletMinimal, WifiOff } from 'lucide-react'
import {remaining, type Wallet} from './wallet'
import {cardStart, useSpring} from './spring'
import './arrival.css'

export const finishes=['Glacier','Copper','Jade','Graphite']
export type Destination='overview'|'wallet'|'activity'
export type Preset='nearby'|'recovery'
const limit=(x:number)=>Math.min(1,Math.max(0,x))
const ease=(x:number)=>limit(x)**2*(3-2*limit(x))
const turn=Math.PI

export function Logotype(){
  return <span className="wordmark"><svg viewBox="0 0 48 48" aria-hidden="true"><path fill="currentColor" d="M9 2H47L40 13H2Z M8 17H37L30 28H1Z M21 32H29L38 46H22L14 34H3L5 32Z"/></svg>RELAY</span>
}

function Title(){
  return <h1 className="monument" aria-label="RELAY">
    <svg viewBox="0 0 1080 236" role="img" aria-hidden="true" preserveAspectRatio="none">
      <defs>
        <linearGradient id="nacre" x2="0" y2="1">
          <stop stopColor="#ebf6d9" stopOpacity=".92"/>
          <stop offset=".33" stopColor="#fff6ea" stopOpacity=".86"/>
          <stop offset=".6" stopColor="#ffdcd6" stopOpacity=".74"/>
          <stop offset="1" stopColor="#b6dac5" stopOpacity=".51"/>
        </linearGradient>
        <linearGradient id="rim" x2=".85" y2=".35">
          <stop stopColor="#fffff5"/><stop offset=".33" stopColor="#adcab2"/>
          <stop offset=".68" stopColor="#fffbec"/><stop offset="1" stopColor="#febfbb"/>
        </linearGradient>
        <g id="letters">
      <path fillRule="evenodd" d="M0 235V1H119Q211 1 211 81Q211 133 166 153L224 235H146L96 161H68V235ZM68 55V109H116Q144 109 144 81Q144 55 116 55Z"/>
      <path d="M229 1H418V56H295V91H405V143H295V180H420V235H229Z"/>
      <path d="M438 1H506V177H612L588 235H438Z"/>
      <path fillRule="evenodd" d="M600 235L695 1H775L870 235H798L783 193H684L669 235ZM702 142H765L734 57Z"/>
      <path d="M815 1H894L949 92L1004 1H1080L982 151V235H914V151Z"/>
        </g>
        <mask id="lettering"><use href="#letters" fill="white"/></mask>
      </defs>
      <use href="#letters" transform="translate(0 2)" stroke="#284337" fill="none" strokeWidth="4" opacity=".65"/>
      <use href="#letters" fill="url(#nacre)" stroke="url(#rim)" strokeWidth="1.8" strokeLinejoin="round"/>
      <g mask="url(#lettering)" fill="none" stroke="#fff6e1">
        {Array.from({length:13},(_,i)=><path key={i} opacity={.09+(i%3)*.045} strokeWidth={1+i%4}
          d={'M -180 '+(140+8*i)+' q 80 '+(Math.sin(i*.8)*23)+' 170 0 t 180 0 t 185 0 t 245 0 t 185 0 t 180 0 t 220 0 t 240 0'}/>)}
      </g>
    </svg>
  </h1>
}

type StudioProps={
  wallet: Wallet; finish: number; onFinish:(index:number)=>void
  go:(dest:Destination, preset?:Preset)=>void
  signIn?:()=>void
}

export function Experience({wallet,finish,onFinish,go,signIn}:StudioProps){
  const spring=useSpring()
  const root=useRef<HTMLDivElement>(null)
  const canvas=useRef<HTMLCanvasElement>(null)
  const product=useRef<HTMLButtonElement>(null)
  const [scene,setScene]=useState(0)
  const [face,setFace]=useState(0)
  const [ready,rendered]=useState(false)
  const [failed,fail]=useState(false)
  const [presetError,report]=useState('')
  const drag=useRef({active:false,down:0,offset:0,moved:false})
  const current=useRef({finish,face})
  const redraw=useRef(()=>{})
  const digits=String(parseInt(wallet.entries[wallet.entries.length-1].id.slice(0,8),16)%10000).padStart(4,'0')
  const hasLost=wallet.entries.some(e=>e.phase==='uncertain')

  useEffect(()=>{
    current.current={finish,face}
    redraw.current()
  },[finish,face])

  useEffect(()=>{
    const host=root.current!, target=canvas.current!
    const motion=matchMedia('(prefers-reduced-motion: reduce)')
    let active=true, visible=true, frame=0, prev=0, first=0, lastProgress=-1, stage=0
    let dx=0,dy=0,tiltX=0,tiltY=0,spin=0,material=finish,shift=0,desired=finish
    let card:ReturnType<typeof import('./metal').createCard> | undefined
    const updateLayout=(p:number)=>{
      const firstMove=ease((p-.05)/.84)
      const secondMove=ease((p-1.12)/.81)
      const index=p<.51?0:p<1.53?1:2
      if (index!==stage) {
        stage=index
        setScene(index)
        drag.current.offset=0
        drag.current.active=false
        setFace(0)
      }
      const reduced=motion.matches
      const a=reduced?+(index>=1):firstMove
      const b=reduced?+(index>=2):secondMove
      const style=host.style
      style.setProperty('--intro',String(reduced?+(index===0):1-ease(p/.56)))
      style.setProperty('--middle',String(reduced?+(index===1):ease((p-.33)/.4)*(1-ease((p-1.17)/.44))))
      style.setProperty('--ending',String(reduced?+(index===2):ease((p-1.41)/.44)))
      style.setProperty('--across',String(a-2*b))
      style.setProperty('--depart',String(a))
      style.setProperty('--return',String(b))
      style.setProperty('--progress',String(p/2))
      style.setProperty('--depth',String(reduced?0:p))
      style.setProperty('--raise',String(reduced?0:Math.min(1,p*1.35)))
      lastProgress=p
    }
    function draw(now:number){
      frame=0
      if(!active||!visible||document.hidden) return
      const reduced=motion.matches
      if(!first) first=now
      const sec=(now-first)/1000
      const dt=Math.min(.06,(now-prev)/1000)
      prev=now
      const progress=2*limit(-host.getBoundingClientRect().top/Math.max(1,host.offsetHeight-host.firstElementChild!.clientHeight))
      if (lastProgress!==progress) updateLayout(progress)
      const a=reduced?+(stage>=1):ease((progress-.05)/.84)
      const b=reduced?+(stage>=2):ease((progress-1.12)/.81)
      const decay=reduced?1:1-Math.exp(-dt*10)
      const free=drag.current
      tiltX+=((reduced?0:dx)-tiltX)*decay
      tiltY+=((reduced?0:dy)-tiltY)*decay
      const turnTarget=current.current.face*turn+free.offset
      spin+=(turnTarget-spin)*(free.active && !reduced ? .65 : decay)
      if(desired!==current.current.finish){
        desired=current.current.finish
        shift=reduced?0:1
      }
      shift=Math.max(0,shift-dt*1.38)
      if(shift<.5) material=desired
      const introTime=now/1000-spring.clock.current
      const reveal=reduced?0:1-ease((introTime-cardStart)/1.12)
      const t=reduced?0:sec
      const x=-.18+.25*a-.22*b+tiltY*.26+.05*Math.sin(t*.65)
      const y=.34+turn*(a+b)-.51*a+.28*b+spin+tiltX*.32+.075*Math.sin(t*.49)+reveal*1.15-ease(shift)*turn*2
      const z=.22-.37*a+.34*b+tiltX*.055+.017*Math.sin(t*.8)-reveal*.25
      const light=tiltX*.32-tiltY*.13+.06*Math.sin(t*.79)
      host.style.setProperty('--float',(reduced?0:Math.sin(t*1.04)*2)+'px')
      host.style.setProperty('--mx',String(tiltX))
      host.style.setProperty('--my',String(tiltY))
      if(card){
        if(introTime>=cardStart-.15||reduced)card.render(x,y,z,material,light)
      }else product.current?.style.setProperty('--yaw',y+'rad')
      if(!reduced) request()
    }
    function request(){if(!frame&&active)frame=requestAnimationFrame(draw)}
    function resize(){
      if(card)card.resize(Math.max(1,target.clientWidth))
      lastProgress=-1
      request()
    }
    function move(e:globalThis.PointerEvent){
      if(e.pointerType==='touch'||drag.current.active)return
      dx=e.clientX/innerWidth-.5
      dy=e.clientY/innerHeight-.5
    }
    function lost(){fail(true);rendered(false);card?.dispose();card=undefined;request()}
    const observer=new ResizeObserver(resize)
    const seen=new IntersectionObserver(([entry])=>{visible=entry.isIntersecting;request()})
    observer.observe(target)
    seen.observe(host)
    redraw.current=request
    window.addEventListener('scroll',request,{passive:true})
    window.addEventListener('pointermove',move)
    document.addEventListener('visibilitychange',request)
    motion.addEventListener('change',resize)
    target.addEventListener('webglcontextlost',lost)
    request()
    if(!window.WebGL2RenderingContext || !target.getContext('webgl2',{alpha:true,antialias:true,powerPreference:'low-power'}))lost()
    else import('./metal').then(({createCard})=>{
      if(!active)return
      card=createCard(target,digits)
      resize()
      rendered(true)
    }).catch(()=>{if(active)lost()})
    return ()=>{
      active=false
      observer.disconnect()
      seen.disconnect()
      cancelAnimationFrame(frame)
      card?.dispose()
      window.removeEventListener('scroll',request)
      window.removeEventListener('pointermove',move)
      document.removeEventListener('visibilitychange',request)
      motion.removeEventListener('change',resize)
      target.removeEventListener('webglcontextlost',lost)
    }
  },[digits])

  function scroll(index:number){
    const el=root.current!
    const distance=el.offsetHeight-el.firstElementChild!.clientHeight
    window.scrollTo({top:el.offsetTop+index*distance/2,behavior:matchMedia('(prefers-reduced-motion: reduce)').matches?'instant':'smooth'})
  }
  function startDrag(e:PointerEvent<HTMLButtonElement>){
    if(!e.isPrimary)return
    e.currentTarget.setPointerCapture(e.pointerId)
    drag.current={active:true,moved:false,down:e.clientX,offset:0}
  }
  function moveDrag(e:PointerEvent<HTMLButtonElement>){
    const d=drag.current
    if(!d.active || !e.isPrimary)return
    const x=e.clientX-d.down
    d.offset=x*turn/(e.currentTarget.clientWidth*.55)
    if(Math.abs(x)>5)d.moved=true
    redraw.current()
  }
  function release(){
    const d=drag.current
    if(!d.active)return
    d.active=false
    const turns=Math.round(d.offset/turn)
    setFace(n=>n+turns)
    d.offset=0
    redraw.current()
  }
  const open=(preset?:Preset)=>{
    if(preset && remaining(wallet)<1 && !hasLost) {
      report('Your offline allowance is in use. Open the wallet to reconnect.')
      return
    }
    go('wallet',hasLost?undefined:preset)
  }
  return <div ref={root} className={'experience scene'+scene} data-finish={finish} data-entrance={spring.phase}>
    <div className="stage">
      <div className="view" aria-hidden="true"><canvas ref={spring.canvas}/></div>
      <div className="veil"/>
      <div className="topbar">
        <button className="symbol" onClick={()=>scroll(0)} aria-label="Relay home"><Logotype/></button>
        <div className="chapters">
          <button onClick={()=>scroll(0)} aria-current={scene===0?'page':undefined}>Overview</button>
          <button onClick={()=>scroll(1)} aria-current={scene===1?'page':undefined}>How it works</button>
          <button onClick={()=>scroll(2)} aria-current={scene===2?'page':undefined}>Recovery</button>
        </div>
        <div className="top-actions">
          {spring.phase!=='complete'&&<button className="skip" onClick={spring.skip}>Skip intro <ArrowRight size={16}/></button>}
          {spring.phase==='complete' && scene===0 && <button className="replay" onClick={()=>{setFace(0);spring.play()}} title="Replay intro" aria-label="Replay intro"><RotateCcw size={17}/></button>}
          {signIn&&<button className="enter home-login" onClick={signIn}>Sign in</button>}
          <button className="enter" onClick={()=>open()}><WalletMinimal size={18}/> Open wallet</button>
        </div>
      </div>
      <Title/>
      <div className="contact-shadow"/>
      <button className="product" ref={product} aria-label="Flip payment card" aria-pressed={Math.abs(face+scene)%2===1} title="Drag to rotate or tap to flip"
        onPointerDown={startDrag} onPointerMove={moveDrag} onPointerUp={release} onPointerCancel={release}
        onClick={e=>{if(!drag.current.moved||e.detail===0)setFace(n=>n+1)}}
        onKeyDown={e=>{
          if(e.key==='ArrowLeft'||e.key==='ArrowRight'){e.preventDefault();setFace(n=>n+(e.key==='ArrowLeft'?-1:1))}
        }}>
        <canvas ref={canvas} className={ready?'ready':''} aria-hidden="true"/>
        {!ready&&<span className={'backup '+(failed?'flat':'')} aria-hidden="true">
          <span className="backup-face"><Logotype/><span>••••　••••　••••　{digits}　　 ₹</span></span>
          <span className="backup-face rear">Offline limit<strong>₹500</strong>Per demo wallet</span>
        </span>}
      </button>
      <div className="heroCopy" inert={scene!==0}>
        <p>Payments that survive<br/>network failures.</p>
        <div className="dock">
          <div className="swatches" aria-label="Card finish">
            {finishes.map((f,i)=><button key={f} aria-pressed={i===finish} title={f} aria-label={f} onClick={()=>onFinish(i)}
              style={{'--sample':'var(--f'+i+')'} as CSSProperties}><span/></button>)}
          </div>
          <button className="sendNow" onClick={()=>open()}>{hasLost?'Recover payment':'Send money'} <ArrowUpRight size={18}/></button>
        </div>
        <button className="explore" aria-label="Scroll to explore" onClick={()=>scroll(1)}>Scroll to explore <span><ArrowDown size={19}/></span></button>
        <div className="drag-hint"><MoveHorizontal size={19}/> Drag to rotate</div>
      </div>
      <section className="chapter offline-copy" inert={scene!==1}>
        <h2>Pay without<br/>a signal.</h2>
        <p>Use up to ₹500 of your demo balance offline. Send by Bluetooth or QR and settle when the connection returns.</p>
        <button className="scene-action" onClick={()=>open('nearby')}>Try offline payment <ArrowRight size={18}/></button>
      </section>
      <div className="trail" aria-hidden="true"><Bluetooth/><i/><WifiOff/><i/><QrCode/></div>
      <section className="chapter recovery-copy" inert={scene!==2}>
        <h2>Lost receipt?<br/>Don’t pay twice.</h2>
        <p>Simulate a Bluetooth interruption. Recover the original receipt over QR, then reconnect to settle once.</p>
        <button className="scene-action" onClick={()=>open('recovery')}>{hasLost?'Resume recovery':'Try recovery'} <ArrowRight size={18}/></button>
      </section>
      {scene!==0&&<div className="scene-foot">
        <button onClick={()=>scroll(scene-1)}><ArrowLeft size={18}/> {scene===2?'How it works':'Overview'}</button>
        <span>Local simulation · No real money</span>
        <button onClick={()=>scroll(scene===1?2:0)}>{scene===1?'Recovery':'Back to top'}{scene===1?<ArrowDown size={18}/>:<ArrowUp size={18}/>}</button>
      </div>}
      {scene!==0 && presetError && <p className="studio-error" role="alert">{presetError}</p>}
      <div className="progress" aria-hidden="true"/>
    </div>
  </div>
}
