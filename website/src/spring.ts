import {useEffect, useRef, useState} from 'react'

type Ctx = CanvasRenderingContext2D
type Wave = { x:number; y:number; at:number; size:number }
const clamp=(v:number)=>Math.max(0,Math.min(1,v))
const smooth=(v:number)=>{const t=clamp(v);return t*t*(3-2*t)}
const tau=Math.PI*2
const reduced='(prefers-reduced-motion: reduce)'
const portrait='(max-aspect-ratio:4/5)'
let firstVisit=!['#wallet','#activity'].includes(location.hash)

// Registration points on each branch, in the original artwork's coordinates.
// [flower centre x, y, radius, delay] follows the direction of growth.
type Bud=[number,number,number,number]
const wide:Bud[]=[
  [150,344,57,.01],[258,441,58,.21],[100,630,86,.17],[210,695,55,.27],[93,187,66,.31],
  [1723,364,96,0],[1687,470,78,.12],[1580,553,66,.19],[1517,513,69,.28],
  [1467,568,67,.34],[1389,604,58,.39],[1353,544,48,.45],[1406,670,53,.5],
  [1339,645,55,.53],[1284,646,43,.62],[1616,758,100,.5],[37,46,96,.32]
]
const tall:Bud[]=[
  [75,1193,67,.03],[167,1270,56,.28],[94,1544,65,.19],[201,1621,64,.34],
  [819,981,89,.05],[750,1016,56,.19],[667,1146,65,.22],[598,1124,75,.33],
  [572,1168,55,.41],[547,1235,56,.49],[490,1153,57,.51],[465,1219,52,.61],
  [779,1414,45,.39],[831,1752,76,.55]
]

// Project a spreading wave packet onto the shallow water plane. The crests
// travel at different speeds and lose height with distance from the impact.
function wave(c:Ctx, source:Wave, now:number){
  const age=now-source.at
  if(age<0||age>2.3)return
  const w=c.canvas.width,h=c.canvas.height
  const span=Math.min(w,h*1.35)*source.size
  c.save()
  c.translate(w*source.x,h*source.y)
  c.scale(1,.19+.13*source.y)
  for(let i=0;i<5;i++){
    const t=age-i*.078
    if(t<=0)break
    const r=span*(t*.54/(1+.33*t))*(1-i*.043)
    const amp=smooth(t*11)*(1-smooth(age/1.84))/(1+i*.56)
    const width=Math.min(r*.62,span*(.014+.021*t))
    const g=c.createRadialGradient(0,0,r-width,0,0,r+width)
    g.addColorStop(0,'#2a321600')
    g.addColorStop(.28,'#1a312e6b')
    g.addColorStop(.48,'#edffeb20')
    g.addColorStop(.58,'#fffce870')
    g.addColorStop(.73,'#c9fadd25')
    g.addColorStop(1,'#244d3400')
    c.globalAlpha=amp
    c.fillStyle=g
    c.fillRect(-r-width,-r-width,(r+width)*2,(r+width)*2)
    c.strokeStyle='#fffde9'
    c.lineWidth=Math.max(1,width*.1)
    // Break up the glints where the wave crosses a small surface current.
    for(const angle of [.48,1.4,3.97,5.42]){
      c.beginPath()
      for(let k=0;k<=28;k++){
        const a=angle-.32+k*.023+t*.12
        const radius=r+width*(.16+.11*Math.sin(a*13+t*5)+.08*Math.cos(a*26-i))
        c.lineTo(radius*Math.cos(a),radius*Math.sin(a))
      }
      c.stroke()
    }
  }
  c.restore()
}

