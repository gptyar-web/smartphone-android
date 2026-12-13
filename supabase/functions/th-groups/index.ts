import {bounded,parse,db,hex,digest,object,remove,quota,reply,cors} from "../_shared/native.ts"
const bucket="th-private-groups"
const tokenPattern=/^[a-f0-9]{64}$/
async function collect(){
  const ids:string[]=await db("rpc/th_group_gc",{p_done:[]})
  if(ids?.length){await remove(bucket,ids);await db("rpc/th_group_gc",{p_done:ids})}
}
function validFile(name:string,data:Uint8Array){
  if(typeof name!=="string"||!/^[\p{L}\d _-][\p{L}\d _.-]{0,110}\.(png|jpe?g|pdf|txt|mp3|mp4|ogg)$/iu.test(name))return false
  const h=hex(data.slice(0,16))
  if(/\.png$/i.test(name))return h.startsWith("89504e470d0a1a0a")
  if(/\.jpe?g$/i.test(name))return h.startsWith("ffd8ff")
  if(/\.mp4$/i.test(name))return h.slice(8,16)==="66747970"
  if(/\.ogg$/i.test(name))return h.startsWith("4f676753")
  if(/\.mp3$/i.test(name))return /^(494433|fffb|fff3|fff2)/.test(h)
  if(/\.pdf$/i.test(name))return h.startsWith("255044462d")&&!/\/(?:JavaScript|JS|Launch|EmbeddedFile|OpenAction)\b/i.test(new TextDecoder().decode(data))
  try{return !/[\u0000-\u0008\u000e-\u001f]/.test(new TextDecoder("utf-8",{fatal:true}).decode(data))}catch{return false}
}
async function ice(member:string){
  const servers:unknown[]=[{urls:"stun:stun.l.google.com:19302"}]
  const secret=Deno.env.get("TURN_SHARED_SECRET")
  const urls=(Deno.env.get("TURN_URLS")||"").split(",").map(u=>u.trim()).filter(u=>/^turns?:/.test(u))
  if(secret&&urls.length){
    const username=(Math.floor(Date.now()/1000)+900)+":"+member
    const enc=new TextEncoder()
    const key=await crypto.subtle.importKey("raw",enc.encode(secret),{name:"HMAC",hash:"SHA-1"},false,["sign"])
    const credential=btoa(String.fromCharCode(...new Uint8Array(await crypto.subtle.sign("HMAC",key,enc.encode(username)))))
    servers.push({urls,username,credential})
  }
  return {servers,relay:servers.length>1}
}
Deno.serve(async req=>{
  if(req.method==="OPTIONS")return new Response("ok",{headers:cors})
  if(req.method!=="POST")return reply({error:"method"},405)
  try {
    const kind=req.headers.get("x-th-action")
    const upload=kind==="upload"
    if(!await quota(req,upload?"group_upload":"group",upload?8:500))return reply({error:"rate"},429)
    const raw=await bounded(req,upload?3145728:kind==="speed"?300000:32768)
    const metadata=req.headers.get("x-th-metadata")||""
    if(upload&&metadata.length>2048)return reply({error:"invalid_metadata"},400)
    const b=upload?parse(Uint8Array.from(atob(metadata),x=>x.charCodeAt(0))):parse(raw)
    const act=upload?"upload":b.action
    if(!["create","inspect","join","sync","status","leave","rotate","block","accept","reject","hand","role","lower","revoke","close","limit","send","react","edit","delete","pin","unpin","read","history","poll","vote","end","upload","discard","download","ice","signal","ping","down","up"].includes(act)
       ||typeof b.token!=="string"||!tokenPattern.test(b.token)||(!upload&&act==="upload"))return reply({error:"invalid"},400)
    if((kind==="speed"&&act!=="up")||(act==="up"&&(kind!=="speed"||typeof b.padding!=="string"||b.padding.length!==262144)))return reply({error:"invalid"},400)
    const secret=await digest(b.token)
    // A client-generated, 256-bit bearer permits deterministic invitation
    // recovery after a lost response without exposing that bearer in the code.
    const code=act==="create"?(await digest("th-group-invite-v1:"+b.token)).slice(0,16):b.code
    delete b.token;delete b.code;delete b.code_hash;delete b.next_hash
    if(["inspect","create","join"].includes(act)){
      if(!await quota(req,"group_entry",20)||act==="create"&&!await quota(req,"group_create",4,3600))return reply({error:"rate"},429)
      if(typeof code!=="string"||!/^[0-9a-f]{16}$/.test(code))return reply({error:"invalid_code"},400)
      b.code_hash=await digest(code)
      const [s]=await db("th_app_settings?id=eq.1&select=maintenance_mode,feature_flags")
      if(!s||s.maintenance_mode||s.feature_flags?.voice_enabled===false)return reply({error:"maintenance"},503)
    }
    if(act==="signal"){
      const d=b.data
      if(!d||typeof d!=="object"||Array.isArray(d)||
         typeof d.key!=="string"||!/^[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}$/.test(d.key)||
         (Object.hasOwn(d,"sdp")===Object.hasOwn(d,"candidate")))return reply({error:"invalid_signal"},403)
      if(Object.hasOwn(d,"sdp")){
        const s=d.sdp
        if(!s||!["offer","answer"].includes(s.type)||typeof s.sdp!=="string"||
           s.sdp.length<1||s.sdp.length>18000)return reply({error:"invalid_signal"},403)
        b.data={key:d.key,sdp:{type:s.type,sdp:s.sdp}}
      }else{
        const x=d.candidate
        if(!x||typeof x.candidate!=="string"||x.candidate.length<1||x.candidate.length>4096||
           (x.sdpMid!=null&&(typeof x.sdpMid!=="string"||x.sdpMid.length>128))||
           (x.sdpMLineIndex!=null&&(!Number.isInteger(x.sdpMLineIndex)||x.sdpMLineIndex<0||x.sdpMLineIndex>32))||
           (x.usernameFragment!=null&&(typeof x.usernameFragment!=="string"||x.usernameFragment.length>256)))
          return reply({error:"invalid_signal"},403)
        b.data={key:d.key,candidate:{candidate:x.candidate,sdpMid:x.sdpMid??null,
          sdpMLineIndex:x.sdpMLineIndex??null,usernameFragment:x.usernameFragment??null}}
      }
    }
    if(act==="rotate"){
      if(typeof b.next!=="string"||!tokenPattern.test(b.next))return reply({error:"invalid"},400)
      b.next_hash=await digest(b.next);delete b.next
    }
    if(["up","down","ping"].includes(act)&&!await quota(req,"group_test",25,300))return reply({error:"rate"},429)
    const invoke=(action:string,data:unknown={})=>db("rpc/th_group_v1",{p_secret:secret,p_action:action,p_body:data})
    if(upload){
      if(!raw.byteLength||!validFile(b.name,raw))return reply({error:"invalid_file"},400)
      const res=await invoke("reserve",{name:b.name,bytes:raw.byteLength,sha256:await digest(raw)})
      if(res.error)return reply(res,403)
      const saved=await object(bucket+"/"+res.id,raw)
      if(!saved.ok){await invoke("discard",{id:res.id});return reply({error:"upload_failed"},503)}
      await saved.body?.cancel()
      const done=await invoke("commit_file",{id:res.id})
      if(done.error){await remove(bucket,[res.id]);return reply(done,403)}
      return reply({id:res.id})
    }
    if(act==="up")delete b.padding
    const result=await invoke(act,b)
    if(result.error)return reply(result,result.error==="revoked"?410:403)
    if(act==="download"){
      const file=await object(bucket+"/"+result.id)
      if(!file.ok)return reply({error:"missing"},404)
      // Proxy only an authenticated, single request. Never expose a reusable public URL.
      return new Response(file.body,{headers:{...cors,"content-type":"application/octet-stream","content-length":String(result.bytes),"content-disposition":"attachment","x-content-type-options":"nosniff"}})
    }
    if(act==="ice")return reply(await ice(result.member))
    if(act==="down"){
      const payload=new Uint8Array(524288)
      for(let i=0;i<payload.length;i+=65536)crypto.getRandomValues(payload.subarray(i,i+65536))
      return new Response(payload,{headers:{...cors,"content-type":"application/octet-stream"}})
    }
    if(act==="create")result.code=code
    if(act==="discard"||act==="close"||act==="create"||act==="sync"&&Math.random()<0.002)
      await collect().catch(()=>console.error("group cleanup deferred"))
    return reply(result)
  } catch(e) {return reply({error:e instanceof RangeError?"too_large":"invalid_request"},e instanceof RangeError?413:400)}
})
