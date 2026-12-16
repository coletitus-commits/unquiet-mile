# The Field: live AR camera (0.5.0)

The app now opens straight into the **Field**: the phone's live camera, run by ARCore, as the main
game screen. Home (the old tabs), the map and the journal are one tap away in the top bar.

Placeholder content only. Nothing here is case material.

## Try it (acceptance walk-through)

1. Stand somewhere safe and open Unquiet Mile. Sweep the phone slowly over the ground until the top
   bar stops saying "Sweep the phone…".
2. Tap **Spectacles**. They drop into view and the picture turns into the Veil (colder, darker, fog,
   a slow ripple). The first time, five test things appear around you: a spectre ahead, a doorway
   to the left, a gargoyle to the right, and two hidden ones.
3. Tap the **spectre** to examine it or speak to it (test dialogue).
4. Tap **Lantern**. The Veil goes dark except the beam. Point the phone (or drag the beam) around:
   a floating artifact and a burned symbol only show up where the light falls. Once found they stay
   faintly visible. The spectre shrinks away from the light; the gargoyle's eyes ignite.
5. Walk a few steps: the Veil lifts by itself and any conversation closes.

## Controls

| Control | What it does |
|---|---|
| Spectacles | Ordinary reality ↔ the Veil. Only goes on while you're standing still. |
| Lantern | Darkens the Veil, lights a beam, reveals concealed things, scares or attracts creatures. Flicker, hiss and crackle. Drag to move the beam. Real-world edges stay faintly traced in the dark so hazards stay visible. |
| Kit | Choose what's in hand: occult magnifier, resonance fork, protective watch, aetheric disruptor. Tap a thing, then "Use". |
| Dev | Spawn the five-object test set, spawn any single thing where you're pointing, trigger effects (fog, tremor, cold breath, whispers, deepening dark, guttering lantern), beam size, tracking readout, clear. |
| Tap a thing | Examine, Speak, Collect, Read it, Activate, Use tool, depending on what it is. |

Things to try: the fork on the doorway (it opens and releases an artifact), the fork on the gargoyle
(then speak to it), activate the symbol (fog and a will-o'-wisp), the watch on anything (stilled for
8 s), the disruptor on the spectre (scatters, re-forms after 6 s), a lantern moth (follows the beam),
watching eyes (flee the light).

## How it's built

- `field/FieldModel.kt`, `field/FieldWorld.kt`: all rules in plain Kotlin (no Android, ARCore or
  OpenGL): things and their behaviour, the Veil and lantern, actions and outcomes, the walking check
  (`MotionGuard`: sideways speed over 2 s from the tracked camera position, with hysteresis), test
  placement. Unit tested in `FieldWorldTest`. This is the part to reuse for an iPhone or
  cross-platform port; only the layers below would be rewritten.
- `field/ar/`: ARCore session and anchors (`FieldController`), the OpenGL ES 2.0 renderer
  (`FieldRenderer`), shaders (`Shaders`: Veil and lantern on the camera image, presence/dissolve for
  things, the doorway's portal, the artifact's crystal), code-drawn placeholder art (`Sprites`) and
  synthesised sound (`FieldAudio`).
- `field/ui/FieldScreen.kt`: the Compose HUD, spectacles animation, instruments and panels.

Each thing sits on an ARCore anchor (on a found ground surface when there is one, otherwise a
floor estimated 1.45 m below the phone), so it stays put as you move or turn. Creatures are flat
pictures that turn to face you; the doorway keeps its facing; the symbol lies on the ground; the
artifact is a small 3D crystal.

## Known limits

- Not yet tested on a phone (no device in the build environment). Pixel 7 Pro supports ARCore.
- Anchors last for one session. Leaving the app for long, or tracking failing, can drop them; spawn
  again from Dev.
- No occlusion: virtual things draw over real ones in front of them. ARCore Depth could fix this later.
- Placeholder art and sound are drawn in code. Real art, models and recorded audio replace them later
  without changing the rules.
- Collected artifacts are kept between runs (Journal › Satchel); placed things are not.