// A drifting petal reaches terminal speed, rolls in the breeze, then comes
// to rest exactly where the floating petal is in the final photograph.
function drift(c:Ctx,t:number,from:number[],to:number[],direction:number){
  if(t<0||t>1.18)return
  const w=c.canvas.width,h=c.canvas.height
  const u=clamp(t),air=Math.sin(Math.PI*u)
  const roll=Math.sin(11*u+.35*direction)*air
  const x=from[0]+(to[0]-from[0])*smooth(u)+direction*.052*air*Math.sin(8*u)
  const fall=(u-(1-Math.exp(-5*u))/5)/.80135
  const y=from[1]+(to[1]-from[1])*fall+.029*air*roll
  const size=Math.min(w*.022,h*.036)
  c.save()
  c.globalAlpha=smooth(u*9)*(1-smooth((t-.96)/.22))
  c.translate(x*w,y*h)
  c.rotate(direction*(air*1.12+roll*.82))
  c.scale(size,size*(.39+.42*roll+.24*air))
  const light=c.createLinearGradient(0,-1,0,1)
  light.addColorStop(0,'#fffbdf')
  light.addColorStop(.47,'#ffdbd8')
  light.addColorStop(1,'#c87885')
  c.fillStyle=light
  c.beginPath()
  c.moveTo(-1,0)
  c.bezierCurveTo(-.23,-.94,.84,-1.18,.93,-.16)
  c.lineTo(.79,0)
  c.bezierCurveTo(1.05,.76,.12,1.2,-1,0)
  c.fill()
  c.restore()
}

// Five petal silhouettes hinge out from each bud. Perspective foreshortening
// changes their projected length. The full photograph is visible underneath.
function bloom(c:Ctx,[x,y,size,delay]:Bud,age:number){
  const time=(age-delay)/.83
  if(time<=0)return
  c.save()
  c.translate(x,y)
  c.rotate(x*.05)
  const open=smooth(time)
  c.globalAlpha=smooth(time*4)
  for(let i=0;i<5;i++){
    const theta=1.46*smooth((time-i*.035)*1.32)
    const length=size*Math.sin(theta)*1.05
    const width=size*(.08+.48*open)
    c.rotate(tau/5)
    c.beginPath()
    c.moveTo(0,0)
    c.bezierCurveTo(-width*.62,-length*.2,-width*1.35,-length*1.14,0,-length*.94)
    c.bezierCurveTo(width*1.35,-length*1.1,width*.6,-length*.23,0,0)
    c.fillStyle='#000'
    c.fill()
  }
  const radius=size*(.08+open*1.43)
  const edge=c.createRadialGradient(0,0,0,0,0,radius)
  edge.addColorStop(0,'black')
  edge.addColorStop(.7,'#000c')
  edge.addColorStop(1,'transparent')
  c.fillStyle=edge
  c.fillRect(-radius,-radius,2*radius,2*radius)
  c.restore()
}

function garden(c:Ctx,t:number,pool:HTMLImageElement,stones:HTMLImageElement,isTall:boolean){
  const w=c.canvas.width,h=c.canvas.height
  if(t>2.68)return
  c.save()
  if(t<1.45){
    const sw=Math.min(pool.width,pool.height*w/h)
    c.drawImage(pool,(pool.width-sw)/2,0,sw,pool.height,0,0,w,h)
    // The waterline recedes up the banks, with the nearer stones appearing first.
    const line=1.28-1.65*smooth((t-.44)/.99)
    const mask=c.createLinearGradient(0,h*line,w*.04,h*(line+.32))
    mask.addColorStop(0,'transparent')
    mask.addColorStop(1,'black')
    c.globalCompositeOperation='destination-out'
    c.fillStyle=mask
    c.fillRect(0,0,w,h)
    c.globalCompositeOperation='destination-over'
  }
  c.globalAlpha=1-smooth((t-1.93)/.75)
  c.drawImage(stones,0,0,w,h)
  if(t>1.04){
    c.globalCompositeOperation='destination-out'
    const [width,height]=isTall?[852,1846]:[1774,887]
    c.scale(w/width,h/height)
    for(const point of isTall?tall:wide)bloom(c,point,t-1.04)
  }
  c.restore()
}

function picture(src:string){
  const img=new Image()
  img.src=src
  return img.decode().then(()=>img)
}

