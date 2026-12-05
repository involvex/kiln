# M71 — Cleared debloat catalog import

> Branch `m71-cleared-debloat-import`. After M70 / `v0.2.16`. First license-cleared `debloat-db.json` rows.

## In scope

- Source gate: Kiln-first-party `kiln-first-party-denylist` (Apache-2.0) in `docs/reference.md` + root `NOTICE`
- Import UNSAFE rows 1:1 from `ProtectedPackages.HARD_PACKAGES` plus `dev.involvex.kiln` (PLAN §4.10 hard denylist)
- Keep UNKNOWN for unlisted packages; no RECOMMENDED/ADVANCED/EXPERT OEM rows; no UAD-NG
- Parser/unit tests against the shipped asset; honest Debloat catalog meta + EN/DE copy
- Docs: ROADMAP/PLAN/README/capability matrix; cut **0.2.17**

## Out of scope

- Invented OEM “safe to remove” ratings; importing UAD-NG GPL-3.0 lists
- Remote catalog fetch; F-Droid submit (after 2027-02-08); R2/permission-state backup

## Done when

- [x] `debloat-db.json` has first-party UNSAFE rows only; SPDX + NOTICE updated
- [x] Unit tests green (shipped asset ↔ hard denylist)
- [x] `spotlessCheck detekt lint testDebugUnitTest assembleDebug` green
- [x] Version **0.2.17** (versionCode 20) documented
