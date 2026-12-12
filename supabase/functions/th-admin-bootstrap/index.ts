import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control":"no-store",
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), { status, headers: corsHeaders });
}

function toHex(bytes: ArrayBuffer) {
  return Array.from(new Uint8Array(bytes), (b) => b.toString(16).padStart(2, "0")).join("");
}

function makePassword() {
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#$%_-";
  const bytes = new Uint8Array(28);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (b) => alphabet[b % alphabet.length]).join("");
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
  if (req.method === "OPTIONS") return new Response("ok", { headers: corsHeaders });
  if (req.method !== "POST") return json({ error: "Method not allowed" }, 405);

  try {
    const body = await boundedBody(req, 16384);
    const bootstrapCode = String(body?.bootstrap_code ?? "").trim();
    if (bootstrapCode.length < 30 || bootstrapCode.length > 200) {
      return json({ error: "کد راه‌اندازی معتبر نیست." }, 400);
    }

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    if (!supabaseUrl || !serviceKey) {
      return json({ error: "تنظیمات امن سرور Supabase در دسترس نیست." }, 500);
    }

    const admin = createClient(supabaseUrl, serviceKey, {
      auth: { autoRefreshToken: false, persistSession: false },
    });

    const { data: admins, error: adminsError } = await admin
      .from("th_admins")
      .select("user_id")
      .limit(1);
    if (adminsError) throw adminsError;
    if (admins && admins.length > 0) {
      return json({ error: "پنل قبلاً راه‌اندازی شده است. از صفحه ورود استفاده کنید." }, 409);
    }

    const { data: bootstrap, error: bootstrapError } = await admin
      .from("th_admin_bootstrap")
      .select("token_hash, expires_at, used_at")
      .eq("id", 1)
      .maybeSingle();
    if (bootstrapError) throw bootstrapError;
    if (!bootstrap || bootstrap.used_at || new Date(bootstrap.expires_at).getTime() < Date.now()) {
      return json({ error: "کد راه‌اندازی منقضی شده یا قبلاً استفاده شده است." }, 410);
    }

    const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(bootstrapCode));
    const suppliedHash = toHex(digest);
    if (suppliedHash !== bootstrap.token_hash) {
      return json({ error: "کد راه‌اندازی اشتباه است." }, 401);
    }

    const username = "admin";
    const email = "admin@telefon-hooshmand.invalid";
    const password = makePassword();

    const { data: created, error: createError } = await admin.auth.admin.createUser({
      email,
      password,
      email_confirm: true,
      user_metadata: { username, app: "telefon-hooshmand" },
    });
    if (createError || !created.user) {
      return json({ error: createError?.message ?? "ساخت حساب مدیر ناموفق بود." }, 409);
    }

    const { error: profileError } = await admin.from("th_admins").insert({
      user_id: created.user.id,
      username,
    });
    if (profileError) {
      await admin.auth.admin.deleteUser(created.user.id);
      throw profileError;
    }

    const { error: consumeError } = await admin
      .from("th_admin_bootstrap")
      .update({ used_at: new Date().toISOString() })
      .eq("id", 1)
      .is("used_at", null);
    if (consumeError) {
      await admin.from("th_admins").delete().eq("user_id", created.user.id);
      await admin.auth.admin.deleteUser(created.user.id);
      throw consumeError;
    }

    await admin.from("th_app_audit_logs").insert({
      admin_user_id: created.user.id,
      action: "initial_admin_created",
      details: { username },
    });

    return json({
      success: true,
      username,
      password,
      message: "این رمز فقط همین یک‌بار نمایش داده می‌شود. آن را در جای امن نگه دارید.",
    });
  } catch (error) {
    if(error instanceof RangeError)return json({error:"body_too_large"},413);
    if(error instanceof SyntaxError)return json({error:"invalid_body"},400);
    console.error("telefon-hooshmand bootstrap error", error);
    return json({ error: "راه‌اندازی مدیر انجام نشد. لطفاً گزارش خطای سرور را بررسی کنید." }, 500);
  }
});
