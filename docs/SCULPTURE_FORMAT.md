# Living sculpture files (`unquiet-mile-sculpture` v1)

A living sculpture makes a real sculpture "wake up" in the app: each figure sways, turns its head, opens its
jaw while speaking and has glowing eyes, and the figures talk among themselves. This file describes who the
figures are and what they say. The app speaks the lines but never shows their text (unless `placeholder` is true).

## How it connects to the real sculpture

1. In the Location Creator, register the best sidewalk viewing spot and photograph the sculpture straight on.
2. Open that photo, tap the centre of each face and label the marker **Head**. Heads are matched to `figures`
   in order, top to bottom.
3. Optional: attach a Victorian version of the same photo (same framing) and mark its heads too; the app animates
   that one instead.
4. Import this file in Workshop > AR Laboratory > Living sculpture > Import…, either as plain `sculpture.json` or a
   ZIP containing `sculpture.json` plus recorded audio.

## The file

```json
{
  "format": "unquiet-mile-sculpture",
  "formatVersion": 1,
  "id": "sculpture.001",
  "name": "Neutral display name (no spoilers)",
  "placeholder": false,
  "geofence": { "latitude": 38.4034763, "longitude": -122.8296021, "radiusM": 35 },
  "figures": [
    {
      "id": "f1",
      "name": "Short name",
      "personality": "One or two sentences, for the writer's reference.",
      "voice": { "pitch": 0.8, "rate": 0.9, "pan": -0.3 },
      "eyeColor": "#FF6A2A",
      "swayDeg": 2.0,
      "headTurn": 0.1,
      "glanceAtPlayer": 0.15,
      "eyes": [[-0.45, -0.2], [0.45, -0.2]],
      "jawLine": 0.35
    }
  ],
  "lines": [
    { "speaker": "f1", "text": "What the figure says.", "audio": "audio/0001.mp3", "lookAt": "f2" }
  ],
  "pauseSec": { "min": 1.5, "max": 5.0 },
  "loopPauseSec": 12
}
```

| Field | Meaning |
|---|---|
| `geofence` | The sculpture wakes by itself when the player is inside this circle and lined up with the reference photo. |
| `figures` | Top to bottom. `voice.pitch`/`rate` shape the phone's fallback voice (1 = normal). `pan` nudges the voice left (-1) or right (+1). |
| `swayDeg` | How far the figure sways (keep 0.5–3). `headTurn`: head turn as a fraction of its width (0.05–0.2). |
| `glanceAtPlayer` | Chance (0–1) of glancing at the player between lines. Figures mostly ignore the player. |
| `eyes`, `jawLine` | Eye positions and jaw hinge relative to the head centre, in head radii. The defaults suit round faces. |
| `lines` | Played in order, then repeated after `loopPauseSec`. `lookAt`: another figure's id, `"player"`, or `null`. Listeners usually turn toward the speaker. |
| `audio` | Optional recorded line (MP3/M4A/OGG/WAV) inside the ZIP; without it the phone's voice reads `text`. |

Keep lines short (under about 12 seconds each). Use neutral, numbered file names (`audio/0001.mp3`) so nothing is
spoiled by a file list.
