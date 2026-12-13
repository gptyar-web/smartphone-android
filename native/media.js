import {host,tell} from './core.js'

// One negotiated audio transceiver per approved peer. Do not request the
// microphone or retain a live input stream until the user explicitly unmutes.
export class Voice {
  constructor(call,session,update,invalidate=()=>{}){
    this.invalidate=invalidate;this.lastHint=0
    this.call=call;this.session=session;this.update=update;this.peers=new Map()
    this.closed=false;this.track=null;this.until=0;this.active=false;this.cursor=0
  }
  // Peer channels transmit one constant only. Recheck access and fetch all
  // content on the server, including replies, receipts and private messages.
  changed(){
    for(const {channel} of this.peers.values()){
      if(channel?.readyState==='open'&&channel.bufferedAmount<64){
        try{channel.send('sync')}catch{ /* periodic refresh is the fallback */ }
      }
    }
  }
  async microphone(){
    if(this.track){this.mute();return}
    const stream=await navigator.mediaDevices.getUserMedia({audio:{echoCancellation:true,noiseSuppression:true},video:false})
    const t=stream.getAudioTracks()[0]
    if(this.closed){t.stop();return}
    this.track=t;t.onended=()=>this.mute()
    try{for(const p of this.peers.values())if(p.sender)await p.sender.replaceTrack(t)}catch(e){this.mute();throw e}
    this.status()
  }
  mute(){
    if(this.track){this.track.onended=null;this.track.stop();this.track=null}
    for(const p of this.peers.values())p.sender?.replaceTrack(null).catch(()=>{})
    this.status()
  }
  status(){
    let n=0,live=false
    for(const p of this.peers.values()){
      if(p.pc.connectionState==='connected'){
        n++
        // Established media remains a call while both microphones are muted.
        // Merely being a room member or having a connecting peer does not qualify.
        live=true
      }
    }
    this.active=live&&!this.closed
    host('call',this.active?'live':'idle').catch(()=>{})
    this.update(n,!!this.track,this.relay)
  }
  remove(id){
    const p=this.peers.get(id)
    if(!p)return
    this.peers.delete(id)
    p.pc.onconnectionstatechange=null;p.pc.onicecandidate=null;p.pc.close()
    p.audio.srcObject=null;p.audio.remove();this.status()
  }
  stop(){this.closed=true;this.mute();for(const id of this.peers.keys())this.remove(id)}
  async connect(other,initiator){
    const pc=new RTCPeerConnection({iceServers:this.servers})
    const audio=document.createElement('audio');audio.autoplay=true;document.body.append(audio)
    const p={pc,audio,remote:other.session,queue:[],born:Date.now(),initiator}
    if(initiator)p.sender=pc.addTransceiver('audio',{direction:'sendrecv'}).sender
    this.peers.set(other.id,p)
    p.channel=pc.createDataChannel('th-sync',{negotiated:true,id:0,ordered:false,maxRetransmits:0})
    p.channel.onmessage=event=>{
      if(!this.closed&&event.data==='sync'&&Date.now()-this.lastHint>=1200){
        this.lastHint=Date.now();this.invalidate()
      }
    }
    p.send=data=>this.call('signal',{target:other.id,session:this.session,to:other.session,data})
    pc.onicecandidate=e=>{
      const x=e.candidate
      if(!x||!x.candidate||!p.key||this.closed)return
      p.send({candidate:{candidate:x.candidate,sdpMid:x.sdpMid,
        sdpMLineIndex:x.sdpMLineIndex,usernameFragment:x.usernameFragment??null},key:p.key}).catch(()=>{})
    }
    pc.ontrack=({track})=>{
      audio.srcObject=new MediaStream([track])
      track.onunmute=track.onmute=track.onended=()=>this.status()
      audio.play().catch(()=>tell('برای پخش صدا روی دکمهٔ پخش بزنید.'))
    }
    pc.onconnectionstatechange=()=>{
      if(this.closed)return
      if(['disconnected','failed'].includes(pc.connectionState))p.stale=Date.now()
      else p.stale=null
      this.status()
    }
    if(this.track&&p.sender)await p.sender.replaceTrack(this.track)
    if(initiator){
      p.key=crypto.randomUUID()
      await pc.setLocalDescription(await pc.createOffer())
      await p.send({sdp:{type:pc.localDescription.type,sdp:pc.localDescription.sdp},key:p.key})
    }
    return p
  }
  async sync(state){
    if(this.closed)return
    if(Date.now()>this.until){
      const ice=await this.call('ice');if(this.closed)return
      this.servers=ice.servers;this.relay=ice.relay;this.until=Date.now()+600000
      for(const {pc} of this.peers.values())pc.setConfiguration({iceServers:this.servers})
    }
    const others=state.members.filter(m=>m.id!==state.me&&m.state==='active'&&m.online&&m.session)
    for(const [id,p] of this.peers){
      if(!others.some(m=>m.id===id&&m.session===p.remote)||
        (p.stale&&Date.now()-p.stale>6500)||(p.pc.connectionState!=='connected'&&Date.now()-p.born>30000))this.remove(id)
    }
    for(const other of others){
      if(this.closed)return
      if(!this.peers.has(other.id)){
        try{await this.connect(other,state.me<other.id)}catch{this.remove(other.id)}
      }
    }
    for(const s of state.signals){
      if(this.closed)return
      this.cursor=Math.max(this.cursor,s.id)
      let p=this.peers.get(s.sender)
      if(!p||s.source_session!==p.remote)continue
      const {sdp,candidate,key}=s.payload
      try{
        if(sdp?.type==='offer'&&!p.initiator){
          if(p.key&&p.key!==key){
            this.remove(s.sender);p=await this.connect(others.find(m=>m.id===s.sender),false)
          }
          p.key=key
          await p.pc.setRemoteDescription(sdp)
          const transceiver=p.pc.getTransceivers().find(t=>t.receiver.track.kind==='audio')
          transceiver.direction='sendrecv'
          p.sender=transceiver.sender
          if(this.track)await p.sender.replaceTrack(this.track)
          await p.pc.setLocalDescription(await p.pc.createAnswer())
          await p.send({sdp:{type:p.pc.localDescription.type,sdp:p.pc.localDescription.sdp},key})
        }else if(sdp?.type==='answer'&&p.initiator&&key===p.key)await p.pc.setRemoteDescription(sdp)
        else if(candidate)p.queue.push({candidate,key})
        if(p.pc.remoteDescription)for(const q of p.queue.splice(0))if(q.key===p.key)await p.pc.addIceCandidate(q.candidate)
      }catch{this.remove(s.sender)}
    }
    this.status()
  }
  async loss(){
    let lost=0,received=0
    for(const p of this.peers.values())for(const stat of (await p.pc.getStats()).values())
      if(stat.type==='inbound-rtp'&&stat.kind==='audio'){lost+=Math.max(0,stat.packetsLost||0);received+=stat.packetsReceived||0}
    return received+lost?(lost*100/(received+lost)).toFixed(2):null
  }
}
