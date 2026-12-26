// Companion to virtual-phones.ps1. Never address a physical device or accept a caller-supplied serial.
import {spawn,spawnSync} from 'node:child_process'
import {randomUUID,randomInt,createHash} from 'node:crypto'
import {writeFileSync,rmSync,mkdtempSync,readFileSync} from 'node:fs'
import {join,resolve} from 'node:path'
import {setTimeout as delay} from 'node:timers/promises'
import assert from 'node:assert/strict'

const adb=resolve('.tools/android/platform-tools/adb.exe')
const A='emulator-5560',B='emulator-5562'
const app='dev.offlinecbdc.relay'
const recipient=String(randomInt(8000000000,10000000000))
const paired=process.env.RELAY_MOBILE_LAB==='true' && process.env.RELAY_PAIR_LAB==='true'
const runner=app+'.test/'+app+'.VirtualRun'
const png='/data/local/tmp/relay-in.png'
function invoke(id,...args){
  assert.ok(id===A||id===B)
  const result=spawnSync(adb,['-s',id,...args],{encoding:'utf8',windowsHide:true,timeout:25000})
  if(result.status!==0)throw Error('ADB operation failed on '+id+' ('+args[0]+')')
  return result.stdout.trim()
}
function validate(id){
  const name=invoke(id,'emu','avd','name').split(/\s+/)[0]
  assert.equal(name,'RelayLab'+id.slice(-4))
  assert.equal(invoke(id,'shell','getprop','ro.hardware'),'ranchu')
  assert.equal(invoke(id,'shell','getprop','sys.boot_completed'),'1')
}
function network(id,online){
  validate(id)
  invoke(id,'shell','cmd','connectivity','airplane-mode','enable')
  invoke(id,'shell','svc','wifi','disable')
  invoke(id,'shell','svc','data','disable')
  if(invoke(id,'reverse','--list').includes('tcp:8443 tcp:8443'))invoke(id,'reverse','--remove','tcp:8443')
  if(online)invoke(id,'reverse','--no-rebind','tcp:8443','tcp:8443')
  else {
    assert.equal(invoke(id,'reverse','--list'),'')
    assert.equal(invoke(id,'shell','settings','get','global','airplane_mode_on'),'1')
    assert.equal(invoke(id,'shell','ip','route','show','default'),'')
  }
}
function provision(id,pin){
  validate(id)
  if(invoke(id,'shell','pm','list','packages',app))throw Error('Use a fresh read-only emulator. Refusing to replace app data.')
  invoke(id,'shell','settings','put','system','screen_off_timeout','1800000')
  invoke(id,'shell','input','keyevent','KEYCODE_WAKEUP')
  invoke(id,'shell','wm','dismiss-keyguard')
  const configured=invoke(id,'shell','locksettings','set-pin',pin)
  if(!configured.includes('set to'))throw Error('Unable to provision a disposable guest lock')
  for(const path of ['debug/app-debug.apk','androidTest/debug/app-debug-androidTest.apk']){
    const install=invoke(id,'install','-t',resolve('android/app/build/outputs/apk',path))
    assert.ok(install.includes('Success'),'Test installation failed')
  }
}
// Optional test fixture for two fresh, disposable AOSP API 31 guests.
// Only confirm the matching six-digit pairing dialogs on this named pair.
async function pairGuests(){
  const screen=id=>{
    validate(id)
    const xml=invoke(id,'shell','uiautomator dump /data/local/tmp/relay-ui.xml >/dev/null && cat /data/local/tmp/relay-ui.xml')
    return Array.from(xml.matchAll(/<node [^>]+>/g),([tag])=>{
      const field=key=>tag.match(new RegExp(' '+key+'="([^"]*)"'))?.[1]
      return {text:field('text'),bounds:field('bounds'),pkg:field('package')}
    }).filter(item=>item.text && item.pkg==='com.android.settings')
  }
  const tap=(id,item)=>{
    assert.ok(item && item.pkg==='com.android.settings')
    const [x,y,x2,y2]=item.bounds.match(/\d+/g).map(Number)
    invoke(id,'shell','input','tap',String((x+x2)>>1),String((y+y2)>>1))
  }
  const waitFor=async(id,label)=>{
    for(let i=0;i<5;i++){
      const rows=screen(id)
      if(rows.some(row=>row.text===label))return rows
      await delay(600)
    }
    throw Error('Missing virtual Settings control '+label)
  }
  for(const id of [A,B]){
    validate(id)
    invoke(id,'shell','am','start','-a','android.settings.BLUETOOTH_SETTINGS')
    const rows=await waitFor(id,'Pair new device')
    tap(id,rows.find(item=>item.text==='Pair new device'))
  }
  const name='Android SDK built for x86_64'
  let choices=await waitFor(A,'Available devices')
  for(let n=0;n<5 && choices.filter(row=>row.text===name).length<2;n++){
    await delay(900)
    choices=await waitFor(A,'Available devices')
  }
  const peers=choices.slice(choices.findIndex(row=>row.text==='Available devices')+1).filter(row=>row.text===name)
  assert.equal(peers.length,1,'Expected exactly one other test guest')
  tap(A,peers[0])
  await delay(1800)
  const left=await waitFor(A,'Bluetooth pairing code'),right=await waitFor(B,'Bluetooth pairing code')
  const pin=rows=>rows.find(row=>/^\d{6}$/.test(row.text))?.text
  assert.ok(pin(left) && pin(left)===pin(right),'Virtual pairing failed')
  for(const [id,rows] of [[A,left],[B,right]]){
    assert.ok(rows.some(row=>row.text==='Pair with '+name+'?'))
    tap(id,rows.find(row=>row.text.toUpperCase()==='PAIR'))
  }
  await delay(2500)
  for(const id of [A,B]){
    const status=invoke(id,'shell','dumpsys','bluetooth_manager')
    assert.ok(status.split('Bonded devices:')[1]?.split('\n')[1]?.includes(name),'Guest bond missing')
    invoke(id,'shell','input','keyevent','KEYCODE_HOME')
  }
  console.log('Confirmed matching Android pairing codes on the two lab guests.')
}
function readImage(id){
  validate(id)
  const image=spawnSync(adb,['-s',id,'exec-out','run-as',app,'cat','files/handoff.png'],{windowsHide:true,timeout:15000})
  assert.equal(image.status,0)
  return image.stdout
}
function transfer(from,to,temp){
  const file=join(temp,'code.png')
  const data=readImage(from)
  assert.ok(data.length<1000000 && data.readUInt32BE(0)===0x89504e47)
  writeFileSync(file,data)
  invoke(to,'push',file,png)
  invoke(to,'shell',"cat "+png+" | run-as "+app+" sh -c 'cat > files/handoff.png'")
  assert.ok(data.equals(readImage(to)),'Incomplete QR transfer')
  rmSync(file)
  return createHash('sha256').update(data).digest('hex')
}

