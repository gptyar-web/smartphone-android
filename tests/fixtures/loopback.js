// Test-only driver using the real media module. Two locally generated audio
// sources, one native renderer. No microphone or remote service is opened.
(async()=>{
  window.loopResult='starting'
  const {Voice}=await import('https://telefon.invalid/media.js')
  const members=['A','B'].map(id=>({id,online:true,state:'active',session:crypto.randomUUID()}))
  const queue=[[],[]],peers=[],contexts=[]
  let index=0
  for(const [i,me] of members.entries()){
    const send=async(op,v)=>{
      if(op==='ice')return {servers:[],relay:false}
      if(op!=='signal'||v.target!==members[1-i].id)throw Error('unexpected signal')
      queue[1-i].push({id:++index,sender:me.id,source_session:me.session,payload:v.data})
    }
    const voice=new Voice(send,me.session,()=>{})
    const ctx=new AudioContext(),dest=ctx.createMediaStreamDestination(),osc=ctx.createOscillator()
    osc.frequency.value=350+i*100
    osc.connect(dest);osc.start()
    await ctx.resume()
    contexts.push(ctx)
    voice.track=dest.stream.getAudioTracks()[0]
    peers.push(voice)
  }
  window.endLoop=async()=>{
    for(const p of peers)p.stop()
    for(const ctx of contexts)await ctx.close()
    window.loopResult='stopped'
  }
  for(let n=0;n<65;n++){
    const counts=[]
    for(const [i,p] of peers.entries()){
      await p.sync({members,me:members[i].id,signals:queue[i].splice(0)})
      const link=p.peers.get(members[1-i].id)
      let packets=0
      if(link)for(const stat of (await link.pc.getStats()).values())
        if(stat.type==='inbound-rtp'&&stat.kind==='audio')packets+=stat.packetsReceived
      counts.push(packets)
    }
    window.loopResult='RTP '+counts.join(',')
    if(peers.every(p=>p.active)&&counts.every(n=>n>8)){
      window.loopResult='live'
      return
    }
    await new Promise(resolve=>setTimeout(resolve,250))
  }
  throw Error('RTP timed out '+window.loopResult)
})().catch(err=>{window.loopResult='error '+err.message})
