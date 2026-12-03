# M70 — ROOT `/data/user_de/0` backup

> Branch `m70-user-de-backup`. Extends M67 FULL_BACKUP with user-0 device-encrypted app data.

## In scope

- Allowlist: `TAR_APP_DE_DATA_OUT` / `TAR_APP_DE_DATA_IN` / `RESTORECON_APP_DE_DATA` / `LS_APP_DE_DATA`
- Fixed root `/data/user_de/0/<pkg>` only (never concatenate a user id from input)
- Pack `app_de_data.tar` beside `app_data.tar` when the DE dir exists; missing dir skips independently
- Restore: install → force-stop → extract CE → extract DE → `restorecon` on each tree
- Honesty strings DE + EN (drop “user_de deferred”)
- Unit tests: allowlist path + zip round-trip for both tar entries

## Out of scope

- Per-user DE paths (`/data/user_de/<id>` for census users)
- Permission-state backup, R2/S3, invented debloat, GPL copy, adb install without ask
- Debloat catalog import (still blocked on non-GPL source)
- F-Droid submit (after 2027-02-08)

## Done when

- [ ] ROOT tier packs `/data/user_de/0` when capable; CE skip/DE skip independent
- [ ] No new privilege capability; still Magisk opt-in + `FULL_BACKUP` only
- [ ] `spotlessCheck detekt lint testDebugUnitTest assembleDebug` green
