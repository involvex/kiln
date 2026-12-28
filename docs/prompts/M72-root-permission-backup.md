# M72 — ROOT runtime permission-state backup

> Branch `m72-root-permission-backup`. Completes PLAN §4.6 ROOT backup: CE + DE + permissions.

## In scope

- Snapshot granted dangerous/runtime permissions into `metadata.json` when `FULL_BACKUP` is available
- Additive metadata (`includesRuntimePermissions`, `grantedRuntimePermissions`); old archives restore as before
- Allowlisted `pm grant` beside existing `pm revoke`; same package/permission escaping
- Restore after APK install / data extract; per-permission failures continue and surface in UI
- Honest DE + EN copy; restore stays confirm-first
- Unit tests: metadata round-trip, allowlist argv, restore applies only recorded grants

## Out of scope

- AppOps / special-access restore; per-user DE paths; R2/S3; invented debloat; F-Droid submit (after 2027-02-08)

## Done when

- [x] ROOT backup records runtime grants; NONE/SHIZUKU archives omit them
- [x] Restore re-applies only recorded grants through `PrivilegedExecutor`
- [x] `spotlessCheck detekt lint testDebugUnitTest assembleDebug` green
