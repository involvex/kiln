# Roadmap

Hobby ship loop for Cursor `/ship-roadmap`. Architecture and milestone tracker stay in [`docs/PLAN.md`](./docs/PLAN.md) and [`docs/ROADMAP.md`](./docs/ROADMAP.md).

**Last reviewed:** 2026-12-31 · **Open GitHub issues:** none

## Now

- [ ] Submit F-Droid fdroiddata MR on/after **2027-02-08** (kit: [docs/fdroid/](./docs/fdroid/); do not open early)

## Next (value order)

Product work after **M72** / `0.2.20` (see [`docs/ROADMAP.md`](./docs/ROADMAP.md) §Next steps):

1. **F-Droid submit** — calendar gate only until 2027-02-08; kit is ready.
2. **Optional** — Kiln-Config Cloudflare sync (PLAN §12; not scheduled).
3. **Low** — HyperOS M1–M8 regression checklist (ad hoc; not a release gate).

## Later (content / comms)

- [x] Stream backup **restore** (SAF/WebDAV) to a temp file instead of full `ByteArray` (symmetric to file-backed backup write)

Share drafts in [`SHARE.md`](./SHARE.md) — ship when useful, not blocking releases:

- [ ] Share M72 ROOT runtime permission backup (most recent feature)
- [ ] Share M73 debloat catalog expansion (catalog v3)
- [ ] Share M71 cleared debloat catalog
- [ ] Share M70 ROOT `/data/user_de/0` backup
- [ ] Share M69 F-Droid refile prep
- [ ] Share M68 debloat license gate
- [ ] Share M66 WebDAV backup destination
- [ ] Share M65 tablet / foldable layouts
- [ ] Share M64 diagnostics extras
- [ ] Share M62 storage treemap
- [ ] Share M61 GitLab + Codeberg release sources
- [ ] Share 0.2.14 device diagnostics
- [ ] Share M63 curated debloat catalog pipeline (empty `packages` today)

## Done

- [x] **M73** Debloat catalog expansion (`m73-debloat-catalog-expansion`; catalog v3, 30 first-party UNSAFE rows; no UAD-NG)
- [x] Cut **0.2.20** (versionCode 24; tag `v0.2.20`) — M72 ROOT runtime permission backup
- [x] Cut **0.2.19** (versionCode 23; tag `v0.2.19`) — Settings cache clear + file-backed backup write/restore
- [x] Cut **0.2.18** (versionCode 22; tag `v0.2.18`) — ABI-aware GitHub APK pick
- [x] Cut **0.2.17** (versionCode 20; tag `v0.2.17`) — M71 Kiln-first-party UNSAFE denylist catalog
- [x] **M71** Cleared debloat import (`m71-cleared-debloat-import`; `kiln-first-party-denylist`; no UAD-NG)
- [x] Cut **0.2.16** (versionCode 19; tag `v0.2.16`) — M70 `/data/user_de/0` backup
- [x] **M70** ROOT `/data/user_de/0` backup (`m70-user-de-backup`; `app_de_data.tar` beside CE; user 0 only)
- [x] Cut **0.2.15** (versionCode 18; tag `v0.2.15`) — M61–M69 since 0.2.14
- [x] **M69** F-Droid refile prep (`m69-fdroid-refile-prep`; recipe + MR draft; submit after 2027-02-08)
- [x] **M68** Debloat data license gate (`m68-debloat-license-gate`; UAD-NG GPL-3.0 not cleared; `packages: []`)
- [x] **M67** ROOT `/data/data` backup (`m67-root-data-backup`; Magisk opt-in + libsu; CE only until M70)
- [x] **M66** WebDAV backup destination (`m66-webdav-backup`; not Cloudflare/R2)
- [x] **M65** Tablet/foldable: NavigationRail + list-detail (`m65-tablet-layouts`)
- [x] **M64** Diagnostics extras: cpuinfo + thermals cards (`m64-diagnostics-extras`)
- [x] **M63** Curated debloat ratings pipeline (`m63-curated-debloat-ratings`; packages still empty)
- [x] **M62** Storage treemap of largest consumers (`m62-storage-treemap`)
- [x] **M61** GitLab + Codeberg release sources (`m61-gitlab-codeberg`)
- [x] **M60** Device diagnostics docs closeout (mark Done after #111 / 0.2.14; seed this ROADMAP)
- [x] **M60** Device diagnostics implementation ([#111](https://github.com/involvex/kiln/pull/111), `0.2.14`)