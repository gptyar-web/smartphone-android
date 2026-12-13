import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
const cors = { "Access-Control-Allow-Origin":"*", "Access-Control-Allow-Headers":"authorization, x-client-info, apikey, content-type", "Access-Control-Allow-Methods":"POST, OPTIONS", "Content-Type":"application/json; charset=utf-8", "Cache-Control":"no-store" };
const json = (body: unknown, status=200) => new Response(JSON.stringify(body),{status,headers:cors});
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
async function boundedBody(req: Request, limit: number) {
  const reader = req.body?.getReader();
  if (!reader) throw new RangeError("missing_body");
  const chunks: Uint8Array[] = [];
  let size = 0;
  try {
    while (true) {
      const {done, value} = await reader.read();
      if(done) break;
      size += value.byteLength;
      if(size > limit) { await reader.cancel(); throw new RangeError("body_too_large"); }
      chunks.push(value);
    }
  } finally { reader.releaseLock(); }
  const bytes = new Uint8Array(size);
  let offset = 0;
  for(const chunk of chunks) { bytes.set(chunk,offset); offset += chunk.byteLength; }
  const body = JSON.parse(new TextDecoder("utf-8",{fatal:true}).decode(bytes));
  if(!body || typeof body !== "object" || Array.isArray(body)) throw new SyntaxError("invalid_body");
  return body;
}

Deno.serve(async req => {
 if(req.method==="OPTIONS") return new Response("ok",{headers:cors});
 if(req.method!=="POST") return json({error:"method_not_allowed"},405);
 try {
  const body=await boundedBody(req, 16384);
  const installId=String(body?.installation_id??"");
  const versionCode=body.app_version_code;
  const versionName=body.app_version_name;
  const sdk=body.android_sdk;
  const channel=body.channel;
  if(!uuid.test(installId)||!Number.isInteger(versionCode)||versionCode<1||versionCode>2100000000||typeof versionName!=="string"||!versionName||versionName.length>40||!Number.isInteger(sdk)||sdk<23||sdk>1000||!["stable","beta"].includes(channel)) return json({error:"invalid_payload"},400);
  const url=Deno.env.get("SUPABASE_URL")??"", key=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")??"";
  if(!url||!key) return json({error:"server_configuration_error"},500);
  const db=createClient(url,key,{auth:{autoRefreshToken:false,persistSession:false}});
  const eventType=body.event_type;
  const allowed=["update_available","download_started","download_completed","install_opened","update_failed","app_opened"];
  if(eventType!==undefined && !allowed.includes(eventType)) return json({error:"invalid_event"},400);
  const validCode=(n:unknown)=>n===undefined||n===null||(typeof n==="number"&&Number.isInteger(n)&&n>=0&&n<=2100000000);
  if(!validCode(body.from_version_code)||!validCode(body.to_version_code)) return json({error:"invalid_version"},400);
  const {data: admitted,error:limitError}=await db.rpc("th_consume_request_quota",{
    p_scope:"telemetry",p_key:installId,p_limit:60,p_seconds:60
  });
  if(limitError)throw limitError;
  if(!admitted)return json({error:"rate_limited"},429);
  const now=new Date().toISOString();
  const {error:upsertError}=await db.from("th_app_installations").upsert({
   install_id:installId,app_version_code:versionCode,app_version_name:versionName,
   android_sdk:Number.isInteger(sdk)&&sdk>0?sdk:null,channel,last_seen_at:now
  },{onConflict:"install_id",ignoreDuplicates:false});
  if(upsertError) throw upsertError;
  if(allowed.includes(eventType)){
   const {error}=await db.from("th_app_update_events").insert({
    installation_id:installId,event_type:eventType,
    from_version_code:Number.isInteger(Number(body?.from_version_code))?Number(body.from_version_code):null,
    to_version_code:Number.isInteger(Number(body?.to_version_code))?Number(body.to_version_code):null,
    details:{}
   });
   if(error) throw error;
  }
  if(body?.diagnostic){
   const code=String(body.diagnostic.error_code??"").slice(0,80);
   const message="Client-reported diagnostic";
   if(/^[A-Za-z0-9._-]{1,80}$/.test(code)){
    const {error}=await db.from("th_app_diagnostics").insert({
     installation_id:installId,app_version_code:versionCode,android_sdk:sdk||null,error_code:code,message
    });
    if(error) throw error;
   }
  }
  return json({success:true});
 } catch(error) {
  if(error instanceof RangeError)return json({error:"body_too_large"},413);
  if(error instanceof SyntaxError)return json({error:"invalid_body"},400);
  console.error("th-app-telemetry error",error);
  return json({error:"telemetry_failed"},500);
 }
});