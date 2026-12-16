# Presence and lantern files (`unquiet-mile-presence` v1)

At a chosen spot the screen sinks into near-darkness, whispers drift around the player, and they raise a lantern
(a pool of light they aim by moving the phone) to find a hidden clue. One small JSON file tunes each encounter.
Import it in Workshop > AR Laboratory > Presence and lantern > Import… (plain `presence.json`, or a ZIP with
`presence.json` plus audio files).

```json
{
  "format": "unquiet-mile-presence",
  "formatVersion": 1,
  "id": "presence.001",
  "name": "Neutral display name",
  "placeholder": false,
  "darkness": 0.96,
  "fadeInSec": 4,
  "lanternRadius": 0.28,
  "lanternFlicker": 0.35,
  "clue": { "headingOffsetDeg": 35, "elevationOffsetDeg": -10, "icon": "envelope", "holdSec": 1.0 },
  "whisperAudio": "audio/0001.ogg",
  "whisperVolume": 0.6,
  "foundAudio": "audio/0002.ogg",
  "foundText": "Shown after the clue is found (hidden unless placeholder is true)."
}
```

| Field | Meaning |
|---|---|
| `darkness` | 0–1, how black the screen goes outside the lantern light (0.96 = nearly black). |
| `fadeInSec` | How long the darkness takes to fall. |
| `lanternRadius` | Size of the light, as a fraction of screen width (0.15 small, 0.4 generous). |
| `lanternFlicker` | 0–1 flame flicker of the light's edge and brightness. |
| `clue.headingOffsetDeg` / `elevationOffsetDeg` | Where the clue hides, relative to the place's photographed direction (or the marker/pin chosen in the Lab). Positive = right / up. |
| `clue.icon` | Placeholder look until 3D models exist: `envelope`, `key`, `watch`, `page`, `vial`. |
| `clue.holdSec` | How long the light must rest on the clue before it can be tapped. |
| `whisperAudio` | Looping bed, panned toward the clue and louder as the light nears it. Without it the app makes soft synthetic whispers. |
| `foundAudio`, `foundText` | Played/shown when the clue is collected. |
