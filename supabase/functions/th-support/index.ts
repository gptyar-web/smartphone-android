import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;
const tokenPattern = /^[0-9a-f]{64}$/i;
async function sha256(value: string) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest), b => b.toString(16).padStart(2, "0")).join("");
}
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

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  try {
    const body = await boundedBody(req, 32768);
    const action = String(body?.action ?? "");
    const installationId = String(body?.installation_id ?? "");
    const accessToken = String(body?.access_token ?? "");
    if (!uuid.test(installationId) || !tokenPattern.test(accessToken)) return json({ error: "invalid_support_identity" }, 400);
    const accessHash = await sha256(accessToken);
    const url = Deno.env.get("SUPABASE_URL") ?? "";
    const key = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    if (!url || !key) return json({ error: "server_configuration_error" }, 500);
    const db = createClient(url, key, { auth: { autoRefreshToken: false, persistSession: false } });

    const { data: settings, error: settingsError } = await db.from("th_app_settings")
      .select("support_enabled,maintenance_mode").eq("id",1).single();
    if(settingsError) throw settingsError;
    if((!settings?.support_enabled || settings.maintenance_mode) && ["create","reply"].includes(action))
      return json({error:"support_unavailable"},503);
    const {data: allowed, error: limitError} = await db.rpc("th_consume_request_quota", {
      p_scope:"support",p_key:installationId,p_limit:60,p_seconds:60
    });
    if(limitError) throw limitError;
    if(!allowed) return json({error:"rate_limited"},429);

    if (action === "create") {
      const subject = typeof body.subject === "string" ? body.subject.trim() : "";
      const message = typeof body.message === "string" ? body.message.trim() : "";
      if (!subject || subject.length > 120 || !message || message.length > 4000) return json({ error: "subject_and_message_required" }, 400);
      const {data: result,error} = await db.rpc("th_support_create_atomic", {
        p_installation_id: installationId,p_access_hash: accessHash,p_subject:subject,p_message:message
      });
      if(error) throw error;
      if(result?.error) return json(result,result.error==="support_unavailable"?503:429);
      return json(result,201);
    }

    if (action === "list" || action === "messages") {
      const offset=body.offset??0;
      const limit=body.limit??(action==="list"?25:50);
      if(!Number.isInteger(offset)||offset<0||offset>100000||!Number.isInteger(limit)||limit<1||limit>100)
        return json({error:"invalid_pagination"},400);
      if(action==="list"){
        const {data: result,error}=await db.rpc("th_support_list_page",{
          p_installation_id:installationId,p_access_hash:accessHash,p_offset:offset,
          p_limit:limit,p_include_messages:body.include_messages!==false
        });
        if(error)throw error;
        return json(result);
      }
      const ticketId=String(body.ticket_id??"");
      if(!uuid.test(ticketId))return json({error:"ticket_id_required"},400);
      const {data: result,error}=await db.rpc("th_support_message_page",{
        p_installation_id:installationId,p_access_hash:accessHash,p_ticket_id:ticketId,p_offset:offset,p_limit:limit
      });
      if(error)throw error;
      return json(result,result?.error?404:200);
    }

    if (action === "reply") {
      const ticketId = String(body?.ticket_id ?? "");
      const message = typeof body.message === "string" ? body.message.trim() : "";
      if (!uuid.test(ticketId) || !message || message.length > 4000) return json({ error: "ticket_and_message_required" }, 400);
      const {data: result,error} = await db.rpc("th_support_reply_atomic", {
        p_installation_id: installationId,p_access_hash: accessHash,p_ticket_id:ticketId,p_message:message
      });
      if(error) throw error;
      if(result?.error) return json(result,result.error==="ticket_not_found"?404:result.error==="ticket_closed"?409:result.error==="support_unavailable"?503:429);
      return json(result);
    }
    if (action === "close") {
      const ticketId = String(body?.ticket_id ?? "");
      if (!uuid.test(ticketId)) return json({ error: "ticket_id_required" }, 400);
      const { data: ticket, error: ticketError } = await db.from("th_support_tickets")
        .select("id,status").eq("id", ticketId)
        .eq("installation_id", installationId).eq("access_token_hash", accessHash).maybeSingle();
      if (ticketError) throw ticketError;
      if (!ticket) return json({ error: "ticket_not_found" }, 404);
      if (ticket.status !== "closed") {
        const { error } = await db.from("th_support_tickets").update({
          status: "closed", updated_at: new Date().toISOString()
        }).eq("id", ticketId);
        if (error) throw error;
      }
      return json({ success: true, status: "closed" });
    }
    return json({ error: "unknown_action" }, 400);
  } catch (error) {
    if(error instanceof RangeError) return json({error:"body_too_large"},413);
    if(error instanceof SyntaxError) return json({error:"invalid_body"},400);
    console.error("th-support error", error);
    return json({ error: "support_request_failed" }, 500);
  }
});