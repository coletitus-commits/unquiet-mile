# The Unquiet Mile

Android walking-adventure game set in a Victorian counterpart of Sebastopol, California.
Target device: Pixel 7 Pro (Android 13+). Native Kotlin, Jetpack Compose, CameraX, Room.

## Milestone 1: Location Creator (this build)

A field tool for surveying real places that may later become scenes in a mystery.

- **Register location here**: averages GPS for a sharper point, records compass heading and
  camera tilt, then opens the camera. Each photo stores its own GPS fix, heading, tilt and roll
  (heading is also written into the photo's EXIF).
- Multiple photos per place, gallery imports, and optional "Victorian artwork" images.
- Tap a photo to mark features (window, doorway, rooftop…) for future AR placement.
- Real and fictional names, category, tags, observations, clue placement, safe viewing area,
  safety notes, arrival radius, revisit log, voice notes.
- **Private** flag (automatic for "Home / headquarters"); private places are excluded from exports by default.
- Map of all places with their arrival radius (OpenStreetMap, no API key).
- **Export** a ZIP with `manifest.json`, `locations.geojson`, `locations.csv`, a README for
  ChatGPT, and per-location folders of photos and voice notes. **Import** the same ZIP (backup or
  restore) or an edited `manifest.json`.

## Building

Command line (Linux, JDK 17+): run `scripts/setup-android-sdk.sh` once (installs the SDK into
`~/android-sdk` and writes `local.properties`), then `./gradlew :app:testDebugUnitTest :app:assembleDebug`.
The APK lands in `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also builds it on every
push when Actions is available (artifact `UnquietMile-debug-apk`). Or open this folder in Android Studio
and press Run.

The debug signing key is checked in (`app/debug.keystore`) on purpose so every build installs
over the previous one without wiping saved locations. It is not a secret and must never be used
for a Play Store release.

## Layout

```
app/src/main/java/com/unquietmile/app/
  data/      Room entities, DAO, repository
  sensors/   GPS (fused provider + averaging) and compass/orientation
  media/     image helpers, voice recorder
  export/    ZIP export/import and the manifest format
  ui/        Compose screens
```

## Spoiler protection

No mystery content lives in this repository. Story packages will be imported separately so the
player never has to read them. The Location Creator stores only places, never story.
