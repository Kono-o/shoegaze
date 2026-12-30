<img src="docs/icon.png" width="76" alt="S Z camera charm" />

# Shoegaze

A camera for Android that makes photos look like they came from somewhere: film, old digicams, instant cameras, and truly terrible toys. There's a full photo editor behind it. Free, open source, no account, no ads, no tracking.

![Twelve of the looks](docs/looks.jpg)

[**Download Shoegaze for Android 8 and up**](https://github.com/Kono-o/shoegaze/releases/latest). Open the APK under Assets to install it. Shoegaze prompts you when an update is available. You can also [build it from source](#build).

![The camera, choosing a look, manual controls, editing one area, and the gallery](docs/screens.jpg)

## First launch

Compare six looks across ten [surreal scenes](docs/SAMPLES.md), from a hammerhead selfie to a rally car in pink dust. Pick a starting look and practise tap-to-focus and brightness on the same scene. The tour is optional. You can go straight to editing a photo without granting camera access.

![Welcome, choosing a first look and practising camera gestures](docs/welcome.jpg)

## The camera

Tap the **S Z** camera charm or swipe up on the mode strip to open the tools dial. Tapping the active mode also opens and closes it. Tap a tool, or glide around the dial to see what will change. Release on a tool to apply it. Slide back to the centre to cancel.

For flash, timer and framing, tap the icon or pull down from it and slide to a choice. The viewfinder previews each crop as you drag. Lift your finger to set it.

Tap **JPEG · 4096** in the viewfinder to choose a gallery format, aspect ratio and long edge. JPEG and WebP offer four quality levels. PNG uses lossless compression. The quick presets limit the long edge to 1080, 2048, 3072 or 4096 pixels.

**Full res** requests the largest still image available to CameraX for the current camera and mode. It can take longer to shoot, and QR scanning pauses. The panel shows the expected pixel dimensions of the crop. Some phones keep their highest pixel modes separate from [the resolutions available to CameraX](https://developer.android.com/reference/androidx/camera/core/resolutionselector/ResolutionSelector#PREFER_HIGHER_RESOLUTION_OVER_CAPTURE_RATE).

**Settings → Photo metadata** controls which EXIF fields Shoegaze writes to new photo exports. Choose date, camera and lens, exposure, GPS, software, look and credit. Credit uses the name in **Camera & signature**. The visible watermark is separate. Disabling EXIF does not remove file timestamps, change existing gallery copies or modify originals, RAW files or video.

Full res preserves the source pixels within your crop. Shoegaze keeps the original in the roll even when a phone lacks the graphics memory to apply a look at full size. Open **Details → Save original** for an uncropped, unedited copy with its original metadata, including any location tag. To save a smaller version with the look, open **Edit → Share** and choose a size.

Motion photos and photos requested by other apps use JPEG. Turn off Motion to return to your preferred format. In Video, the same control shows the resolution and frame rate and opens the MP4 recording options.

![Camera tools dial, frame choices and folded editor controls](docs/controls.jpg)

Tap the camera illustration beside the look name to browse. The filmstrip previews visible looks on your scene, with sample prints while loading or saving power. Swipe to try a look on the scene in front of you, or on the photo you’re editing. Hold the picture for a quick comparison, or tap to switch between before and after. Choose **Use look** to keep it, or close the browser to keep your previous settings.

Search by name, collection or description. Try “flash”, “warm” or “grain”. Star a favourite for quick access, or tap shuffle to try something unexpected.

Turn either edge of the phone up for landscape photos and video. The format panel shows the resulting dimensions and ratios, such as 4:3 and 16:9. Swipe horizontally to change looks or vertically to change exposure. Videos keep the orientation set when recording starts, including the thumbnail and snapshots taken during recording.

Tap a live reading to adjust it. On cameras with manual exposure, turn the phone sideways to see the next lower and higher ISO and shutter speeds. Tap a side value to lock it, then tap the locked centre value to return to automatic.

![Landscape camera controls with ISO and shutter speed beside the viewfinder](docs/landscape.jpg)

[Landscape tools dial](docs/landscape-dial.jpg) · [Landscape capture settings](docs/landscape-output.jpg)

- **Modes:** photo, portrait, night, video, slow motion, time-lapse and panorama. Night and slow motion need a phone that offers them.
- **Shapes:** 3:4, 4:5, 1:1, 2:3, 9:16, 1:2, 24:65 panoramic and full screen
- **Aiming:** tap to focus, hold to keep focus and exposure, slide for brightness, pinch or tap for zoom and lenses, swipe to change film
- **Manual:** ISO, shutter, white balance and focus, each on its own scale, with stripes over blown highlights and an outline on what's sharp
- **Photos:** burst, timer, motion photos, double exposures, optional RAW alongside the finished photo, screen flash for selfies, the phone's own HDR if you prefer it
- **Video:** up to 4K, 24, 30 or 60 frames a second, steadying, pause, and photos while you film. The look is already on.
- **Everywhere else:** opens over the lock screen, from quick settings, from long-press shortcuts and from the power button, and takes photos for other apps that ask
- **Reads QR codes,** including looks other people share

## Lenses and personalisation

![Simulated camera readings, lens selection, browsing by era and appearance settings](docs/lenses-and-looks.jpg)

Tap the format badge in the viewfinder to pick a camera. Auto lets Android switch lenses. Numbered choices select a camera exposed by your phone. Focal lengths are approximate 35 mm equivalents. When a lens reports focus down to 10 cm or closer, **Macro focus** locks at the nearest distance. Move the phone to bring your subject into focus, then switch the lock off to resume autofocus.

Some manufacturers reserve cameras for their own apps. Pinning a physical lens disables RAW, vendor extensions and QR scanning. If the phone rejects a stream combination, Shoegaze returns to Auto.

Open **Settings → Camera & signature** to mix four body colours, three materials and three angles. Hold the charm on the viewfinder to jump straight there. Drag the camera left or right to tilt it, tap the body to cycle finishes, or slide across the paint and material samples to try them on. Tap the die to shuffle and the curved arrow to undo. Apply saves the new design.

![Camera charm editor, capture controls and photo adjustments](docs/charm-studio.jpg)

Drag a numeric adjustment up or down to change it directly. You can still tap the reading to use its ruler. Swipe across file format, resolution or quality to move the selector, then release to confirm.

Android uses 36 bundled icons in the app drawer. On supported launchers, **Pin this design** makes a separate home screen shortcut with your initials. Run `python3 tools/charms.py` to regenerate the variants after editing the base vectors.

The optional photo credit is stored locally. It appears beside the camera on new signed exports. Disable **Shoegaze watermark** in the signature panel to omit both. Haptics, interface sounds and shutter sounds have separate controls. Interface sounds start off. Originals, DNG files, videos and pictures returned directly to another camera client stay unmarked.

## 133 looks

![Ten looks on the generated sample artwork](docs/new-looks.jpg)

Tap **Looks** above the filmstrip to switch between categories and nine eras. Search also matches decades. Try Glass Negative, Riviera 64, Rental Tape or Mini DV 02. For print textures, open **Effects → Filters → Screen** and adjust the ink and scale.

In the editor, open **Looks → ⋯**. Choose **Start from scratch** to keep the crop and masks while clearing the grade. **Remix & save** makes a named copy. **Update my look** changes that copy for future photos. Use **Import preset** or **Export preset** for [portable JSON files](docs/PRESETS.md).

For the feed, colour film, cinema, classic cameras, digicams, terrible cameras, instant, dreamy, black and white, experiments and art. They are models, not flat overlays:

- Film looks run a negative, dye couplers, a print, and grain that lives in the film's density. Bright lights bounce back through the film base and glow red.
- Digicam looks run a small sensor: clipped highlights, noise, fringing, smear, over-sharpening, and real 8×8 JPEG blocks.
- Lens looks bend, blur, swirl and flare the light before it reaches either.

## Mix and reuse looks

Preset packs require Shoegaze 0.0.2 or newer. The 0.0.1 release reads individual v1 presets.

![Mixing two looks, pasting grain and glow, and choosing looks to import](docs/mix.jpg)

- **Mix** — In the editor’s Looks panel, tap the crossed arrows. Pick a second look and drag the ruler. Try Grain on its own, or tap Customize for several adjustments. Compare shows your edits before the mix. Apply adds one undo step.
- **Shoot with a remix** — Choose **Looks → ⋯ → Remix & save**, then tap **Use in camera**. Your edit stays open.
- **Match a shoot** — Hold a photo in the roll and choose **Copy edits**. Pick the other photos and tap **Paste**. Apply the full look, a shortcut like **Grain & glow**, or any selection of the 15 groups. The Undo prompt restores the previous recipes for photos you haven't changed again.
- **Move a collection** — Use **Settings → My looks** to export or import selected presets. Try the [After Hours pack](presets/After-Hours.shoegaze.json). Its eight recipes use the same engine as the built-in looks.

![After Hours look previews](docs/after-hours.jpg)

## The editor

Tap the active section or drag down from either edge of the editing panel to fold the controls away. Tap the same section or swipe up to resume where you left off.

One way to do everything: tap a setting, turn the scale. Double-tap the scale to put it back. Pinch to look closer.

- **Adjust:** light, colour, tone curves, colour mixer, channel mixer, grading wheels, detail, one-tap correction, and any `.cube` LUT, with ARRI LogC3 and Sony S-Log3 input
- **Retouch:** brushes that smooth skin, lighten, darken, whiten teeth, brighten eyes, calm shine or drain colour, plus healing
- **Areas:** change part of the photo, chosen with a gradient, a spot, a brush, a colour, a brightness or the people in it. Touch any of them up with the brush. Finding people happens on the phone.
- **Film:** grain, density, bleach bypass, printer lights, push and pull, 8 to 65 mm film sizes, halation, bloom, digicam sensors and lenses
- **Effects:** moveable focus blur, blur behind people, halftone, pixel palettes, TV, glitch, leaks, dust and frames
- **Crop:** common shapes, straighten, turn, mirror, and vertical and horizontal perspective

Every change can be undone, today or next year. Save an edit as your own look and share it as a QR code or a line of text.

**Sharing** lays a finished photo out for a feed at 4:5, 3:4, square or story size, with borders, a blurred backdrop, or up to five joined slides. Each backdrop shows your picture. Tap the format at the top of Share to change the export for this copy. Choose **As it is** for a custom long edge. Feed layouts use their own slide dimensions.

![Photo output, video settings, and sharing with a backdrop](docs/output.jpg)

## Privacy

Photos never leave the phone unless you share them. Shoegaze uses the internet for one thing: asking GitHub whether there's a newer version, and downloading it if you say yes. You can turn that off in Settings. Location is off unless you switch it on.

## Not here yet

Looks on videos you already have, and editing RAW files inside Shoegaze.

## Build

You need JDK 21 and the Android SDK (platform 37.2).

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # logic and screen tests; pictures land in app/build/screens
```

Tests that need a real Android run in CI on emulators. To run them yourself, connect a phone and use `./gradlew connectedDebugAndroidTest`.

The build is set to use one small JVM. If you have memory to spare, raise the limits in `gradle.properties`.

## The look lab

The engine is a list of GLSL passes plus JSON in `engine/`. The app and a web page both run the same files, so looks can be made in a browser with no Android tools:

```sh
npm install
npm run lab                      # prints the address to open
npm test                         # needs Google Chrome
```

Use **Import preset** and **Export preset** to move a Shoegaze JSON file between the browser and phone. The lab’s **Copy look** also produces JSON you can paste into the app.

To add a look, read [CONTRIBUTING.md](CONTRIBUTING.md).

## Where things are

| Folder | What's in it |
| --- | --- |
| `engine/` | Shaders, the pass list, every slider, every look |
| `lab/` | The browser page and its WebGL host |
| `app/` | The Android app and its OpenGL ES host |
| `tools/` | Rendering, thumbnails, engine tests, update test and release script |

## Licence

Code and looks are [MPL-2.0](LICENSE). Space Grotesk and Instrument Serif are under the SIL Open Font Licence, and the model that finds people is Google's selfie segmenter under Apache 2.0. The licences are in `licenses/`. Look names are original; they describe a feeling and don't imply any link with a film or camera maker. Photo credits are in [docs/CREDITS.md](docs/CREDITS.md).
