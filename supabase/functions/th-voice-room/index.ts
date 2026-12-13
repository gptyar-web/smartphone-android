import "jsr:@supabase/functions-js/edge-runtime.d.ts";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL") ?? "";
const SERVICE_ROLE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
const PUBLISHABLE_KEYS = (() => {
  try {
    return JSON.parse(Deno.env.get("SUPABASE_PUBLISHABLE_KEYS") ?? "{}") as Record<string, string>;
  } catch {
    return {} as Record<string, string>;
  }
})();
const APP_PUBLISHABLE_KEY = PUBLISHABLE_KEYS["default"] ?? "sb_publishable_zbEGYX6DGhjFRQf6FWiIWQ_IdYj84nW";
const LEGACY_ANON_KEY = Deno.env.get("SUPABASE_ANON_KEY") ?? "";
const APP_CLIENT_KEYS = new Set([APP_PUBLISHABLE_KEY, LEGACY_ANON_KEY].filter(Boolean));
const ROOM_TTL_MS = 10 * 60 * 1000;
const ACTIVE_TTL_MS = 20 * 60 * 1000;
// Open Relay's published static-auth secret is the free shared TURN fallback.
// Override TURN_SHARED_SECRET and TURN_URLS if a dedicated TURN provider is configured.
const TURN_SHARED_SECRET = Deno.env.get("TURN_SHARED_SECRET") ?? "openrelayprojectsecret";
const TURN_URLS = (Deno.env.get("TURN_URLS") ??
  "turn:staticauth.openrelay.metered.ca:80?transport=udp," +
  "turn:staticauth.openrelay.metered.ca:80?transport=tcp," +
  "turn:staticauth.openrelay.metered.ca:443?transport=tcp," +
  "turns:staticauth.openrelay.metered.ca:443?transport=tcp")
  .split(",").map((value) => value.trim()).filter(Boolean);
const TURN_TTL_SECONDS = 60 * 60;

const corsHeaders = {
  "access-control-allow-origin": "*",
  "access-control-allow-headers": "apikey, authorization, content-type",
  "access-control-allow-methods": "POST, OPTIONS",
  "cache-control": "no-store",
};

function json(body: unknown, status = 200): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { ...corsHeaders, "content-type": "application/json; charset=utf-8" },
  });
}

function randomHex(bytes = 32): string {
  const value = new Uint8Array(bytes);
  crypto.getRandomValues(value);
  return Array.from(value, (item) => item.toString(16).padStart(2, "0")).join("");
}

function randomRoomCode(): string {
  const limit = 0x100000000 - (0x100000000 % 900000);
  const buffer = new Uint32Array(1);
  let value = 0;
  do {
    crypto.getRandomValues(buffer);
    value = buffer[0];
  } while (value >= limit);
  return String(100000 + (value % 900000));
}

async function sha256(value: string): Promise<string> {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return Array.from(new Uint8Array(digest), (item) => item.toString(16).padStart(2, "0")).join("");
}

async function createTurnCredential(username: string): Promise<string> {
  const key = await crypto.subtle.importKey(
    "raw",
    new TextEncoder().encode(TURN_SHARED_SECRET),
    { name: "HMAC", hash: "SHA-1" },
    false,
    ["sign"],
  );
  const signature = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(username));
  return btoa(String.fromCharCode(...new Uint8Array(signature)));
}

