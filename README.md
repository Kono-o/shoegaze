# Shoegaze

A camera for Android that makes photos look like they came from somewhere: film, old digicams, instant cameras, and truly terrible toys. There's a full photo editor behind it. Free, open source, no account, no ads, no tracking.

![Twelve of the looks](docs/looks.jpg)

For Android 8 and up. The first version isn't out yet; when it is, it will be on the [releases page](https://github.com/Kono-o/shoegaze/releases). After that it updates itself: when a new version is out, Shoegaze asks as it opens. Until then you can [build it](#build).

![The camera, choosing a look, manual controls, editing one area, and the gallery](docs/screens.jpg)

## The camera

Made to be the only camera app on the phone. See the look live, then change it whenever you like. The untouched original is kept beside every photo.

- **Modes:** photo, portrait, night, video, slow motion, time-lapse and panorama. Night and slow motion need a phone that offers them.
- **Shapes:** 3:4, 4:5, 1:1, 2:3, 9:16, 1:2, 24:65 panoramic and full screen
- **Aiming:** tap to focus, hold to keep focus and exposure, slide for brightness, pinch or tap for zoom and lenses, swipe to change film
- **Manual:** ISO, shutter, white balance and focus, each on its own scale, with stripes over blown highlights and an outline on what's sharp
- **Photos:** burst, timer, motion photos, double exposures, RAW beside the JPEG, screen flash for selfies, the phone's own HDR if you prefer it
- **Video:** up to 4K, 24, 30 or 60 frames a second, steadying, pause, and photos while you film. The look is already on.
- **Everywhere else:** opens over the lock screen, from quick settings, from long-press shortcuts and from the power button, and takes photos for other apps that ask
- **Reads QR codes,** including looks other people share

## 99 looks

For the feed, colour film, cinema, classic cameras, digicams, terrible cameras, instant, dreamy, black and white, experiments and art. They are models, not flat overlays:

- Film looks run a negative, dye couplers, a print, and grain that lives in the film's density. Bright lights bounce back through the film base and glow red.
- Digicam looks run a small sensor: clipped highlights, noise, fringing, smear, over-sharpening, and real 8×8 JPEG blocks.
- Lens looks bend, blur, swirl and flare the light before it reaches either.

## The editor

One way to do everything: tap a setting, turn the scale. Double-tap the scale to put it back. Pinch to look closer.

- **Adjust:** light, colour, tone curves, colour mixer, channel mixer, grading wheels, detail, one-tap correction, and any `.cube` LUT, with ARRI LogC3 and Sony S-Log3 input
- **Retouch:** brushes that smooth skin, lighten, darken, whiten teeth, brighten eyes, calm shine or drain colour, plus healing
- **Areas:** change part of the photo, chosen with a gradient, a spot, a brush, a colour, a brightness or the people in it. Touch any of them up with the brush. Finding people happens on the phone.
- **Film:** grain, density, bleach bypass, printer lights, push and pull, 8 to 65 mm film sizes, halation, bloom, digicam sensors and lenses
- **Effects:** moveable focus blur, blur behind people, halftone, pixel palettes, TV, glitch, leaks, dust and frames
- **Crop:** common shapes, straighten, turn, mirror, and vertical and horizontal perspective

Every change can be undone, today or next year. Save an edit as your own look and share it as a QR code or a line of text.

**Sharing** lays a finished photo out for a feed at 4:5, 3:4, square or story size, with borders, a blurred backdrop, or up to five joined slides.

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

To add a look, read [CONTRIBUTING.md](CONTRIBUTING.md).

## Where things are

| Folder | What's in it |
| --- | --- |
| `engine/` | Shaders, the pass list, every slider, every look |
| `lab/` | The browser page and its WebGL host |
| `app/` | The Android app and its OpenGL ES host |
| `tools/` | Rendering, thumbnails, engine tests, update test and release script |

## Licence

Code and looks are [MPL-2.0](LICENSE). The Recursive font is under the SIL Open Font Licence, and the model that finds people is Google's selfie segmenter under Apache 2.0. Both licences are in `licenses/`. Look names are original; they describe a feeling and don't imply any link with a film or camera maker. Photo credits are in [docs/CREDITS.md](docs/CREDITS.md).