export const cardStart=3.66
const finishTime=4.85
type Phase='loading'|'playing'|'complete'
export function useSpring(){
  const canvas=useRef<HTMLCanvasElement>(null)
  const [phase,setPhase]=useState<Phase>(()=>firstVisit&&!matchMedia(reduced).matches?'loading':'complete')
  const clock=useRef(phase==='complete'?-Infinity:Infinity)
  const play=useRef<()=>void>(()=>{})
  const skip=useRef<()=>void>(()=>{})

  useEffect(()=>{
    firstVisit=false
    const el=canvas.current!,ctx=el.getContext('2d')
    const motion=matchMedia(reduced),tall=matchMedia(portrait)
    let active=true,frame=0,generation=0
    let images:HTMLImageElement[]=[]
    let waves:Wave[]=[]
    function finish(){
      generation++
      clock.current=-Infinity
      cancelAnimationFrame(frame)
      frame=0
      waves=[]
      images=[]
      ctx?.clearRect(0,0,el.width,el.height)
      setPhase('complete')
    }
    function draw(now:number){
      frame=0
      if(!active||!ctx)return
      const seconds=now/1000
      const t=seconds-clock.current
      ctx.clearRect(0,0,el.width,el.height)
      if(images.length){
        garden(ctx,t,images[0],images[1],tall.matches)
        if(t>=finishTime)return finish()
      }
      waves=waves.filter(w=>seconds-w.at<2.3)
      for(const ripple of waves)wave(ctx,ripple,seconds)
      if(images.length){
        drift(ctx,(t-1.63)/1.12,tall.matches?[.18,.68]:[.15,.49],tall.matches?[.265,.74]:[.38,.70],1)
        drift(ctx,(t-2.03)/1.57,tall.matches?[.75,.57]:[.87,.53],[.51,.78],-1)
      }
      if(waves.length||images.length)frame=requestAnimationFrame(draw)
    }
    function size(){
      const scale=Math.min(1.5,devicePixelRatio,1700/Math.max(el.clientWidth,el.clientHeight))
      el.width=Math.round(el.clientWidth*scale)
      el.height=Math.round(el.clientHeight*scale)
    }
    function begin(){
      if(!ctx||motion.matches)return finish()
      const turn=++generation
      clock.current=Infinity
      setPhase('loading')
      const suffix=tall.matches?'-portrait.webp':'.webp'
      Promise.all([picture('/pool.webp'),picture('/buds'+suffix),picture('/spring'+suffix)]).then(plates=>{
        if(!active||turn!==generation)return
        images=plates
        const start=performance.now()/1000
        clock.current=start
        waves=[{x:.51,y:.77,at:start-.11,size:.84},{x:.41,y:.55,at:start+.29,size:.53},
          {x:.61,y:.67,at:start+1.12,size:.31},
          {x:tall.matches ? .265 : .38,y:tall.matches ? .74 : .70,at:start+2.75,size:.17},
          {x:.51,y:.78,at:start+3.60,size:.36}]
        setPhase('playing')
        cancelAnimationFrame(frame)
        draw(performance.now())
      }).catch(()=>{if(active&&generation===turn)finish()})
    }
    function drop(e:globalThis.PointerEvent){
      if(motion.matches||!ctx||e.button!==0||(e.target as Element).closest('button'))return
      const box=el.getBoundingClientRect()
      const x=(e.clientX-box.left)/box.width,y=(e.clientY-box.top)/box.height
      if(x<.16||x>.84||y<.14||y>.94)return
      waves=[...waves.slice(-4),{x,y,size:.39,at:performance.now()/1000}]
      if(!frame)frame=requestAnimationFrame(draw)
    }
    function interrupt(){if(clock.current!==-Infinity)finish()}
    function onKey(e:KeyboardEvent){if(e.key==='Escape'||e.key==='Tab')interrupt()}
    function scrolled(){if(scrollY>4)interrupt()}
    play.current=begin
    skip.current=finish
    const observer=new ResizeObserver(size)
    observer.observe(el)
    size()
    const stage=el.closest('.stage') as HTMLElement
    stage.addEventListener('pointerdown',drop)
    window.addEventListener('keydown',onKey)
    window.addEventListener('scroll',scrolled,{passive:true})
    motion.addEventListener('change',finish)
    tall.addEventListener('change',interrupt)
    if(clock.current!==-Infinity)begin()
    return ()=>{
      active=false
      cancelAnimationFrame(frame)
      observer.disconnect()
      stage.removeEventListener('pointerdown',drop)
      window.removeEventListener('scroll',scrolled)
      window.removeEventListener('keydown',onKey)
      motion.removeEventListener('change',finish)
      tall.removeEventListener('change',interrupt)
    }
  },[])
  return {canvas,phase,clock,skip:()=>skip.current(),play:()=>play.current()}
}
