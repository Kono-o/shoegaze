# Shoegaze

A camera for Android that makes photos look like they came from somewhere: film, old digicams, instant cameras, and truly terrible toys. There's a full photo editor behind it. Free, open source, no account, no ads, no tracking.

![Twelve of the looks](docs/looks.jpg)

**[Download the latest version](https://github.com/Kono-o/shoegaze/releases/latest)** for Android 8 and up. After that it updates itself: when a new version is out, Shoegaze asks as it opens.

![The camera, its tools, colour grading, and laying out a post](docs/screens.jpg)

## The camera

See the look live, then change it whenever you like. The untouched original is kept beside every photo.

- Photos and video, with the look already on
- Lens and zoom steps, tap to focus, hold to keep focus and exposure, slide for brightness, swipe to change film
- Manual ISO, shutter, white balance and focus on phones that allow it
- RAW (DNG) beside the JPEG, and the phone's own night mode, where the phone offers them
- Double exposures with the first frame ghosted over the second
- Burst, timer, grids, level, histogram, light, screen flash for selfies, volume-key shutter
- Reads QR codes, including looks other people share

## 99 looks

For the feed, colour film, cinema, classic cameras, digicams, terrible cameras, instant, dreamy, black and white, experiments and art. They are models, not flat overlays:

- Film looks run a negative, dye couplers, a print, and grain that lives in the film's density. Bright lights bounce back through the film base and glow red.
- Digicam looks run a small sensor: clipped highlights, noise, fringing, smear, over-sharpening, and real 8×8 JPEG blocks.
- Lens looks bend, blur, swirl and flare the light before it reaches either.

## The editor

- **Light and colour:** dynamic range, tone curves, colour mixer, channel mixer, grading wheels, one-tap correction
- **Darkroom:** highlight compression, colour density, richness, bleach bypass, printer lights, push and pull, 8 to 65 mm film sizes, chemical stains
- **LUTs:** any `.cube`, with ARRI LogC3 and Sony S-Log3 input
- **Retouching:** healing, plus gradient, spot and brush masks
- **Everything else:** moveable focus blur, mist filters, skin softening, grain, distortions, halftone, pixel palettes, TV, glitch, leaks, dust, frames and crop

Every change can be undone, today or next year. Save an edit as your own look and share it as a QR code or a line of text.

**Post** lays a finished photo out for a feed at 4:5, 3:4, square or story size, with borders, a blurred backdrop, or up to five joined slides.

## Privacy

Photos never leave the phone unless you share them. Shoegaze uses the internet for one thing: asking GitHub whether there's a newer version, and downloading it if you say yes. You can turn that off in Settings. Location is off unless you switch it on.

## Not here yet

Looks on videos you already have, live photos, and editing RAW files inside Shoegaze.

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

Code and looks are [MPL-2.0](LICENSE). Fonts are under the SIL Open Font Licence, in `licenses/`. Look names are original; they describe a feeling and don't imply any link with a film or camera maker. Photo credits are in [docs/CREDITS.md](docs/CREDITS.md).
