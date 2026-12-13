import {createRemoteJWKSet,jwtVerify} from "npm:jose@5.9.6"
import {authorize,bounded,parse,db,digest,object,quota,reply,cors} from "../_shared/native.ts"
const bucket="th-private-windows/"
const keys=createRemoteJWKSet(new URL("https://token.actions.githubusercontent.com/.well-known/jwks"))
const repository="gptyar-web/smartphone-android"
const uuid=/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/
const hash=/^[a-f0-9]{64}$/
async function ci(req:Request){
  try{
    const {payload:p}=await jwtVerify((req.headers.get("authorization")||"").replace(/^Bearer /,""),keys,
      {issuer:"https://token.actions.githubusercontent.com",audience:"th-windows-register"})
    if(p.repository===repository&&p.ref==="refs/heads/main"&&p.environment==="stable-release"&&p.event_name==="workflow_dispatch"
      &&p.workflow_ref===repository+"/.github/workflows/windows.yml@refs/heads/main"&&typeof p.sha==="string"&&/^[a-f0-9]{40}$/.test(p.sha))return p.sha
  }catch{ /* Require a verified main workflow */ }
  return null
}
// Inno Setup wraps x64 payloads in a PE32 or PE32+ bootstrapper. Trust also
// requires an identical digest from the protected workflow's Authenticode check.
function installer(bytes:Uint8Array){
  if(bytes.length<65536||bytes[0]!==77||bytes[1]!==90)return false
  const d=new DataView(bytes.buffer,bytes.byteOffset,bytes.byteLength)
  const off=d.getUint32(60,true)
  if(off<64||off>bytes.length-256||d.getUint32(off,true)!==0x4550)return false
  const machine=d.getUint16(off+4,true),count=d.getUint16(off+6,true),flags=d.getUint16(off+22,true)
  const opt=d.getUint16(off+20,true),magic=d.getUint16(off+24,true)
  if(![332,34404].includes(machine)||count<1||count>96||!(flags&2)||(flags&8192)||opt<96||
     ![267,523].includes(magic)||off+24+opt+40*count>bytes.length)return false
  for(let i=0;i<count;i++){
    const p=off+24+opt+i*40
    if(d.getUint32(p+16,true)+d.getUint32(p+20,true)>bytes.length)return false
  }
  return true
}
const mutate=(p_action:string,p_actor:string|null,p_body:unknown)=>db("rpc/th_windows_mutate_v1",{p_action,p_actor,p_body})
const fields="version_code,version_name,bytes,sha256,release_notes,is_published,published_at,signature,arch,os,rollout_percent,channel,update_policy"
async function eligible(body:Record<string,unknown>){
  const app=typeof body.installation==="string"&&uuid.test(body.installation)
  const bucket=app?parseInt((await digest(String(body.installation))).slice(0,8),16)%100:99
  const list=await db("th_windows_builds?is_published=eq.true&select="+fields+"&rollout_percent=gt."+bucket+
    (app&&body.channel==="beta"?"":"&channel=eq.stable")+"&order=version_code.desc&limit=1")
  return list[0]||null
}
Deno.serve(async req=>{
  if(req.method==="OPTIONS")return new Response("ok",{headers:cors})
  if(req.method!=="POST")return reply({error:"method"},405)
  try{
    const mode=req.headers.get("x-th-action")
    const binary=mode==="register"||mode==="upload"
    if(!await quota(req,binary?"win_upload":"win_read",binary?12:150))return reply({error:"rate"},429)
    if(binary){
      const commit=mode==="register"?await ci(req):null
      const admin=mode==="upload"?await authorize(req):null
      if(!commit&&!admin)return reply({error:"denied"},403)
      const metadata=req.headers.get("x-th-metadata")||""
      if(metadata.length>16000)return reply({error:"metadata"},400)
      const meta=parse(Uint8Array.from(atob(metadata),x=>x.charCodeAt(0)))
      const body=await bounded(req,16777216)
      const sha=await digest(body)
      if(!installer(body)||sha!==meta.sha256||!Number.isInteger(meta.version_code)||meta.version_code<1)
        return reply({error:"invalid_installer"},400)
      if(commit){
        await mutate("register",null,{...meta,source_commit:commit,bytes:body.length})
      }else{
        const [registered]=await db("th_windows_builds?version_code=eq."+meta.version_code+"&sha256=eq."+sha)
        if(!registered||registered.bytes!==body.length||registered.version_name!==meta.version_name||
          registered.arch!==meta.arch||registered.os!==meta.os)return reply({error:"unverified"},409)
      }
      const path=bucket+sha+".exe"
      const exists=await object(path)
      if(!exists.ok){
        await exists.body?.cancel()
        const upload=await object(path,body)
        if(!upload.ok)return reply({error:"storage"},503)
        await upload.body?.cancel()
      }else if(await digest(new Uint8Array(await exists.arrayBuffer()))!==sha)return reply({error:"digest_mismatch"},409)
      if(admin)await mutate("draft",admin.id,meta)
      if(commit&&meta.publish===true)await mutate("ci_publish",null,meta)
      return reply({ok:true,sha256:sha})
    }
    const b=parse(await bounded(req,32768))
    if(b.action==="android_codes"){
      const rows=await db("th_app_shortcuts?select=code&limit=1000")
      if(rows.length>=1000)return reply({error:"too_many_codes"},409)
      return reply({codes:rows.map((r:{code:string})=>r.code)})
    }
    if(b.action==="config"){
      if(!uuid.test(b.installation)||!Number.isInteger(b.build)||b.build<1)return reply({error:"invalid"},400)
      if(b.report===true)await db("rpc/th_windows_visit",{p_id:b.installation,p_build:b.build,p_error:b.error||null})
      const [cfg]=await db("th_windows_config?select=maintenance,announcements,shortcuts&id=eq.1")
      return reply({...cfg,release:await eligible(b)})
    }
    if(b.action==="latest"||b.action==="download"){
      const r=await eligible(b)
      if(b.action==="latest")return reply({release:r})
      if(!r||!hash.test(b.sha256)||r.sha256!==b.sha256)return reply({error:"unpublished"},404)
      if(!await quota(req,"win_download",15,3600))return reply({error:"rate"},429)
      const f=await object(bucket+r.sha256+".exe")
      if(!f.ok)return reply({error:"missing"},404)
      return new Response(f.body,{headers:{...cors,"content-type":"application/octet-stream","content-length":String(r.bytes),
        "content-disposition":"attachment","x-content-type-options":"nosniff"}})
    }
    const user=await authorize(req)
    if(!user)return reply({error:"denied"},403)
    if(b.action==="admin"){
      const builds=await db("th_windows_builds?select="+fields+"&order=version_code.desc&limit=100")
      const [cfg]=await db("th_windows_config?id=eq.1")
      const stats=await db("th_windows_installs?select=build,upgraded,last_error&order=last_seen.desc&limit=1000")
      return reply({builds,cfg,stats})
    }
    if(!["publish","unpublish","settings","rollout"].includes(b.action)||b.action==="settings"&&!user.owner)return reply({error:"denied"},403)
    if(b.action==="publish"){
      if(!hash.test(b.sha256))return reply({error:"invalid"},400)
      const stored=await object(bucket+b.sha256+".exe")
      if(!stored.ok||await digest(new Uint8Array(await stored.arrayBuffer()))!==b.sha256)return reply({error:"digest_mismatch"},409)
    }
    return reply(await mutate(b.action,user.id,b))
  }catch(e){return reply({error:e instanceof RangeError?"too_large":"invalid_request"},e instanceof RangeError?413:400)}
})
