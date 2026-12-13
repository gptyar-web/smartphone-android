# Telefon Hooshmand: verification and controlled rollout

## Android boundaries

- `MainActivity`: presentation and Android lifecycle, permission and intent handling.
- `DialerInput`: deterministic input normalization and emergency/command classification; Android supplies the actual emergency detector.
- `network/JsonApi`: centralized bounded JSON transport, origin checks, timeouts, redirect refusal and guaranteed disconnect.
- `updates/ReleasePolicy`: deterministic channel fallback, monotonic version selection and rollout.
- `security/FileIntegrity`: streaming SHA-256 validation.
- `storage/BackupStore`: versioned allowlist, validation before commit, never restores credentials or lock settings.
- `utils/ActivityWorkers`: bounded worker queue; cancellation on destruction.
- `VoiceRoomClient`: WebRTC session/signaling client; native v2 pairs use authenticated HTTP signaling instead of a public Realtime topic. Physical cross-device media remains acceptance work.

The extraction is incremental. This is not a claim that every presentation/data dependency has been fully redesigned.

## Automated checks

| Workflow | Scope |
| --- | --- |
| verify.yml | Android Lint, JVM unit tests, Debug APK; JavaScript syntax and browser smoke against intercepted fixture API |
| android-emulator.yml | Actual Android instrumentation on API 35; `-PthOfflineTest=true` isolates the app from production |
| backend-verify.yml | Local Supabase migrations, role/RLS and verified release SQL; real HTTP support, telemetry, room lifecycle, private signaling authorization, and actual local Auth TOTP enrollment/verification |

Browser media verification uses the unchanged legacy guest page, a local test host, real WebRTC RTP in both directions and synthetic audio. It does not establish real TURN, Android cross-device audio or production signaling performance.

Never point tests at the shared production database. The local CI stack uses synthetic data and is discarded after each run. Browser fixtures are not a real admin login/MFA integration test. Room lifecycle HTTP tests are not voice media tests.

## Versioned voice signaling

- Apply `supabase/pending/th_voice_signaling_v2.sql` before deploying the matching `th-voice-room` Edge Function. It adds only telephone-specific resources. Never change global Realtime settings on the shared project.
- Both current native clients advertise signaling version 2. A v2 host waits for authenticated negotiation. A v2 pair polls the server-side, token-authorized relay, cannot silently downgrade after private mode is selected, and never opens a public Realtime topic.
- Older APKs and the unchanged legacy browser continue the v1 topic protocol. Mixed-version calls are **not** authorized private signaling; preserving old web compatibility requires that distinction. Do not claim legacy rooms are private.
- Test the new path between physical devices, including TURN and network changes, and test the original web client against a v2 host. Server/CI smoke tests do not replace these acceptance checks.
- The sole production owner must personally register and verify a second factor before MFA is enforced. Local Auth TOTP tests are not evidence of real owner enrollment. Do not lock out the owner.

## Controlled release

1. Confirm required automated checks for the exact release commit, and finish real device and audio acceptance (Android–Android and Android–Windows, network change, TURN, microphone permission and audio both ways).
2. Record the approved exact commit SHA in environment variable `TH_RELEASE_ACCEPTED_SHA`; record the independently verified original certificate SHA-256 in `TH_RELEASE_CERT_SHA256` for GitHub's protected stable-release environment and the same value as an Edge Function secret.
3. Before production changes, inspect only Telefon Hooshmand tables/policies, secure a rollback plan, verify owner MFA enrollment, and test compatibility with installed versions. Do not modify global settings or unrelated Supabase resources.
4. Apply the staged SQL in the order used in backend-verify.yml only after the staging validation is complete. Deploy the changed Edge Functions and panel together in a coordinated window. Revocation of the legacy publisher intentionally blocks old direct publish clients.
5. Increase versionCode above all released versions and update versionName in app/build.gradle. The release workflow reads these from the single Gradle source and compares APK metadata. Never change the existing signing key.
6. Dispatch Build Android APK with no flags to build a signed candidate. Dispatch with stage=true to register the CI-attested object for manual Stable or Beta release in the panel; publish=true additionally publishes Stable. Both flags require exact-commit acceptance and verified signing identity.
7. For manual panel publication choose the same CI-produced APK, enter its version details, and the panel matches its SHA-256 to a registered artifact. It no longer uploads arbitrary release APKs.
8. Stop distribution via the controlled unpublish RPC; don't replace or delete an old APK. For rollback, build and sign corrected code under a new higher versionCode.

## Acceptance blockers

Do not mark all sixteen areas complete until real device/audio tests, live MFA and controlled staged deployment are verified. No stable deployment is authorized by the automated smoke checks alone.