async function dbRequest(path: string, method = "GET", body?: unknown, prefer?: string) {
  const headers: Record<string, string> = {
    apikey: SERVICE_ROLE_KEY,
    authorization: "Bearer " + SERVICE_ROLE_KEY,
    accept: "application/json",
  };
  if (body !== undefined) headers["content-type"] = "application/json";
  if (prefer) headers.prefer = prefer;
  const response = await fetch(SUPABASE_URL + "/rest/v1/" + path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  const raw = await response.text();
  let data: unknown = null;
  if (raw) {
    try { data = JSON.parse(raw); } catch { data = raw; }
  }
  return { ok: response.ok, status: response.status, data };
}

async function takeRateLimit(ipHash: string, action: "create" | "join", limit: number, windowSeconds: number) {
  const result = await dbRequest("rpc/th_voice_room_take_rate_limit", "POST", {
    p_ip_hash: ipHash,
    p_action: action,
    p_limit: limit,
    p_window_seconds: windowSeconds,
  });
  if (!result.ok) throw new Error("rate_limit_service_unavailable");
  return result.data === true;
}

function isUuid(value: string): boolean {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);
  if (!SERVICE_ROLE_KEY || !SUPABASE_URL) return json({ error: "server_configuration_error" }, 500);
  const suppliedClientKey = req.headers.get("apikey") ?? "";
  if (!APP_CLIENT_KEYS.has(suppliedClientKey)) return json({ error: "invalid_client_key" }, 401);

  try {
    const reader=req.body?.getReader();
    if(!reader)return json({error:"invalid_body"},400);
    const decoder=new TextDecoder("utf-8",{fatal:true});
    let raw="",size=0;
    try{
      while(true){
        const {done,value}=await reader.read();
        if(done)break;
        size+=value.byteLength;
        if(size>131072){await reader.cancel();return json({error:"body_too_large"},413);}
        raw+=decoder.decode(value,{stream:true});
      }
      raw+=decoder.decode();
    }finally{reader.releaseLock();}
    let body;
    try{body=JSON.parse(raw);}catch{return size>8192?json({error:"body_too_large"},413):json({error:"invalid_body"},400);}
    if(!body||typeof body!=="object"||Array.isArray(body))return json({error:"invalid_body"},400);
    const action = String(body?.action ?? "");
    if (size>8192 && action!=="signal_send") return json({error:"body_too_large"},413);
    if (!["create", "join", "ice", "heartbeat", "leave", "signal_send", "signal_sync"].includes(action)) {
      return json({ error: "invalid_action" }, 400);
    }

    const forwarded = req.headers.get("x-forwarded-for") ?? req.headers.get("x-real-ip") ?? "unknown";
    const ip = forwarded.split(",")[0].trim().slice(0, 100) || "unknown";
    const ipHash = await sha256(ip + ":" + SERVICE_ROLE_KEY);

    if (action === "create" || action === "join") {
      const settings=await dbRequest("th_app_settings?id=eq.1&select=maintenance_mode,feature_flags");
      if(!settings.ok||!Array.isArray(settings.data)||settings.data.length!==1)
        return json({error:"settings_unavailable"},503);
      const config=settings.data[0] as {maintenance_mode?:boolean;feature_flags?:Record<string,unknown>};
      if(config.maintenance_mode===true||config.feature_flags?.voice_enabled===false)
        return json({error:"voice_unavailable"},503);
      const allowed = await takeRateLimit(ipHash, action, action === "create" ? 3 : 8, 60);
      if (!allowed) return json({ error: "too_many_attempts", message: "تعداد تلاش‌ها زیاد است؛ کمی بعد دوباره امتحان کنید." }, 429);
    }

    if (action === "create") {
      const old = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
      await dbRequest("th_voice_rooms?or=(expires_at.lt." + encodeURIComponent(old) + ",closed_at.lt." + encodeURIComponent(old) + ")", "DELETE");
      for (let attempt = 0; attempt < 6; attempt++) {
        const code = randomRoomCode();
        const channelSecret = randomHex(32);
        const participantToken = randomHex(32);
        const expiresAt = new Date(Date.now() + ROOM_TTL_MS).toISOString();
        const inserted = await dbRequest("th_voice_rooms", "POST", {
          code_hash: await sha256(code),
          channel_secret: channelSecret,
          host_token_hash: await sha256(participantToken),
          host_signal_v2: body.signaling_version === 2,
          expires_at: expiresAt,
        }, "return=representation");
        if (inserted.ok && Array.isArray(inserted.data) && inserted.data.length === 1) {
          const room = inserted.data[0] as { id: string };
          return json({
            success: true,
            room_id: room.id,
            code,
            room_secret: channelSecret,
            participant_token: participantToken,
            role: "host",
            signaling_mode: body.signaling_version === 2 ? "waiting" : "legacy",
            expires_at: expiresAt,
          });
        }
        if (inserted.status !== 409) {
          console.error("voice room create failed", inserted.status);
          return json({ error: "room_create_failed" }, 500);
        }
      }
      return json({ error: "room_code_unavailable" }, 503);
    }

    if (action === "join") {
      const code = String(body?.code ?? "").replace(/[۰-۹٠-٩]/g, (digit) => {
        const fa = "۰۱۲۳۴۵۶۷۸۹", ar = "٠١٢٣٤٥٦٧٨٩";
        const faIndex = fa.indexOf(digit), arIndex = ar.indexOf(digit);
        return String(faIndex >= 0 ? faIndex : arIndex);
      });
      if (!/^[0-9]{6}$/.test(code)) return json({ error: "invalid_room_code", message: "کد اتاق باید شش رقم باشد." }, 400);

      const now = new Date().toISOString();
      const lookup = await dbRequest(
        "th_voice_rooms?code_hash=eq." + await sha256(code) +
        "&closed_at=is.null&expires_at=gt." + encodeURIComponent(now) +
        "&select=id,channel_secret,guest_token_hash,host_signal_v2",
      );
      if (!lookup.ok) throw new Error("room_lookup_failed");
      if (!Array.isArray(lookup.data) || lookup.data.length !== 1) {
        return json({ error: "room_not_found", message: "کد اتاق پیدا نشد یا مهلت آن تمام شده است." }, 404);
      }
      const room = lookup.data[0] as { id: string; channel_secret: string; guest_token_hash: string | null; host_signal_v2: boolean };
      if (room.guest_token_hash) return json({ error: "room_full", message: "این اتاق قبلاً توسط یک نفر دیگر پر شده است." }, 409);

      const participantToken = randomHex(32);
      const expiresAt = new Date(Date.now() + ACTIVE_TTL_MS).toISOString();
      const updated = await dbRequest(
        "th_voice_rooms?id=eq." + room.id + "&guest_token_hash=is.null&closed_at=is.null&expires_at=gt." + encodeURIComponent(now),
        "PATCH",
        { guest_token_hash: await sha256(participantToken), joined_at: now, expires_at: expiresAt, guest_signal_v2: body.signaling_version === 2 },
        "return=representation",
      );
      if (!updated.ok || !Array.isArray(updated.data)) throw new Error("room_join_failed");
      if (updated.data.length !== 1) {
        return json({ error: "room_already_joined", message: "این اتاق دیگر قابل پیوستن نیست." }, 409);
      }
      return json({
        success: true,
        room_id: room.id,
        room_secret: room.channel_secret,
        participant_token: participantToken,
        role: "guest",
        signaling_mode: room.host_signal_v2 && body.signaling_version === 2 ? "private" : "legacy",
        expires_at: expiresAt,
      });
    }

    const roomId = String(body?.room_id ?? "");
    const participantToken = String(body?.participant_token ?? "");
    if (!isUuid(roomId) || !/^[0-9a-f]{64}$/i.test(participantToken)) {
      return json({ error: "invalid_room_credentials" }, 400);
    }

    const lookup = await dbRequest("th_voice_rooms?id=eq." + roomId + "&select=id,host_token_hash,guest_token_hash,closed_at,expires_at");
    if (!lookup.ok || !Array.isArray(lookup.data)) throw new Error("room_lookup_failed");
    if (lookup.data.length !== 1) {
      return json({ error: "room_not_found" }, 404);
    }
    const room = lookup.data[0] as {
      id: string;
      host_token_hash: string;
      guest_token_hash: string | null;
      closed_at: string | null;
      expires_at: string;
    };
    const tokenHash = await sha256(participantToken);
    if (tokenHash !== room.host_token_hash && tokenHash !== room.guest_token_hash) {
      return json({ error: "invalid_room_credentials" }, 403);
    }
    if (room.closed_at) return json({ error: "room_closed" }, 410);
    if (Date.parse(room.expires_at) <= Date.now()) return json({ error: "room_expired" }, 410);

    if (action === "signal_send" || action === "signal_sync") {
      const after = body.after ?? 0;
      if (!Number.isSafeInteger(after) || after < 0) return json({error:"invalid_signal"},400);
      if (action === "signal_send" && (typeof body.event !== "string" ||
          !["offer","answer","ice","peer-ready","hangup"].includes(body.event) ||
          !body.payload || typeof body.payload !== "object" || Array.isArray(body.payload))) {
        return json({error:"invalid_signal"},400);
      }
      const result = await dbRequest("rpc/th_voice_signal_v2", "POST", {
        p_room: roomId, p_token_hash: tokenHash,
        p_action: action === "signal_send" ? "send" : "sync",
        p_event: action === "signal_send" ? body.event : null,
        p_payload: action === "signal_send" ? body.payload : null,
        p_after: after,
      });
      if (!result.ok || !result.data || typeof result.data !== "object" || Array.isArray(result.data))
        throw new Error("signal_service_unavailable");
      const data = result.data as {error?:string};
      if (data.error) {
        const status = data.error==="invalid_room_credentials" ? 403 :
          data.error==="room_closed"||data.error==="room_expired" ? 410 :
          data.error==="room_not_found" ? 404 : data.error==="signal_limit"||data.error==="signal_rate_limit" ? 429 :
          data.error==="signaling_unavailable" ? 409 : 400;
        return json({error:data.error},status);
      }
      return json(data);
    }

    if (action === "ice") {
      const expiresAt = Math.floor(Date.now() / 1000) + TURN_TTL_SECONDS;
      const username = String(expiresAt) + ":" + roomId;
      const credential = await createTurnCredential(username);
      return json({
        success: true,
        turn_provider: "metered-openrelay",
        expires_at: new Date(expiresAt * 1000).toISOString(),
        ice_servers: [
          { urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] },
          { urls: TURN_URLS, username, credential },
        ],
      });
    }

    if (action === "heartbeat") {
      const expiresAt = new Date(Date.now() + ACTIVE_TTL_MS).toISOString();
      const updated = await dbRequest("th_voice_rooms?id=eq." + roomId + "&closed_at=is.null&expires_at=gt." + encodeURIComponent(new Date().toISOString()), "PATCH", { expires_at: expiresAt }, "return=representation");
      if (!updated.ok) throw new Error("room_heartbeat_failed");
      if(!Array.isArray(updated.data)||updated.data.length!==1)return json({error:"room_expired"},410);
      return json({ success: true, expires_at: expiresAt });
    }

    const closedAt = new Date().toISOString();
    const closed = await dbRequest("th_voice_rooms?id=eq." + roomId + "&closed_at=is.null", "PATCH", { closed_at: closedAt });
    if (!closed.ok) throw new Error("room_close_failed");
    return json({ success: true });
  } catch (error) {
    console.error("th-voice-room error:", error instanceof Error ? error.message : "unknown_error");
    return json({ error: "voice_room_request_failed" }, 500);
  }
});