export async function step(id,name,pin,password,issuer,gatt=false){
  validate(id)
  // Force a new wallet process for every stage. No clearing of data or regeneration of a purchase.
  invoke(id,'shell','am','force-stop',app)
  const args=['-s',id,'shell','am','instrument','-w','-e','step',name]
  if(['sender','receiver','syncSender','syncReceiver'].includes(name))args.push('-e','password',password,'-e','issuer',issuer)
  if(process.env.RELAY_MOBILE_LAB==='true')args.push('-e','mobile','true','-e','recipient',recipient)
  if(paired)args.push('-e','paired','true')
  if(gatt)args.push('-e','gatt','true')
  const inbox=process.env.RELAY_ENROLLMENT_OTP_DIR
  let waiting=!!inbox && process.env.RELAY_MOBILE_LAB==='true' && ['sender','receiver'].includes(name)
  if(waiting)args.push('-e','otp','true')
  const job=spawn(adb,[...args,runner],{windowsHide:true,stdio:['ignore','pipe','pipe']})
  let output='',done=false
  job.stdout.on('data',chunk=>output+=chunk)
  job.stderr.resume()
  job.on('close',()=>done=true)
  const started=Date.now(),confirmed=new Set()
  while(!done && Date.now()-started<100000){
    await delay(450)
    if(done)break
    if(waiting){
      const nonce=invoke(id,'shell','run-as '+app+" sh -c 'if test -f files/challenge.txt; then cat files/challenge.txt; fi'")
      if(!nonce)continue
      assert.match(nonce,/^[a-f0-9-]{36}$/)
      const answer=readFileSync(join(inbox,nonce+'.relay-otp'),'utf8').split(' ')[1]
      if(!/^\d{6}$/.test(answer))throw Error('Invalid test inbox')
      const result=spawnSync(adb,['-s',id,'shell','-T','run-as',app,'sh','-c',"'cat > files/answer.txt'"],
        {input:answer,windowsHide:true,timeout:5000})
      if(result.status!==0)throw Error('Test inbox unavailable')
      waiting=false
      console.log('Delivered a local enrollment code to the test APK.')
    }
    const windows=invoke(id,'shell','dumpsys','window')
    const focus=windows.match(/mCurrentFocus=Window\{(\w+) u0 BiometricPrompt\}/)?.[1]
    if(focus && !confirmed.has(focus) && /mFocusedApp=.*dev\.offlinecbdc\.relay\/.PeerActivity/.test(windows)){
      if(confirmed.size>=(name==='sender'?3:1))throw Error('Unexpected authentication request')
      await delay(650)
      const active=invoke(id,'shell','dumpsys','window')
      if(!active.includes('mCurrentFocus=Window{'+focus+' u0 BiometricPrompt}') ||
         !/mFocusedApp=.*dev\.offlinecbdc\.relay\/.PeerActivity/.test(active))continue
      confirmed.add(focus)
      // The cancellation test triggers the app's CancellationSignal. Never submit its PIN.
      if(name!=='cancel')invoke(id,'shell','input','keyevent',...Array.from(pin,c=>'KEYCODE_'+c),'KEYCODE_ENTER')
    }
  }
  if(!done){job.kill();throw Error('No result for '+name)}
  const value=key=>output.match(new RegExp('INSTRUMENTATION_RESULT: '+key+'=([^\\r\\n]+)'))?.[1].trim()
  if(value('passed')!==name || !output.includes('INSTRUMENTATION_CODE: -1')){
    throw Error([name,value('phase'),value('problem'),value('notice')].filter(Boolean).join(' · '))
  }
  console.log('Passed',name,'in',Date.now()-started,'ms, prompts',confirmed.size)
  return {purchase:value('purchase'),journal:value('journal'),transport:value('transport'),
    expected:value('expected'),received:value('received')}
}

