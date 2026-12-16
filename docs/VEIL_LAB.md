# Veil Lab: the Veil as a second reality

Placeholder content only. The browser sandbox (`#veillab`) is a simulation; nothing here is verified on Android yet.

## What's built (browser, Dec 16)

- **Two experiments** in `contract/fixtures/sandbox/sandbox.json` → `veilLab.scenes`:
  - `vs.001` Lantern test (the 9-step darkness demo): dark Veil, a drone sound, a lantern you drag (or tilt) to light things, scratches that only read under the Cipher lens, eyes that flee the light, a moth that's drawn to it (weakness shown by the Aetheric lens), a door the resonance fork opens to reveal a box, a whisper only the receiver hears.
  - `vs.002` Paired realities: bench ↔ reader, wall ↔ doorway, statue ↔ talking statue, tree ↔ sleeping giant, footpath ↔ spectral footprints, puddle ↔ impossible reflection, plus one find per lens.
- **Six lenses**, each with a job: Penumbral (the Veil itself), Spectral (spirits), Cipher (writing), Residual (echoes), Aetheric (energy and weaknesses), Chronoscopic (another period).
- **Instruments in the scene**: storm lantern, aetheric compass, resonance fork, protective watch, occult magnifier, phonographic receiver, aetheric disruptor. Each has a sound and an animation.
- **Rules** in `web/src/engine/veillab.ts`, deterministic and covered by `web/test/veillab.test.ts`. Text commands: `vl enter|leave|veil|lens|lantern|aim|inspect|use`.

## Object format (draft for kit v1.1)

`id` (vo.NNN), `name`, `x`/`y` (0..1000 across and down the photo), `size`, `waking` and `veil` forms (`{kind, text, small}`; null = not in that reality; `kind: "none"` = present but invisible),
`lens` (only that lens sees it), `lensText`/`lensKind` (what a lens shows instead), `glow` (seen in the dark), `inDark: "visible"`, `light: "approach"|"retreat"`,
`needs` (instrument that activates it), `useText`, `hidden` + `revealedBy` (appears after another object is activated), `audio` (receiver only), `creature`.

## Three levels of transformation

| Level | What | Browser now | Android plan |
|---|---|---|---|
| 1 Universal | Camera tint, fog, particles, lantern light, placed entities | Simulated over a photo | CameraX feed + Compose overlay; lantern aimed by the rotation-vector sensor. Realistic. |
| 2 Authored locations | Real photo paired with a painted Veil version, interactive layers | Simulated (placeholder art) | Same layers drawn over the live feed when the view matches the reference photo (compass + GPS + optional image matching). Realistic. |
| 3 Advanced AR | Anchored creatures and objects | Not possible in the browser | ARCore plane/depth anchors on supported phones (Pixel 7 Pro is supported). Feasible for a few objects; no full street reconstruction. |

## Known limits

- The browser lantern is a mask over a photo; on a phone it would be a mask over the camera feed. Real lighting of real surfaces is not attempted.
- Phone tilt in the browser needs a secure page and permission on iOS; Android Chrome allows it.
- Safety: the Veil Lab only opens when stopped somewhere safe, and walking closes it.
