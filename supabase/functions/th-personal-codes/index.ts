// Android personal commands: return reserved identifiers only, including inactive rows.
import "jsr:@supabase/functions-js/edge-runtime.d.ts";
const url=Deno.env.get("SUPABASE_URL")??"";
const service=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")??"";
const keys=new Set<string>();
const anon=Deno.env.get("SUPABASE_ANON_KEY");
if(anon)keys.add(anon);
try{
  const k=JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS")??"{}").default;
  if(typeof k==="string"&&k)keys.add(k);
}catch{/* invalid server configuration is not authorization */}
keys.add("sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW");
const headers={"content-type":"application/json; charset=utf-8","cache-control":"no-store"};
const reply=(body:unknown,status=200)=>new Response(JSON.stringify(body),{status,headers});
Deno.serve(async req=>{
  if(req.method!=="POST")return reply({error:"method_not_allowed"},405);
  if(!url||!service)return reply({error:"server_configuration_error"},503);
  if(!keys.has(req.headers.get("apikey")??""))return reply({error:"invalid_client_key"},401);
  try{
    const reader=req.body?.getReader();
    if(!reader)return reply({error:"invalid_body"},400);
    let bytes=0,raw="";
    const decoder=new TextDecoder("utf-8",{fatal:true});
    try{
      while(true){
        const {done,value}=await reader.read();
        if(done)break;
        bytes+=value.byteLength;
        if(bytes>256){await reader.cancel();return reply({error:"body_too_large"},413);}
        raw+=decoder.decode(value,{stream:true});
      }
      raw+=decoder.decode();
    }finally{reader.releaseLock();}
    let body;
    try{body=JSON.parse(raw);}catch{return reply({error:"invalid_body"},400);}
    if(!body||typeof body!=="object"||Array.isArray(body)||body.action!=="android_codes"||Object.keys(body).length!==1)
      return reply({error:"invalid_action"},400);
    // Limit abuse of the public, read-only namespace using the existing atomic quota RPC.
    const ip=(req.headers.get("x-forwarded-for")??req.headers.get("x-real-ip")??"unknown").split(",")[0].trim().slice(0,100);
    const digest=new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode("personal-codes:"+ip+":"+service)));
    const quotaKey=Array.from(digest,b=>b.toString(16).padStart(2,"0")).join("");
    const dbHeaders={apikey:service,authorization:"Bearer "+service,"content-type":"application/json"};
    const quota=await fetch(url+"/rest/v1/rpc/th_consume_request_quota",{
      method:"POST",headers:dbHeaders,redirect:"error",
      body:JSON.stringify({p_scope:"admin_login",p_key:quotaKey,p_limit:120,p_seconds:60})
    });
    if(!quota.ok)return reply({error:"reservation_service_unavailable"},503);
    if(await quota.json()!==true)return reply({error:"rate_limited"},429);
    // Exact count avoids silently trusting an incomplete list if PostgREST caps rows.
    const response=await fetch(url+"/rest/v1/th_app_shortcuts?select=code&order=code.asc&limit=1000",{
      headers:{...dbHeaders,Prefer:"count=exact"},redirect:"error"
    });
    if(!response.ok)return reply({error:"reservation_service_unavailable"},503);
    const rows=await response.json();
    const total=Number((response.headers.get("content-range")??"").split("/")[1]);
    if(!Array.isArray(rows)||!Number.isSafeInteger(total)||total!==rows.length||rows.length>1000)
      return reply({error:"reservation_service_unavailable"},503);
    if(rows.some(row=>!row||typeof row.code!=="string"||!/^[0-9*#]{1,12}$/.test(row.code)))
      return reply({error:"reservation_service_unavailable"},503);
    return reply({codes:rows.map(row=>row.code)});
  }catch{return reply({error:"reservation_service_unavailable"},503);}
});