async function exchange(pin,password,issuer){
  assert.match(issuer,/^[a-zA-Z0-9_-]{43}$/)
  const temp=mkdtempSync(resolve('.tools/virtual-qr-'))
  const stage=(id,name,gatt=false)=>step(id,name,pin,password,issuer,gatt)
  const radio=async(from,to,kind,gatt=false)=>{
    const sending=stage(from,'bleShare',gatt)
    // Let the paired phone publish the service before initiating its secure socket.
    if(paired)await delay(2300)
    const [sent,read]=await Promise.all([sending,stage(to,'bleRead',gatt)])
    if(read.transport!=='delivered'){
      console.log('No secure emulator Bluetooth delivery. Using the saved QR.')
      return false
    }
    assert.ok(sent.expected)
    assert.equal(read.received,sent.expected)
    assert.equal(read.purchase,sent.purchase,'Bluetooth purchase mismatch')
    console.log('Verified',kind,'over',gatt?'paired GATT':paired?'paired RFCOMM':'BLE')
    return read
  }
  let delivered=false
  try{
    for(const id of [A,B])network(id,true)
    await stage(A,'sender')
    await stage(B,'receiver')
    for(const id of [A,B])network(id,false)
    console.log('Both guests in airplane mode. Wi-Fi, mobile data and reverse mappings off.')
    const invoice=await stage(B,'request')
    assert.ok(invoice.purchase)
    transfer(B,A,temp)
    if(process.env.RELAY_MOBILE_LAB==='true')await stage(A,'wrongNumber')
    await stage(A,'altered')
    await stage(A,'cancel')
    if(process.env.RELAY_MOBILE_LAB==='true'){
      const supportsBle=id=>invoke(id,'shell','pm','list','features').includes('feature:android.hardware.bluetooth_le')
      if([A,B].every(supportsBle)){
        for(const id of [A,B]){
          for(const permission of ['SCAN','CONNECT','ADVERTISE'])
            invoke(id,'shell','pm','grant',app,'android.permission.BLUETOOTH_'+permission)
          // On API 31 the shell command can exit before the adapter is up. Check the
          // actual state after airplane mode, without restoring any network route.
          invoke(id,'shell','svc bluetooth enable >/dev/null 2>&1; settings get global bluetooth_on')
          const ready=()=>/state: ON\b/.test(invoke(id,'shell','dumpsys','bluetooth_manager'))
          for(let i=0;i<12&&!ready();i++)await delay(500)
          console.log(id,'Bluetooth adapter',ready()?'on':'unavailable')
          assert.equal(invoke(id,'shell','settings','get','global','airplane_mode_on'),'1')
          assert.equal(invoke(id,'shell','ip','route','show','default'),'')
          assert.equal(invoke(id,'reverse','--list'),'')
        }
        delivered=await radio(B,A,'request')
      } else console.log('Guest BLE unsupported. Using the saved QR.')
    }
    const paid=delivered || await stage(A,'pay')
    assert.equal(paid.purchase,invoice.purchase)
    const original=transfer(A,B,temp)
    if(delivered)delivered=await radio(A,B,'payment')
    const accepted=delivered || await stage(B,'accept')
    assert.equal(accepted.purchase,invoice.purchase)
    // Withhold the receipt, kill the sender process and compare its regenerated payment image.
    const resumed=await stage(A,'resume')
    assert.equal(resumed.purchase,invoice.purchase)
    assert.equal(createHash('sha256').update(readImage(A)).digest('hex'),original)
    transfer(B,A,temp)
    if(delivered)delivered=await radio(B,A,'receipt')
    assert.equal((await stage(A,'receipt')).purchase,invoice.purchase)
    await stage(A,'park')
    await stage(B,'park')
    const next=await stage(B,'nextRequest')
    assert.ok(next.purchase && next.purchase!==invoice.purchase)
    transfer(B,A,temp)
    const testGatt=paired && process.env.RELAY_GATT_LAB==='true'
    const nextPaid=testGatt && await radio(B,A,'next request',true)
    assert.equal((nextPaid || await stage(A,'nextPay')).purchase,next.purchase)
    transfer(A,B,temp)
    const nextAccepted=nextPaid && await radio(A,B,'next payment',true)
    assert.equal((nextAccepted || await stage(B,'nextAccept')).purchase,next.purchase)
    // Drop the second receipt completely. Only an authenticated server lookup may recover it.
    for(const id of [A,B])network(id,false)
    network(B,true)
    const receiver=await stage(B,'syncReceiver')
    network(A,true)
    const sender=await stage(A,'syncSender')
    assert.ok(receiver.journal)
    assert.equal(sender.journal,receiver.journal)
    console.log('Two purchases and matching journals. Sender 4539.00, receiver 5461.00 simulated INR.')
    if(paired)assert.ok(delivered,'Incomplete Bluetooth Classic delivery. Check QR fallback.')
    if(testGatt)assert.ok(nextAccepted,'Incomplete paired BLE delivery. Check QR fallback.')
  }finally{
    rmSync(temp,{recursive:true,force:true})
  }
}

if(import.meta.main){
  const issuer=process.argv[2]
  assert.match(issuer,/^[a-zA-Z0-9_-]{43}$/)
  const pin=String(randomInt(100000,1000000))
  for(const id of [A,B])provision(id,pin)
  if(paired)await pairGuests()
  const mobile=process.env.RELAY_MOBILE_LAB==='true'
  if(mobile)console.log('Using synthetic mobile accounts with a funded offline wallet.')
  await exchange(pin,mobile?'Lab9'+randomUUID():randomUUID(),issuer)
}
