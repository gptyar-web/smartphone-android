import {createRemoteJWKSet,jwtVerify} from "npm:jose@5.9.6"
import {createHash} from "node:crypto"
import {authorize,base,cors,db,quota,reply} from "../_shared/native.ts"

const repository="gptyar-web/smartphone-android"
const certificate="826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1"
const keys=createRemoteJWKSet(new URL("https://token.actions.githubusercontent.com/.well-known/jwks"))
const bucket="telefon-hooshmand-apks"
const max=150*1024*1024
const key=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")||""
const adminHeaders={apikey:key,authorization:"Bearer "+key}
const apkMime="application/vnd.android.package-archive"
const fail=(error:string,status=400)=>reply({error},status)

async function workflow(req:Request){
  try{
    const token=(req.headers.get("authorization")||"").replace(/^Bearer /i,"")
    const {payload:p}=await jwtVerify(token,keys,{issuer:"https://token.actions.githubusercontent.com",audience:"telefon-hooshmand-release-upload"})
    if(p.repository===repository && p.ref==="refs/heads/main" && p.event_name==="workflow_dispatch"
      && p.workflow_ref===repository+"/.github/workflows/build-apk.yml@refs/heads/main" && p.environment==="stable-release"
      && typeof p.sha==="string" && /^[0-9a-f]{40}$/.test(p.sha)
      && req.headers.get("x-th-apk-cert-sha256")===certificate)return p.sha
  }catch{ /* No unsigned or alternate identity is accepted. */ }
  return null
}
async function digest(stream:ReadableStream<Uint8Array>){
  let count=0
  const hash=createHash("sha256")
  for await (const chunk of stream){
    count+=chunk.length
    if(count>max)throw new RangeError()
    hash.update(chunk)
  }
  return hash.digest("hex")
}
function ciMetadata(h:Headers){
  const encoded=h.get("x-th-release-notes-base64")||""
  if(encoded.length>30000)throw new RangeError()
  const notes=new TextDecoder("utf-8",{fatal:true}).decode(Uint8Array.from(atob(encoded),c=>c.charCodeAt(0)))
  return {versionName:h.get("x-th-version-name"),versionCode:Number(h.get("x-th-version-code")),notes,
    policy:h.get("x-th-update-policy"),minSupported:Number(h.get("x-th-min-supported-version-code")),
    channel:"stable",rollout:100,sha:h.get("x-th-apk-sha256")}
}
Deno.serve(async req=>{
  if(req.method==="OPTIONS")return new Response("ok",{headers:cors})
  if(req.method!=="POST")return fail("method",405)
  try{
    const h=req.headers
    const panel=h.get("x-th-action")==="publish-apk"
    const mode=panel?"publish":h.get("x-th-release-mode")
    if(mode!=="stage"&&mode!=="publish")return fail("mode")
    const commit=panel?null:await workflow(req)
    if(panel){
      if(!await authorize(req))return fail("denied",403)
      if(!await quota(req,"apk_upload",8))return fail("rate",429)
    }else if(!commit)return fail("denied",403)

    const length=Number(h.get("content-length"))
    if(!Number.isSafeInteger(length)||length<1024)return fail("length",411)
    if(length>max+(panel?65536:0))return fail("size",413)
    const form=panel?await req.formData():null
    const apk=form?form.get("apk"):await req.blob()
    if(!(apk instanceof Blob)||apk.size>max||apk.size<1024)return fail("file")
    const meta=form?JSON.parse(String(form.get("metadata"))):ciMetadata(h)
    const {versionCode:code,versionName:name,notes,policy,minSupported,channel,rollout,sha}=meta
    if(!Number.isInteger(code)||code<1||code>2100000000||typeof name!=="string"||!/^[0-9A-Za-z][0-9A-Za-z._+-]{0,39}$/.test(name)
      || typeof notes!=="string"||notes.length>5000||!["optional","mandatory"].includes(policy)
      || !Number.isInteger(minSupported)||minSupported<1||minSupported>code||!["stable","beta"].includes(channel)
      || !Number.isInteger(rollout)||rollout<0||rollout>100||typeof sha!=="string"||!/^[a-f0-9]{64}$/.test(sha))return fail("metadata")
    const magic=new Uint8Array(await apk.slice(0,4).arrayBuffer())
    if(magic[0]!==80||magic[1]!==75||magic[2]!==3||magic[3]!==4||await digest(apk.stream())!==sha)return fail("digest",409)

    const path="releases/"+code+"/TelefonHooshmand-"+name+"-"+sha.slice(0,24)+".apk"
    if(commit){
      // Staging is a CI attestation only. No draft bytes reach the public bucket.
      await db("rpc/th_register_verified_release_artifact",{p_version_name:name,p_version_code:code,p_path:path,p_hash:sha,p_cert:certificate,p_commit:commit})
    }
    const [item]=await db("th_verified_release_artifacts?version_code=eq."+code+"&select=version_name,apk_sha256,cert_sha256,apk_object_path")
    if(!item||item.version_name!==name||item.apk_sha256!==sha||item.cert_sha256!==certificate||item.apk_object_path!==path)return fail("unverified",409)
    if(mode==="stage")return reply({success:true,staged:true,version_code:code,apk_sha256:sha})

    const [existing]=await db("th_app_releases?select=version_code,apk_sha256,apk_object_path,is_published&version_code=gte."+code+"&order=version_code.desc&limit=1")
    if(existing&&(existing.version_code!==code||existing.apk_sha256!==sha||existing.apk_object_path!==path||!existing.is_published))return fail("version_conflict",409)

    const target=base+"/storage/v1/object/"+bucket+"/"+path
    const uploaded=await fetch(target,{method:"POST",headers:{...adminHeaders,"content-type":apkMime,"x-upsert":"false"},
      body:apk,redirect:"error"})
    await uploaded.body?.cancel()
    // On retry, even a pre-existing object must match the attestation exactly.
    const check=await fetch(target,{headers:adminHeaders,redirect:"error"})
    if(!check.ok||!check.body||await digest(check.body)!==sha)return fail("storage_integrity",409)

    // Preserve the administrator identity for the RPC's role check and audit log.
    const rpc=await fetch(base+"/rest/v1/rpc/th_publish_verified_release",{method:"POST",redirect:"error",
      headers:{apikey:key,authorization:panel?h.get("authorization")!:adminHeaders.authorization,"content-type":"application/json"},
      body:JSON.stringify({p_code:code,p_hash:sha,p_notes:notes,p_policy:policy,p_min:minSupported,p_channel:channel,p_rollout:rollout})})
    if(!rpc.ok){await rpc.body?.cancel();return fail("publication_failed",rpc.status===403?403:409)}
    const id=await rpc.json()
    if(!id)return fail("missing_id",500)
    return reply({success:true,release_id:id,version_code:code,version_name:name,apk_object_path:path,apk_sha256:sha,size_bytes:apk.size})
  }catch(e){
    if(e instanceof RangeError)return fail("size",413)
    if(e instanceof SyntaxError)return fail("invalid_request")
    return fail("release_upload_failed",500)
  }
})
