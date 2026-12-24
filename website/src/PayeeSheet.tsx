import {useEffect,useRef,useState} from 'react'
import jsQR from 'jsqr'
import {Camera,ImagePlus} from 'lucide-react'
import {parsePayee,type Method,type Payee} from './recipient'

function decode(source:CanvasImageSource,w:number,h:number){
  const canvas=document.createElement('canvas'),scale=Math.min(1,1100/Math.max(w,h))
  canvas.width=w*scale;canvas.height=h*scale
  const ctx=canvas.getContext('2d',{willReadFrequently:true})!
  ctx.drawImage(source,0,0,canvas.width,canvas.height)
  return jsQR(ctx.getImageData(0,0,canvas.width,canvas.height).data,canvas.width,canvas.height)?.data
}

export function Recipient({method,onChoose}:{method:Method,onChoose:(payee:Payee)=>void}){
  const video=useRef<HTMLVideoElement>(null),file=useRef<HTMLInputElement>(null)
  const [error,report]=useState(''),[scanning,start]=useState(false)
  const mobile=method==='Mobile Number'
  function useAddress(value:string){
    try{onChoose(parsePayee(method,value))}catch(e){report((e as Error).message)}
  }
  useEffect(()=>{
    if(!scanning)return
    let closed=false,stream:MediaStream|undefined,timer:number|undefined
    async function scan(){
      try{
        const input=await navigator.mediaDevices.getUserMedia({video:{facingMode:{ideal:'environment'}},audio:false})
        if(closed){input.getTracks().forEach(t=>t.stop());return}
        stream=input
        const player=video.current!
        player.srcObject=input
        await player.play()
        if(closed)return
        timer=window.setInterval(()=>{
          if(player.readyState<2||!player.videoWidth)return
          const data=decode(player,player.videoWidth,player.videoHeight)
          if(data){start(false);useAddress(data)}
        },300)
      }catch{if(!closed){start(false);report('Camera unavailable. Allow camera access or choose a QR image.')}}
    }
    scan()
    return ()=>{closed=true;clearInterval(timer);stream?.getTracks().forEach(t=>t.stop())}
  },[scanning])
  async function read(image:File){
    report('');start(false)
    if(image.size>6000000||!['image/png','image/jpeg','image/webp'].includes(image.type)){
      report('Choose a PNG, JPG or WebP under 6 MB.');return
    }
    try{
      const bitmap=await createImageBitmap(image)
      try{
        const data=decode(bitmap,bitmap.width,bitmap.height)
        if(data)useAddress(data)
        else report('No QR code found. Try a clearer image.')
      }finally{bitmap.close()}
    }catch{report('Unable to read the image.')}
  }
  return <>
    {method==='Scan & Pay'?<>
      <p>Scan a UPI payment QR. The image stays on this device.</p>
      {scanning&&<video ref={video} playsInline muted aria-label="Camera preview"/>}
      <button className="choice" onClick={()=>{start(!scanning);report('')}}><Camera/>{scanning?'Stop camera':'Use camera'}</button>
      <button className="choice" onClick={()=>file.current?.click()}><ImagePlus/>Choose QR image</button>
      <input hidden type="file" ref={file} accept="image/png,image/jpeg,image/webp" onChange={e=>{
        const image=e.target.files?.[0];e.target.value='';if(image)read(image)
      }}/>
    </>:<form onSubmit={e=>{e.preventDefault();useAddress(String(new FormData(e.currentTarget).get('address')))}} >
      <label>{method}<input required autoFocus name="address" inputMode={mobile?'tel':'email'}
        placeholder={mobile?'+91 9XXXX XXXXX':'name@bank'} maxLength={mobile?18:97} autoComplete="off" autoCapitalize="none" spellCheck={false}/></label>
      <button className="primary">Use recipient</button>
    </form>}
    <p>Demo only. RELAY checks the format locally. No bank lookup or real payment.</p>
    {error&&<p role="alert">{error}</p>}
  </>
}
