import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, jwtVerify } from "npm:jose@5.9.6";

const REPOSITORY = "gptyar-web/smartphone-android";
const BRANCH_REF = "refs/heads/main";
const WORKFLOW_REF = "gptyar-web/smartphone-android/.github/workflows/build-apk.yml@refs/heads/main";
const OIDC_AUDIENCE = "telefon-hooshmand-release-upload";
const BUCKET = "telefon-hooshmand-apks";
const EXPECTED_CERTIFICATE = "826f166a4963e424352ad12624bb333095f6a12d940007796f25db9d79f592d1";
const MAX_APK_SIZE = 150 * 1024 * 1024;
const JWKS = createRemoteJWKSet(new URL("https://token.actions.githubusercontent.com/.well-known/jwks"));

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" },
  });
}

function decodeBase64Utf8(value: string): string {
  const binary = atob(value);
  const bytes = Uint8Array.from(binary, (char) => char.charCodeAt(0));
  return new TextDecoder().decode(bytes);
}

async function sha256(bytes: Uint8Array): Promise<string> {
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", bytes));
  return Array.from(digest, b => b.toString(16).padStart(2, "0")).join("");
}

Deno.serve(async (req: Request) => {
  if (req.method !== "POST") return json({ error: "method_not_allowed" }, 405);

  try {
    const authorization = req.headers.get("authorization") ?? "";
    const match = authorization.match(/^Bearer\s+(.+)$/i);
    if (!match) return json({ error: "missing_github_oidc_token" }, 401);

    const { payload } = await jwtVerify(match[1], JWKS, {
      issuer: "https://token.actions.githubusercontent.com",
      audience: OIDC_AUDIENCE,
    });

    if (
      payload.repository !== REPOSITORY ||
      payload.ref !== BRANCH_REF ||
      payload.workflow_ref !== WORKFLOW_REF ||
      payload.event_name !== "workflow_dispatch"
    ) {
      return json({ error: "github_workflow_not_authorized" }, 403);
    }

    const mode = req.headers.get("x-th-release-mode") ?? "publish";
    const sourceCommit = String(payload.sha ?? "").toLowerCase();
    const certificate = (req.headers.get("x-th-apk-cert-sha256") ?? "").trim().toLowerCase();
    const expectedCertificate = EXPECTED_CERTIFICATE;
    if (!["stage","publish"].includes(mode) || !/^[0-9a-f]{40}$/.test(sourceCommit)
      || !/^[0-9a-f]{64}$/.test(certificate) || certificate !== expectedCertificate) {
      return json({error:"verified_signing_identity_required"},403);
    }
    const versionName = (req.headers.get("x-th-version-name") ?? "").trim();
    const versionCode = Number(req.headers.get("x-th-version-code") ?? "0");
    const policy = (req.headers.get("x-th-update-policy") ?? "optional").trim();
    const notesEncoded = req.headers.get("x-th-release-notes-base64") ?? "";
    if(notesEncoded.length>30000)return json({error:"release_notes_too_long"},400);
    const notes = notesEncoded ? decodeBase64Utf8(notesEncoded) : "";
    const minSupportedCode = Number(req.headers.get("x-th-min-supported-version-code") ?? "1");
    const declaredSha256 = (req.headers.get("x-th-apk-sha256") ?? "").trim().toLowerCase();
    if (!/^[0-9a-f]{64}$/.test(declaredSha256)) {
      return json({ error: "invalid_apk_sha256" }, 400);
    }

    if (!/^[0-9A-Za-z][0-9A-Za-z._+-]{0,39}$/.test(versionName)) {
      return json({ error: "invalid_version_name" }, 400);
    }
    if (!Number.isInteger(versionCode) || versionCode < 1 || versionCode > 2100000000) {
      return json({ error: "invalid_version_code" }, 400);
    }
    if (!["optional", "mandatory"].includes(policy)) {
      return json({ error: "invalid_update_policy" }, 400);
    }
    if (!Number.isInteger(minSupportedCode) || minSupportedCode < 1 || minSupportedCode > versionCode) {
      return json({ error: "invalid_min_supported_version_code" }, 400);
    }
    if (notes.length > 5000) return json({ error: "release_notes_too_long" }, 400);

    const declaredLength = Number(req.headers.get("content-length") ?? "0");
    if (declaredLength > MAX_APK_SIZE) return json({ error: "apk_too_large" }, 413);

    const reader = req.body?.getReader();
    if (!reader) return json({ error: "missing_apk_body" }, 400);
    const chunks: Uint8Array[] = [];
    let total = 0;
    try {
      while (true) {
        const { done, value } = await reader.read();
        if (done) break;
        total += value.byteLength;
        if (total > MAX_APK_SIZE) {
          await reader.cancel();
          return json({ error: "apk_too_large" }, 413);
        }
        chunks.push(value);
      }
    } finally { reader.releaseLock(); }
    const bytes = new Uint8Array(total);
    let offset = 0;
    for (const chunk of chunks) { bytes.set(chunk, offset); offset += chunk.byteLength; }
    chunks.length = 0;
    if (bytes.length < 1024 || bytes.length > MAX_APK_SIZE) {
      return json({ error: "invalid_apk_size" }, 400);
    }
    if (bytes[0] !== 0x50 || bytes[1] !== 0x4b) {
      return json({ error: "invalid_apk_signature" }, 400);
    }

    const apkSha256 = await sha256(bytes);
    if (apkSha256 !== declaredSha256) return json({ error: "apk_sha256_mismatch" }, 400);

    const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
    const serviceRoleKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
    if (!supabaseUrl || !serviceRoleKey) {
      console.error("Missing Supabase service configuration");
      return json({ error: "server_configuration_error" }, 500);
    }

    const admin = createClient(supabaseUrl, serviceRoleKey, {
      auth: { autoRefreshToken: false, persistSession: false },
    });

    const safeName = "TelefonHooshmand-" + versionName.replace(/[^0-9A-Za-z._-]/g, "_") + ".apk";
    const objectPath = "releases/" + versionCode + "/" + safeName;

    const { data: existingRelease, error: existingError } = await admin
      .from("th_app_releases")
      .select("id,version_name,apk_object_path,is_published,apk_sha256,update_policy,channel")
      .eq("version_code", versionCode)
      .maybeSingle();
    if (existingError) throw existingError;

    // Never overwrite or remove any stored APK, including orphan uploads.
    async function storedHash(path: string): Promise<string | null> {
      const { data, error } = await admin.storage.from(BUCKET).download(path);
      if (error || !data || data.size > MAX_APK_SIZE) return null;
      return await sha256(new Uint8Array(await data.arrayBuffer()));
    }

    if(existingRelease && (existingRelease.version_name!==versionName || existingRelease.apk_sha256!==apkSha256
      || existingRelease.apk_object_path!==objectPath || await storedHash(objectPath)!==apkSha256)) {
      return json({error:"version_code_already_used"},409);
    }

    const { error: uploadError } = await admin.storage.from(BUCKET).upload(objectPath, bytes, {
      contentType: "application/vnd.android.package-archive",
      cacheControl: "3600",
      upsert: false,
    });
    if (uploadError && await storedHash(objectPath) !== apkSha256) {
      return json({ error: "apk_storage_conflict_or_upload_failed" }, 409);
    }

    if(mode==="stage")return json({success:true,staged:true,version_code:versionCode,apk_sha256:apkSha256,apk_object_path:objectPath});
    // The existing production RPC is service-role-only and validates version
    // monotonicity, stored object existence, hash format, and stable-channel
    // idempotency. GitHub OIDC + the pinned signing certificate are verified
    // above; the separate administrator MFA migration remains deferred.
    const { data: releaseId, error: publishError } = await admin.rpc("th_publish_release_from_ci_v2", {
      p_version_name:versionName,
      p_version_code:versionCode,
      p_release_notes:notes,
      p_update_policy:policy,
      p_apk_object_path:objectPath,
      p_min_supported_version_code:minSupportedCode,
      p_apk_sha256:apkSha256
    });
    if (publishError || !releaseId) {
      throw publishError ?? new Error("release_id_not_returned");
    }

    return json({
      success: true,
      release_id: releaseId,
      apk_sha256: apkSha256 || null,
      version_name: versionName,
      version_code: versionCode,
      update_policy: policy,
      apk_object_path: objectPath,
      size_bytes: bytes.length,
    });
  } catch (error) {
    console.error("th-ci-release-upload error:", error instanceof Error ? error.name : "backend_error");
    return json({ error: "release_upload_failed" }, 500);
  }
});