# Spec-to-package-kit mapping

This maps Oppy's *Browser Companion & AI Playtesting Spec v1.0* onto the package kit as it exists
today (`package-kit/schema/unquiet-mile.schema.json`, format version 1). The spec asked for this table
first, so that nothing renames working fields.

**Rule of thumb.** Anything the kit already expresses stays exactly as it is. New things are added as
optional fields in a **kit v1.1**. A v1 package stays valid v1.1 with no migration. Nothing here has
been added to the schema yet; each row says which phase adds it.

Legend: **Exists** means the kit and the Android engine already do it, and the web engine ports it as-is.
**Engine** means it needs no package field, because it is a rule in the engine (documented in `RULES.md`).
**v1.1** means a new optional package field is needed.

## Already in the kit (ported unchanged in phase A)

| Spec item | Kit field / path | Status |
|---|---|---|
| World vs case separation | `world.json` / `cover.json` + `case.json` | Exists |
| Neutral IDs | `st.###`, `ev.###`, `b.###`, `en.###`, `pl.*`, `c.*`, `cc.###` patterns | Exists |
| Fictional place to real location binding | `places[].locationId` (Location Creator UUID) | Exists. The web uses `contract/fixtures/sim/*.json` bindings instead (synthetic metres) |
| Safe viewpoint, daylight-only, private home | `places[].viewingNote`, `daylightOnly`, `private` | Exists |
| Knowledge model: statements, claims, proofs, hypotheses, anomalies | `statements`, `assert`, `proofs`, `pinHypothesis`, `revealAnomaly` | Exists |
| One condition language everywhere | `$defs/condition` (23 keys) | Exists |
| JSON dialogue trees, conditional follow-ups | `dialogues[].nodes[].choices[].when` | Exists |
| Expedition auto-resolve with recap | `dialogues[].autoResolve`, `puzzles[].autoResolve` | Exists |
| Encounter at a place, conditions, replay policy | `encounters[].when`, `once` | Exists |
| Non-AR alternative and remote alternative | `encounters[].fallback`, `encounters[].remote` | Exists (required when `essential`) |
| Hotspots with normalised rect | `presentation.hotspots[].x/y/w/h`, `when`, `effects` | Exists. Centre-based x/y; see note 1 |
| Distance gates | `{ "distance": { "scope", "atLeastM" } }` | Exists. Now compared in exact millimetres (note 2) |
| Final theory with several outcomes | `conclusion.questions/outcomes/requireCited/lingering` | Exists |
| Case closure commits world effects once | `exports.worldFlags`, `exports.relationships`, `placeStates[].persist`, `evidence[].archival` | Exists |
| Fictional currency from content | effect `currency` | Exists. Staged in the case, paid on closure |
| Intensity variants | `text` / `assetVariants` objects | Exists |
| Spoiler-safe notifications | `notification` (60 chars) | Exists |
| Narrative rival | `rivals[].stages[]` | Exists. Stays separate from the league (spec Q8) |

## Engine rules (no package change)

| Spec item | Where | Phase |
|---|---|---|
| Integer mm, 1 mile = 1,609,344 mm, sovereigns = floor(mm x 100 / 1,609,344) on the aggregate | `web/src/engine/units.ts` | A (done) |
| Seeded `chance` | `casework.ts` `cond("chance")` | A (done) |
| Origin tag on every credit (`SIMULATED_WEB`); web has no real-distance path | `types.ts`, `sim.ts` | A (done) |
| 40 m entry, 60 m leave, 120 m alert with 5-min cooldown, fix <= 25 m and <= 30 s | `sim.ts` | A (done) |
| Safety booleans, unknown = unsafe; walking resets "safe" to unknown | `sim.ts`, `reducer.ts` | A (done) |
| Revision, expectedRevision, permanent action-ID de-duplication, atomic failure | `game.ts` | A (done) |
| Dialogue node and choice effects apply once | `casework.ts enterNode`, `reducer.ts CHOOSE` | A (done) |
| Relationship clamped to -3..+3 | `casework.ts` | A (done) |
| +50 first case closure, +20 first optional encounter | `reducer.ts` | A (done) |
| Save envelope, origin and version checks, 5 MiB cap | `game.ts` | A (done) |
| Trace JSONL and replay digest | `game.ts` | A (done) |
| Weekly league maths, rival schedules | new `league.ts` | C |
| Free-exploration 250 m buckets and SHA-256 selection | new `exploration.ts` | B |

## Additions proposed for kit v1.1

All optional. Defaults keep every v1 package behaving exactly as it does today.

