import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
const cors={ "Access-Control-Allow-Origin":"*", "Access-Control-Allow-Headers":"authorization, x-client-info, apikey, content-type", "Access-Control-Allow-Methods":"POST, OPTIONS", "Content-Type":"application/json; charset=utf-8", "Cache-Control":"no-store" };
const json=(body:unknown,status=200)=>new Response(JSON.stringify(body),{status,headers:cors});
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

Deno.serve(async req=>{
 if(req.method==="OPTIONS") return new Response("ok",{headers:cors});
 if(req.method!=="POST") return json({error:"method_not_allowed"},405);
 try{
  const auth=req.headers.get("authorization")??"";
  const token=auth.match(/^Bearer\s+(.+)$/i)?.[1]??"";
  const body=await boundedBody(req, 16384), action=String(body?.action??"");
  const url=Deno.env.get("SUPABASE_URL")??"", key=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")??"";
  if(!url||!key) return json({error:"server_configuration_error"},500);
  const admin=createClient(url,key,{auth:{autoRefreshToken:false,persistSession:false}});
  if(action==="request_password_recovery"){
   const email=typeof body.email==="string"?body.email.trim().toLowerCase():"";
   if(email.length>254||!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||email.endsWith(".invalid"))return json({success:true});
   const quotaKey=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode("recovery:"+email+":"+key))),b=>b.toString(16).padStart(2,"0")).join("");
   const {data:allowed,error:quotaError}=await admin.rpc("th_consume_request_quota",{p_scope:"admin_login",p_key:quotaKey,p_limit:3,p_seconds:900});
   if(quotaError)throw quotaError;
   if(!allowed)return json({success:true});
   const {data:profile,error:profileError}=await admin.rpc("th_admin_user_for_email",{p_email:email});
   if(profileError)throw profileError;
   if(!profile)return json({success:true});
   let publishable=Deno.env.get("SUPABASE_ANON_KEY")??"";
   try{publishable=JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS")??"{}").default||publishable;}catch{}
   if(!publishable)return json({error:"server_configuration_error"},500);
   const authClient=createClient(url,publishable,{auth:{autoRefreshToken:false,persistSession:false}});
   await authClient.auth.resetPasswordForEmail(email,{redirectTo:"https://gptyar-web.github.io/smartphone-android/"});
   return json({success:true});
  }
  if(action==="login"){
   const username=typeof body.username==="string"?body.username.trim():"";
   const password=typeof body.password==="string"?body.password:"";
   if(!/^[a-zA-Z0-9._-]{3,40}$/.test(username)||!password||password.length>128)return json({error:"invalid_credentials"},401);
   const quotaKey=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(username.toLowerCase()+":"+key))),b=>b.toString(16).padStart(2,"0")).join("");
   const {data:allowed,error:quotaError}=await admin.rpc("th_consume_request_quota",{p_scope:"admin_login",p_key:quotaKey,p_limit:10,p_seconds:300});
   if(quotaError)throw quotaError;
   if(!allowed)return json({error:"rate_limited"},429);
   const {data:profile,error:profileError}=await admin.from("th_admins").select("user_id").eq("username",username).maybeSingle();
   if(profileError||!profile)return json({error:"invalid_credentials"},401);
   const {data:account,error:accountError}=await admin.auth.admin.getUserById(profile.user_id);
   if(accountError||!account.user?.email)return json({error:"invalid_credentials"},401);
   let publishable=Deno.env.get("SUPABASE_ANON_KEY")??"";
   try{publishable=JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS")??"{}").default||publishable;}catch{}
   if(!publishable)return json({error:"server_configuration_error"},500);
   const authClient=createClient(url,publishable,{auth:{autoRefreshToken:false,persistSession:false}});
   const {data:login,error:loginError}=await authClient.auth.signInWithPassword({email:account.user.email,password});
   if(loginError||!login.session||login.user?.id!==profile.user_id)return json({error:"invalid_credentials"},401);
   return json({success:true,access_token:login.session.access_token,refresh_token:login.session.refresh_token});
  }
  if(!token) return json({error:"unauthorized"},401);
  const {data:userData,error:userError}=await admin.auth.getUser(token);
  if(userError||!userData.user) return json({error:"invalid_session"},401);
  let jwtPayload: Record<string, unknown> = {};
  try {
   const segment=token.split(".")[1];
   const normalized=segment.replace(/-/g,"+").replace(/_/g,"/");
   jwtPayload=JSON.parse(atob(normalized.padEnd(Math.ceil(normalized.length/4)*4,"=")));
  }catch{return json({error:"invalid_session"},401);}
  const aal=String(jwtPayload.aal??"aal1");
  const {data:caller,error:callerError}=await admin.from("th_admins").select("role,mfa_required").eq("user_id",userData.user.id).maybeSingle();
  if(callerError||!caller||caller.role!=="owner") return json({error:"owner_required"},403);
  if(caller.mfa_required && aal!=="aal2") return json({error:"mfa_required"},403);
  if(action!=="list" && aal!=="aal2") return json({error:"mfa_verification_required"},403);
  if(action==="list"){
   const {data:rows,error}=await admin.from("th_admins").select("user_id,username,role,mfa_required,created_at").order("created_at",{ascending:true});
   if(error) throw error;
   const users=[];
   for(const row of rows??[]){
    const {data}=await admin.auth.admin.getUserById(row.user_id);
    users.push({...row,email:data?.user?.email??""});
   }
   return json({success:true,admins:users});
  }
  if(action==="create"){
   const username=String(body?.username??"").trim().slice(0,40);
   const email=String(body?.email??"").trim().toLowerCase().slice(0,254);
   const password=String(body?.password??"");
   const role=String(body?.role??"viewer");
   if(!/^[a-zA-Z0-9._-]{3,40}$/.test(username)||!/^\S+@\S+\.\S+$/.test(email)||password.length<14||password.length>128||!["publisher","viewer"].includes(role))
    return json({error:"invalid_admin_details"},400);
   const {data:created,error:createError}=await admin.auth.admin.createUser({email,password,email_confirm:true,user_metadata:{username,app:"telefon-hooshmand"}});
   if(createError||!created.user) return json({error:createError?.message??"create_user_failed"},409);
   const {error:insertError}=await admin.from("th_admins").insert({user_id:created.user.id,username,role,mfa_required:false});
   if(insertError){await admin.auth.admin.deleteUser(created.user.id);throw insertError;}
   await admin.from("th_app_audit_logs").insert({admin_user_id:userData.user.id,action:"admin_created",details:{username,role}});
   return json({success:true,username,email,role});
  }
  if(action==="set_mfa_required"){
   const userId=String(body?.user_id??"");
   const required=body?.required===true;
   if(!/^[0-9a-f-]{36}$/i.test(userId)) return json({error:"invalid_target"},400);
   if(aal!=="aal2") return json({error:"mfa_verification_required"},403);
   if(required){
    const {data:factors,error:factorError}=await admin.auth.admin.mfa.listFactors({userId});
    if(factorError||!factors?.factors?.some(f=>f.status==="verified"))return json({error:"target_mfa_enrollment_required"},409);
   }
   if(required && aal!=="aal2") return json({error:"mfa_verification_required"},403);
   const {error}=await admin.from("th_admins").update({mfa_required:required}).eq("user_id",userId);
   if(error) throw error;
   await admin.from("th_app_audit_logs").insert({admin_user_id:userData.user.id,action:"admin_mfa_requirement_updated",details:{required}});
   return json({success:true,mfa_required:required});
  }
  if(action==="update_role"){
   const userId=String(body?.user_id??""), role=String(body?.role??"");
   if(!/^[0-9a-f-]{36}$/i.test(userId)||!["publisher","viewer","owner"].includes(role)) return json({error:"invalid_role"},400);
   if(role==="owner"){
    const {data:factors,error:factorError}=await admin.auth.admin.mfa.listFactors({userId});
    if(factorError||!factors?.factors?.some(f=>f.status==="verified"))return json({error:"target_mfa_enrollment_required"},409);
   }
   const {data:target,error:targetError}=await admin.from("th_admins").select("role,username").eq("user_id",userId).maybeSingle();
   if(targetError||!target) return json({error:"admin_not_found"},404);
   if(target.role==="owner"&&role!=="owner"){
    const {count}=await admin.from("th_admins").select("user_id",{count:"exact",head:true}).eq("role","owner");
    if((count??0)<=1) return json({error:"last_owner_cannot_be_demoted"},409);
   }
   const {error}=await admin.from("th_admins").update({role}).eq("user_id",userId);
   if(error) throw error;
   await admin.from("th_app_audit_logs").insert({admin_user_id:userData.user.id,action:"admin_role_updated",details:{username:target.username,role}});
   return json({success:true});
  }
  if(action==="delete"){
   const userId=String(body?.user_id??"");
   if(!/^[0-9a-f-]{36}$/i.test(userId)||userId===userData.user.id) return json({error:"invalid_target"},400);
   const {data:target,error:targetError}=await admin.from("th_admins").select("role,username").eq("user_id",userId).maybeSingle();
   if(targetError||!target) return json({error:"admin_not_found"},404);
   if(target.role==="owner"){
    const {count}=await admin.from("th_admins").select("user_id",{count:"exact",head:true}).eq("role","owner");
    if((count??0)<=1) return json({error:"last_owner_cannot_be_deleted"},409);
   }
   const {error:deleteRow}=await admin.from("th_admins").delete().eq("user_id",userId);
   if(deleteRow) throw deleteRow;
   const {error:deleteUser}=await admin.auth.admin.deleteUser(userId);
   if(deleteUser) throw deleteUser;
   await admin.from("th_app_audit_logs").insert({admin_user_id:userData.user.id,action:"admin_deleted",details:{username:target.username}});
   return json({success:true});
  }
  return json({error:"unknown_action"},400);
 }catch(error){if(error instanceof RangeError)return json({error:"body_too_large"},413);if(error instanceof SyntaxError)return json({error:"invalid_body"},400);console.error("th-admin-users error",error);return json({error:"admin_operation_failed"},500);}
});