// Three real WebRTC endpoints in separate Chromium contexts. The same runner-local
// Edge Function handles admission and signaling. No production service is called.
import {chromium} from 'playwright'
import assert from 'node:assert/strict'
import {randomBytes} from 'node:crypto'
import path from 'node:path'
const endpoint=process.env.API_URL
assert.equal(endpoint,'http://127.0.0.1:54321')
const browser=await chromium.launch({args:['--use-fake-device-for-media-stream','--use-fake-ui-for-media-stream','--autoplay-policy=no-user-gesture-required']})
const clients=[],errors=[],signalErrors=[]
let relay=false
const origin='https://telefon.invalid'
async function call(token,action,data={}){
  const res=await fetch(endpoint+'/functions/v1/th-groups',{method:'POST',headers:{apikey:process.env.ANON_KEY,'Content-Type':'application/json'},body:JSON.stringify({token,action,...data})})
  const obj=await res.json()
  if(!res.ok){
    if(action==='signal')signalErrors.push({error:obj.error,kind:data.data?.sdp?.type||'candidate',descriptionLength:data.data?.sdp?.sdp?.length||0})
    throw Error(action+' '+obj.error)
  }
  if(action==='ice'){
    if(!relay)return {servers:[],relay:false}
    const servers=obj.servers.filter(x=>x.username&&Array.isArray(x.urls)&&x.urls.length===1&&x.urls[0]==='turn:127.0.0.1:3478?transport=udp')
    assert.ok(servers.length===1&&obj.relay,'local relay credentials required')
    assert.ok(Number(servers[0].username.split(':')[0])>Date.now()/1000+600)
    return {servers,relay:true}
  }
  return obj
}
async function client(i){
  const context=await browser.newContext({timezoneId:i===1?'America/New_York':'Asia/Tokyo',viewport:{width:i===1?390:650,height:810}})
  const page=await context.newPage()
  const token=randomBytes(32).toString('hex')
  await page.route('**/*',async r=>{
    const u=new URL(r.request().url())
    if(u.origin===origin&&/^\/[a-z]+\.(html|css|js)$/.test(u.pathname)){
      return r.fulfill({path:path.resolve('native',u.pathname.slice(1))})
    }
    return r.abort()
  })
  page.on('pageerror',e=>errors.push(e.message))
  await page.addInitScript(()=>{
    window.chrome=window.chrome||{}
    window.chrome.webview={
      addEventListener(){},
      postMessage({id,op,value}){
        const answers={boot:{testing:true,session:''},commands:[],identity:true,call:true,ready:true}
        queueMicrotask(()=>window.THReply({id,value:answers[op]}))
      }
    }
  })
  await page.exposeFunction('invoke',(action,data)=>call(token,action,data))
  await page.goto(origin+'/index.html')
  await page.locator('#code').waitFor()
  await page.locator('#code').fill('۱۳۹۵')
  await page.getByText('اجرای فرمان',{exact:true}).click()
  await page.getByText('ایجاد اتاق',{exact:true}).click()
  await page.getByText('بله',{exact:true}).click()
  assert.equal(await page.getByPlaceholder('نام خانوادگی').count(),1)
  await page.locator('#back').click()
  await page.getByText('ایجاد اتاق',{exact:true}).click()
  await page.getByText('خیر',{exact:true}).click()
  assert.equal(await page.getByPlaceholder('نام خانوادگی').count(),0)
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth),true)
  const day=await page.evaluate(async()=>{
    const {date,validCode,persianDay}=await import('./core.js')
    if(validCode('*112')||validCode('1395')||validCode('911')||!validCode('5050'))throw Error('policy')
    if(persianDay('۱۴۰۵/۰۹/۲۲')!=='2026-12-13'||persianDay('1403/12/30')!=='2025-03-20')throw Error('Persian day search')
    let invalid=false;try{persianDay('1404/12/30')}catch{invalid=true};if(!invalid)throw Error('invalid leap day accepted')
    return [date('2025-03-20T20:29:00Z'),date('2025-03-20T20:30:00Z')]
  })
  assert.ok(day[0].includes('۱۴۰۳/۱۲/۳۰')&&day[1].includes('۱۴۰۴/۰۱/۰۱'),JSON.stringify(day))
  await page.evaluate(async()=>{
    const {Voice}=await import('./media.js')
    window.session=crypto.randomUUID()
    window.voice=new Voice(window.invoke,session,()=>{})
    window.sync=async()=>voice.sync(await invoke('sync',{session,cursor:voice.cursor}))
    window.stats=async()=>{
      const tracks=[]
      for(const {pc} of voice.peers.values()){
        let n=0
        for(const x of (await pc.getStats()).values())if(x.type==='inbound-rtp'&&x.kind==='audio')n+=x.packetsReceived
        tracks.push([pc.connectionState,n])
      }
      return tracks
    }
  })
  return {page,token}
}
try{
  for(let i=0;i<3;i++)clients.push(await client(i))
  console.log('PASS: native keypad, conditional name fields, Iran midnight and local policy')
  const host=clients[0]
  const info=await call(host.token,'create',{chat:false})
  for(const other of clients.slice(1)){
    const join=await call(other.token,'join',{code:info.code})
    await call(host.token,'accept',{target:join.me})
  }
  async function all(fn){return Promise.all(clients.map(c=>c.page.evaluate(fn)))}
  const tick=()=>all(()=>sync())
  await tick()
  assert.deepEqual(await all(()=>!!voice.track),[false,false,false])
  await all(()=>voice.microphone())
  let stats
  for(let i=0;i<25;i++){
    await tick()
    await new Promise(resolve=>setTimeout(resolve,500))
    stats=await all(()=>window.stats())
    if(stats.every(tracks=>tracks.length===2&&tracks.every(([state,n])=>state==='connected'&&n>8)))break
  }
  console.log('RTP peers and received packet counts',JSON.stringify(stats))
  console.log('Sanitized signaling rejection diagnostics',JSON.stringify(signalErrors.slice(0,20)))
  assert.ok(stats.every(tracks=>tracks.length===2&&tracks.every(([state,n])=>state==='connected'&&n>8)))
  await all(()=>voice.stop())
  assert.deepEqual(await all(()=>!!voice.track||voice.active),[false,false,false])
  if(process.env.TH_LOCAL_RELAY==='1'){
    // Reconnect all three approved members without sharing their credentials.
    // Force TURN in the test runtime and verify the actual selected candidates.
    relay=true
    await all(async()=>{
      const {Voice}=await import('./media.js')
      const Original=window.RTCPeerConnection
      window.RTCPeerConnection=class extends Original{
        constructor(config){super({...config,iceTransportPolicy:'relay'})}
      }
      window.session=crypto.randomUUID()
      window.voice=new Voice(window.invoke,session,()=>{})
    })
    await tick()
    await all(()=>voice.microphone())
    for(let i=0;i<32;i++){
      await tick()
      await new Promise(resolve=>setTimeout(resolve,450))
      stats=await all(()=>window.stats())
      if(stats.every(tracks=>tracks.length===2&&tracks.every(([state,n])=>state==='connected'&&n>8)))break
    }
    console.log('Relayed RTP peers and received packet counts',JSON.stringify(stats))
    assert.ok(stats.every(tracks=>tracks.length===2&&tracks.every(([state,n])=>state==='connected'&&n>8)))
    const routes=await all(async()=>{
      const pairs=[]
      for(const {pc} of voice.peers.values()){
        const stats=await pc.getStats()
        const transport=[...stats.values()].find(x=>x.type==='transport'&&x.selectedCandidatePairId)
        const pair=stats.get(transport.selectedCandidatePairId)
        pairs.push([stats.get(pair.localCandidateId).candidateType,stats.get(pair.remoteCandidateId).candidateType])
      }
      return pairs
    })
    assert.deepEqual(routes.flat(2),Array(12).fill('relay'))
    await all(()=>voice.stop())
    console.log('PASS: renewed sessions, ephemeral credentials and TURN-only bidirectional audio across all three browser contexts on one runner')
  }
  await call(host.token,'close')
  assert.deepEqual(errors,[])
  console.log('PASS: three-way audio RTP in six directions using virtual microphones, mute on entry and teardown')
}finally{await browser.close()}
