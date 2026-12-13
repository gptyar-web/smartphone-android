# Android + Windows implementation register (code only)

This development branch combines the previously separate native feature work and
the stage 1/2 baseline corrections. It is not a release candidate. Per the
owner's December 13, 2026 instruction, no tests, builds, deployments, merges or
production migrations are to be started for this branch until separately
authorized. Existing test sources and workflow definitions are retained for
later use.

## Source coverage (not acceptance)

| # | Capability | Android implementation | Windows implementation |
|---|---|---|---|
| 1 | Permanent group audio | MainActivity, GroupView, CallService, native/media.js, native/rooms.js | Desktop host, native/media.js, native/rooms.js |
| 2 | Personal app command | MainActivity, PersonalCommandPolicy, th-personal-codes | native/app.js, desktop/Program.cs, th-windows |
| 3 | Group file transfer | GroupView, native/rooms.js, th-groups | native/rooms.js, desktop/Program.cs, th-groups |
| 4 | Optional chat | native/rooms.js, th-groups, th_groups_v1.sql | Same shared implementation |
| 5 | Network measurements | native/rooms.js, th-groups | Same shared implementation |
| 6 | Personal file command | MainActivity, SAF persisted read grant | native/app.js, desktop/Program.cs |
| 7 | Join approval | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 8 | Block new membership | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 9 | Polls | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 10 | Raise hand | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 11 | Multiple administrators | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 12 | Shared file center | native/rooms.js, th-groups | Same shared implementation |
| 13 | Pinned message | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 14 | Private messages | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 15 | Read receipts | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 16 | Edit message | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 17 | Delete message | native/rooms.js, th_groups_v1.sql | Same shared implementation |
| 18 | Message search | native/rooms.js, native/core.js, th_groups_v1.sql | Same shared implementation |
| 19 | Tehran clock and Solar Hijri dates | IranClock, MainActivity, native/core.js | native/core.js |
| 20 | Local application lock | DeviceVault, AppGate, MainActivity | desktop/Vault.cs, desktop/Program.cs |

The source map describes implementation paths, not proof that every subrequirement
is fulfilled. Shared room functions are packaged inside the two native programs.
The existing web-user page is not extended with these new features. Earlier
developers' baseline web security work remains in the ancestor history.

## Integrated code changes

- Retain the stage 1 private v2 two-party signaling and the legacy fallback.
- Use the dedicated reservation-only endpoint for Android personal commands.
- Persist an unfinished group-entry request before sending it; repeated requests
  with the same credential recover the original room.
- Provide recoverable credential rotation, bounded group signaling and protection
  against stale sessions.
- Persist Windows command history in the DPAPI vault, use real installed version
  metadata and atomically save downloaded files.
- Convert Persian civil-date searches to the server's date filter, and display
  Tehran time independently of device timezone.
- Provide cancelable network measurements using actual payload transfers.
- Reject redirects for native JSON and privileged server-side API requests.

## Known limitations and deployment gates

- The group media implementation is a bounded WebRTC mesh (maximum eight active
  or pending members per room). A suitable TURN service must be configured using
  the server-only TURN_SHARED_SECRET and TURN_URLS. No paid service is provisioned.
  Physical-device media, long-running/background calls and network transition
  behavior remain unverified.
- Mixed legacy browser/APK voice rooms remain on the existing compatibility
  protocol; do not describe those rooms as authenticated private v2 signaling.
- Group file allowlist and 1-3 MiB configurable cap are intentionally conservative.
  Signature/content checks are not a full malware scanner. Physical file-picker
  and app-launch behavior has not been verified by this integration.
- Newly reserved server command identifiers cannot be known by an offline client.
  Registration requires an online lookup; known reservations retain priority.
- The production owner must personally enroll and verify MFA before enforcing
  it. No administrator or account data has been changed.
- Staged SQL and Edge Function deployment order needs coordinated acceptance:
  baseline hardening and verified-release migrations, private voice signaling,
  native quota, groups, Windows, then matching functions. No production migration
  has been run.
- Windows installer signing, original Android signing, download/update integrity
  and protected release publication require separate authorization and evidence.
- All new changes remain untested. Do not equate source coverage with feature
  completion; static integration review and full acceptance still remain.
