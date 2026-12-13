export const base=Deno.env.get("SUPABASE_URL")||""
const key=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")||""
const headers={apikey:key,authorization:"Bearer "+key}
export const cors={"access-control-allow-origin":"*","access-control-allow-headers":"apikey,authorization,content-type,x-th-register,x-th-metadata,x-th-action","access-control-allow-methods":"POST,OPTIONS","cache-control":"no-store"}
export const reply=(data:unknown,status=200)=>Response.json(data,{headers:cors,status})
export const hex=(data:Uint8Array)=>Array.from(data,x=>x.toString(16).padStart(2,"0")).join("")
export const digest=async (data:string|Uint8Array)=>hex(new Uint8Array(await crypto.subtle.digest("SHA-256",typeof data==="string"?new TextEncoder().encode(data):new Uint8Array(data))))
export async function bounded(req:Request,max:number){
  const reader=req.body?.getReader()
  if(!reader||Number(req.headers.get("content-length"))>max)throw new RangeError()
  const chunks:Uint8Array[]=[]
  let total=0
  while(true){
    const {value,done}=await reader.read()
    if(done)break
    total+=value.byteLength
    if(total>max){await reader.cancel();throw new RangeError()}
    chunks.push(value)
  }
  const bytes=new Uint8Array(total)
  let pos=0
  for(const a of chunks){bytes.set(a,pos);pos+=a.byteLength}
  return bytes
}
export function parse(bytes:Uint8Array){
  const data=JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(bytes))
  if(!data||typeof data!=="object"||Array.isArray(data))throw new SyntaxError()
  return data
}
export async function db(path:string,body?:unknown,method=body===undefined?"GET":"POST",prefer="return=representation"){
  if(!base||!key)throw new Error()
  const r=await fetch(base+"/rest/v1/"+path,{method,redirect:"error",headers:{...headers,"content-type":"application/json",prefer},body:body===undefined?undefined:JSON.stringify(body)})
  if(!r.ok){const info=await r.json().catch(()=>({}));console.error("database operation failed",r.status,info.code);throw new Error()}
  const text=await r.text()
  return text?JSON.parse(text):null
}
export async function object(path:string,data?:Uint8Array){
  return await fetch(base+"/storage/v1/object/"+path,{method:data?"POST":"GET",redirect:"error",headers:{...headers,"content-type":"application/octet-stream"},body:data?new Uint8Array(data):undefined})
}
export async function remove(bucket:string,paths:string[]){
  if(!paths.length)return
  const r=await fetch(base+"/storage/v1/object/"+bucket,{method:"DELETE",redirect:"error",headers:{...headers,"content-type":"application/json"},body:JSON.stringify({prefixes:paths})})
  if(!r.ok)throw new Error()
  await r.body?.cancel()
}
export async function quota(req:Request,kind:string,limit:number,seconds=60){
  const source=(req.headers.get("x-forwarded-for")||req.headers.get("x-real-ip")||"unknown").split(",")[0].trim().slice(0,100)
  return await db("rpc/th_native_quota",{p_kind:kind,p_source:await digest(key+":"+source),p_limit:limit,p_seconds:seconds})
}
export async function authorize(req:Request){
  const token=req.headers.get("authorization")||""
  if(!token.startsWith("Bearer "))return null
  const user=await fetch(base+"/auth/v1/user",{redirect:"error",headers:{apikey:key,authorization:token}})
  if(!user.ok)return null
  const {id}=await user.json()
  const decoded=token.split(".")[1].replace(/-/g,"+").replace(/_/g,"/")
  const claims=JSON.parse(atob(decoded))
  if(claims.aal!=="aal2"||claims.sub!==id||!claims.session_id)return null
  const [admin]=await db("th_admins?select=role&user_id=eq."+encodeURIComponent(id))
  if(!admin||!["owner","publisher"].includes(admin.role))return null
  return {id,owner:admin.role==="owner",session:claims.session_id}
}
