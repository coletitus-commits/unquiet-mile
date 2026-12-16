# Location Creator: install guide and answers

## Installing the APK on your Pixel 7 Pro

1. On the phone, open this Claude thread and tap the attached file
   `UnquietMile-LocationCreator-….apk` to download it.
   (Or download it on your laptop and copy it over with a USB cable into the phone's Download folder.)
2. Open the **Files** app (or the download notification) and tap the APK.
3. Android will say it's blocked for security. Tap **Settings**, turn on
   **Allow from this source** for the app you downloaded with (Chrome, Files or Claude), then go back.
4. Tap **Install**. If Google Play Protect warns that it's an unknown app, tap
   **More details > Install anyway**. That's normal for any app that isn't from the Play Store.
5. Open **Unquiet Mile**. Allow **Precise** location ("While using the app") and the camera.

**Updating later:** install the new APK the same way. It installs over the old one and keeps your locations.
**Never uninstall** the app unless you've exported a full backup first (Export > turn off "Shrink photos"
and turn on "Include private locations" > Create ZIP > Save to phone). Uninstalling erases its data.

## Using it

- **Register location here** (bottom button): the app starts averaging GPS. Stand still until the badge at the
  top turns green (about ±6 m or better), then press the brass shutter. The first photo creates the location.
  Take more photos from different angles; each one records its own position and compass direction.
  "Pin only" saves the spot without a photo.
- **Done** opens the details page: names, category, tags, private switch, notes, arrival radius, voice notes.
  Everything saves automatically.
- Tap a photo to caption it, or tap on the picture itself to mark a window, doorway, rooftop and so on.
- The **map** icon (top right) shows every place with its arrival circle. Tap a pin once for its name, again to open it.
- The **archive** icon is Export/Import. "Create ZIP" then "Share…" sends it to ChatGPT, Drive or Gmail.
- Choosing the category "Home / headquarters" automatically marks a place private. Private places are left out
  of exports unless you switch them on.
- If the compass readout says it needs calibrating, wave the phone in a figure 8 for a few seconds.

## The Workshop (new in 0.3.0)

The fourth tab at the bottom. Nothing in it touches the story; everything is placeholder.

- **Cartographer's Lens**: pick a look (Gothic Noir, Victorian Sepia, Cold Desaturated, Warm Gaslight, Fog Bound,
  Unmodified). The sliders icon (top right) adjusts colour, sepia, cold/warm, contrast, darkness, fog, grain,
  vignette and gaslight flicker; "Save as preset" keeps your mix. **Hold** the round button to see the plain camera.
  The brass button saves a picture to Pictures/Unquiet Mile.
- **AR Laboratory**: choose a place (nearest first) and an experiment. The effect is pinned to the direction you
  photographed the place, or to a marker you drew on a photo (Rooftop for the gargoyle, Doorway for the doorway).
  With no place, point the camera and tap "Pin here". Tap **Record result** to log Works / Shaky / Fails; results
  show on the place's page and go into location exports.
- **Victorian artwork**: attach transformed images to a place (place page > Victorian artwork; caption each one with
  its state, like "Night"). Then drag to wipe between now and then, crossfade, show hotspots, add fog and gaslight,
  or tap **See it live** to fade it over the camera. **Retake lined up** shows the original photo as a ghost with
  "turn left / tilt up / move 10 ft NE" advice so new photos match.
- **Audio bench**: import MP3/M4A files (for example from ElevenLabs), then choose how each plays: by hand,
  every so many metres walked, on arriving at a place, or when an AR experiment happens. Walk triggers run during
  an expedition, with the screen locked, through Bluetooth headphones. The expedition notification has a
  **Replay narration** button.
- **Backup and restore**: one ZIP with everything (private places, full-size photos, walks, audio, presets).
  Save it to Drive now and then. Restore replaces what's on the phone, after keeping a safety copy.

## Answers to the Location Creator questions (section 5)

1. **How quickly could you create a standalone Location Creator APK?** The app itself is done (first version,
   December 14). The only wait is the build server; once that's sorted the APK takes about 10 minutes.
2. **Can it automatically record GPS coordinates and camera orientation when I take a photograph?** Yes. Every
   photo stores latitude/longitude, GPS accuracy, the compass direction the camera faced (corrected to true north),
   camera tilt and phone roll. The direction is also written into the photo file itself.
3. **Can we register multiple photographs from different angles at the same location?** Yes, as many as you like,
   each with its own position and direction. You can also add images from your gallery, and mark one as
   "Victorian artwork" for transformed versions.
4. **Can we export everything in a format ChatGPT can easily interpret?** Yes. The ZIP has a `README.md` written for
   ChatGPT, a `manifest.json` with every field explained, a `locations.csv` spreadsheet, a `locations.geojson` map
   file, and one folder per place with its photos and voice notes. Photos are shrunk to 2048 px by default so the
   upload stays small. ChatGPT can hand back an edited `manifest.json` (for example with fictional names filled in)
   and the app can import it.
5. **Could we record short video clips?** Not in this first version. It's a reasonable next addition (CameraX
   supports it); the main cost is export size, since a 10-second clip is about 20 MB. Voice notes are included now.
6. **Can I mark a feature within a photograph for future AR placement?** Yes. Tap anywhere on a photo to drop a
   labelled marker (Window, Doorway, Rooftop, Bench, Sign…, or your own words). Markers are saved as positions
   from 0 to 1 across the image, so they survive resizing, and they're included in the export.

## Notes for later milestones

- GPS on a phone is usually good to 3–10 m outdoors and worse near tall buildings or trees. The app averages
  several readings, which helps a little; 20–40 m arrival radii are a safe default.
- Map tiles come from OpenStreetMap (free, no account). They need a data connection the first time an area is viewed.
- The code is laid out so the fitness tracker, Lens camera and story packages can be added as separate parts later.
