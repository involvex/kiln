# Roadmap

Hobby ship loop for Cursor `/ship-roadmap`. Architecture and milestone tracker stay in [`docs/PLAN.md`](./docs/PLAN.md) and [`docs/ROADMAP.md`](./docs/ROADMAP.md).

## Now

- [ ] Submit F-Droid fdroiddata MR on/after **2027-02-08** (kit: [docs/fdroid/](./docs/fdroid/); do not open early)

## Later

- [ ] Share 0.2.14 device diagnostics (draft in SHARE.md)
- [ ] Share M61 GitLab + Codeberg release sources (draft in SHARE.md)
- [ ] Share M62 storage treemap (draft in SHARE.md)
- [ ] Share M63 curated debloat catalog pipeline (draft in SHARE.md)
- [ ] Share M64 diagnostics extras (draft in SHARE.md)
- [ ] Share M65 tablet / foldable layouts (draft in SHARE.md)
- [ ] Share M66 WebDAV backup destination (draft in SHARE.md)
- [ ] Share M67 ROOT `/data/data` backup (draft in SHARE.md)
- [ ] Share M68 debloat license gate (draft in SHARE.md)
- [ ] Share M69 F-Droid refile prep (draft in SHARE.md)
- [ ] Share M70 ROOT `/data/user_de/0` backup (draft in SHARE.md)
- [ ] Share M71 cleared debloat catalog (draft in SHARE.md)

## Done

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
