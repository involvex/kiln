# M73 — Debloat catalog expansion (platform providers / core services)

> Branch `m73-debloat-catalog-expansion`. After M72 / `v0.2.20`. Implements ROADMAP `## Next` #2 (grow `kiln-first-party-denylist`).

## In scope

- Grow the Kiln-first-party catalog from 16 to 30 rows (catalog `version` 2 → 3): +14 **UNSAFE-only** rows for AOSP platform providers and core services (contacts / telephony / calendar / downloads / media providers, KeyChain, Bluetooth (AOSP + Google), NFC, NetworkStack, tethering, cell broadcast service + legacy receiver)
- Extend `ProtectedPackages.HARD_PACKAGES` 1:1 so catalog ↔ hard denylist stays a bijection (catalog = hard packages + Kiln itself)
- SDK-scope the split packages in schema fields (`minSdk`/`maxSdk`): media provider module ≥30 vs legacy ≤29; cell broadcast service ≥31 vs receiver ≤30
- Schema/license tests: bijection, UNSAFE-only (no RECOMMENDED / ADVANCED / EXPERT / UNKNOWN in shipped asset), per-row label/vendor/description/breaks completeness, duplicate-`pkg` guard, SDK bounds
- Docs: `docs/reference.md` provenance, `NOTICE`, PLAN §4.10, ROADMAP capability matrix, CHANGELOG `[Unreleased]`

## Out of scope

- RECOMMENDED / ADVANCED / EXPERT OEM “safe to remove” ratings (no cleared third-party source yet; never invent, never UAD-NG GPL-3.0)
- Remote catalog fetch; app version bump / tag / release; F-Droid submit (not before 2027-02-08)

## Done when

- [x] `debloat-db.json` v3 has 30 first-party UNSAFE rows only; SPDX + NOTICE updated
- [x] Unit tests green (shipped asset ↔ hard denylist bijection, no invented ratings)
- [x] `spotlessCheck detekt lint testDebugUnitTest assembleDebug` green (see PR)
