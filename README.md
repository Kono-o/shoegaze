# Shoegaze

A film and digicam camera for Android, with a full photo editor behind it. Free, open source, no account, no internet permission.

![Nine of the looks](docs/looks.jpg)

## What it does

**Camera.** Pick a look like you'd pick a roll of film and see it live in the viewfinder. The untouched original is kept beside every photo, so any look can be swapped later.

**61 looks.** Colour film, cinema stock, classic cameras, digicams, instant film, dream filters, black and white, and art prints. They are models, not flat overlays:

- Film looks run a negative, dye couplers, a print, and grain that lives in the film's density. Bright lights bounce back through the film base and glow red.
- Digicam looks run a small sensor: clipped highlights, noise, fringing, smear, over-sharpening, and real 8×8 JPEG blocks.
- Lens looks bend, blur, swirl and flare the light before it reaches either.

**Editor.** Light and dynamic range, tone curves, colour mixer, channel mixer, grading wheels, `.cube` LUTs (including ARRI LogC3 and Sony S-Log3 input), gradient and spot adjustments, moveable focus blur, five kinds of grain, distortions, halftone, pixel palettes, TV, glitch, leaks, dust, frames and crop. One tap corrects exposure and colour. Every change can be undone, today or next year.

**Your own looks.** Save any edit as a look. Share it as a line of text; whoever pastes it gets the same look.

## Not here yet

RAW capture, video, brush masks, healing, and QR sharing.

## Build

You need JDK 21 and the Android SDK (platform 37.2).

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # logic and screen tests; pictures land in app/build/screens
```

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
| `tools/` | Rendering, thumbnails and engine tests |

## Licence

Code and looks are [MPL-2.0](LICENSE). Fonts are under the SIL Open Font Licence, in `licenses/`. Look names are original; they describe a feeling and don't imply any link with a film or camera maker. Photo credits are in [docs/CREDITS.md](docs/CREDITS.md).