| Spec item | Proposed field | Type | Default | Phase |
|---|---|---|---|---|
| Veil state as a condition | condition `{ "veil": true }` (**built**, sandbox) | boolean | n/a | B |
| Lens-gated hotspots (Observer, Victorian, Cipher) | condition `{ "lens": "cipher" }`, true only while the Veil is down with that lens; used in `hotspots[].when` (**built**, sandbox) | enum | n/a | B |
| Paired Veil image for a scene | `presentation.veilImage` (**built**, sandbox; without one the player sees the ordinary photo through filters) | asset variants | none | B |
| Animated overlay layer | `presentation.layers[]` with `asset`, `rect`, `motion` (`sway`/`glow`/`none`) | array | `[]` | B |
| Stable hotspot ID | `hotspots[].id` (`hs.###`) | string | index-based key `en.####i` (what Android uses now) | B |
| Hotspot rect origin | `hotspots[].origin` = `center` or `topLeft` | enum | `center` (today's meaning) | B |
| Free-exploration templates | world `exploration[]`: `id`, `kind`, `when`, `presentation`, `onComplete`, `cooldownH`, `once` | array | `[]` | B |
| Equipment definitions | world `items[]`: `id`, `name`, `effect`, `starter`, `critical` | array | `[]` | C |
| Gear and shop | effect `giveItem`; condition `{ "item": "it.001" }`; world `shop[]`: `item`, `price`, `requires` | | none | C |
| Combat encounter data | `encounters[].confrontation`: `integrity`, `responses[]`, `weakpoints[]`, `ritual[]`, `reason` (condition), `onResolve` | object | none (no combat) | C |
| League rival profiles | world `league.rivals[]`: `character`, `distanceRatio`, `commitmentFraction`, `investigation`, `challenge` | object | none (league off) | C |
| Investigation/challenge award IDs | effect `achievement` (`ac.###`, category `investigation` or `challenge`) | string | none | C |
| Accessibility skip for an essential site | `encounters[].accessible`: `true` means the illustrated alternative needs no visit | boolean | see note 3 | B |

## Notes and conflicts found

1. **Hotspot coordinates.** The spec's example uses `rect: [x, y, w, h]` from the top-left. The kit uses
   centre `x, y` plus `w, h`. We keep the kit's meaning and convert at render time, rather than renaming.
2. **Mile length.** `PACKAGE_GUIDE.md` says "1 mile = 1609 m". The engine now uses 1,609.344 m exactly,
   and the guide should be corrected. Gates written in metres are unaffected.
3. **Alternatives without extra effort.** The kit's `remote` alternative usually asks for extra distance.
   The spec says an unsafe, private or night-only place must never cost extra distance or time. Phase A
   rule: the illustrated `fallback` can be opened from any safe stop **when the place itself can't be
   used** (restricted, private, unbound, or daylight-only at night). Otherwise it needs you nearby.
   `remote` keeps its authored condition. This needs Hank and Oppy to confirm before kit v1.1 fixes it.
4. **Repeatable encounters.** With `once: false`, Android re-applies `onComplete` every time, which could
   farm `currency`. The web pays currency through one-time reward IDs instead; Android should match.
5. **Rival roster.** The five league rivals are separate from the world's narrative `c.rival`. Names wait
   on the open commander and naming decisions; fixtures use neutral QA names.
6. **Premise.** Resolved: Hank confirmed the displaced-1897-detective premise. The player still sets name,
   form of address and gender, so no package field changes.
7. **Spectacles rules (sandbox).** Lowering needs a safe stop. Walking, teleporting, or marking the stop
   unsafe or moving lifts them. Lifting is always allowed. Changing lens is always allowed. Nine lens IDs
   are accepted; only `observer`, `victorian` and `cipher` have reveal rules, the others are look-only.
   Visual settings (transition, fog, grain, tint) are presentation only and never enter the save or trace.
8. **Increment 4 sandbox mechanics (sandbox.json, kit v1.1 draft).** `items[]`, `spells[]`, `creatures[]`,
   `combat` (balance), `commitment` and `league.rivals[]`. Confrontations are turn-based, deterministic
   (no randomness) and need a safe stop; retreat, running out of resolve or moving end them with no
   penalty. Banishing pays once per creature. Your own weekly commitment pays a bonus once per week and
   missing it costs nothing. Rivals accrue their weekly distance evenly over the week (distance, never
   speed); passing one sends one letter per rival per week. Combat balance changes are `DEV_TUNE`
   actions, so they replay exactly and flag the save as a developer save.
9. **Phase 2 draft fields (sandbox).** `lines[].mood` (puppet expression), `presentation.creatures[]`
   (`puppet`, `x`, `y`, `h`, optional `character`, `dialogue`, `video` green-screen clip),
   `presentation.veilTransition`, `presentation.narration`. The browser Location Creator exports
   `unquiet-mile-encounter-pack` v1: a stored ZIP with `manifest.json` (`places[]`, `encounters[]`,
   `creator[]` for re-import) and `assets/img|video/NNNN.*`. Private places are left out unless the
   exporter ticks "include private locations"; places without that never carry coordinates.
10. **Phase 2 sandbox.json additions.** `spawn` (chance per bucket, `maxQuiet`, rarity `weights`, `table[]`
   with `rarity`, `cooldownH`, `inhabitant`). `sigils[]` and `offerings[]`; creatures gain `tells[]`
   (revealed one per `observe` turn), `rite.order[]` (puzzle banishment, any strength) and `soothe`
   (nonviolent ending; recorded in `befriended`). `league.weights` (walk 35, invest 30, puzzles 25,
   supernatural 10), `league.targets`, `league.defaultGoalM`; rivals gain `title`, `approach`,
   `specialty`, `profile` (end-of-week fractions per part) and `specialtyQuips`. Walking is capped at
   the player's own weekly goal (Hank, Dec 16). The weekly tally lives in `weekTally` and ignores DEV_*
   actions. The Android port (SandboxRules.kt) does not have these yet.
