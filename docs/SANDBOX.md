# Mechanics Sandbox (Android, 0.4.0)

Workshop › Mechanics Sandbox. Every mechanic on its own, with no story or mystery content.
It runs a separate copy of the story engine (files/sandbox) with the shared test pack from
`contract/fixtures/sandbox` (bundled in `app/src/main/assets/sandbox`), so it never touches the real case.

Rules are a Kotlin port of `web/src/engine/mechanics.ts` and `exploration.ts` (`sandbox/SandboxRules.kt`,
unit-tested; exploration picks and rival quips match the browser engine byte for byte).

| Mechanic | On the phone |
|---|---|
| Free exploration | Real walking. 250 m buckets, one waiting anomaly at most, 24 h rest per encounter |
| Spectacles, lenses | Real live camera with a colour lens, five transitions, goggles frame |
| Hidden symbols | Pinned by compass, shown only by the Cipher lens in the Veil (simulated AR) |
| Environmental transformations | Prepared photo pairs (photo-based) |
| Creatures, combat | Drawn over the live camera, pinned by compass (simulated AR). ARCore placement is next |
| Conversations, objects, puzzles | The shared test pack through the normal story screens |
| Equipment, shop, sovereigns | Real distance, 100 sovereigns a mile, fictional money only |
| Commitment, rival league | Real distance; rivals are fictional and accrue evenly through the week |
| Antique map | Real OpenStreetMap tiles with an aged filter |
| Location Creator | Each test place can sit on one of your surveyed locations |
| Developer controls | Grant gear, simulate distance (kept apart), spawn anomalies and creatures, pretend to arrive, combat balance, reset any one experiment |

Safety: the Spectacles, compass, shop and confrontations need "I've stopped somewhere safe".
Walking 25 m on lifts the Spectacles and ends any confrontation with no penalty.
