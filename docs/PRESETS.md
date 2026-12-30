# Shoegaze preset format v1

Files, clipboard text and QR use the same UTF-8 JSON object. The compact form is `SHOEGAZE1.` followed by unpadded Base64URL of the raw DEFLATE bytes. Import accepts either representation. For compatibility, a missing version means v1.

```json
{
  "v": 1,
  "id": "shared",
  "name": "Pulp",
  "cat": "mine",
  "era": "1970s",
  "box": ["#B24731", "#FFFFFF"],
  "blurb": "Soft grain with a printed texture.",
  "mix": 0.8,
  "params": {"grain": 0.25, "screen_type": 1, "screen_mix": 0.4}
}
```

The two box colours describe the swatch and its text. Mix is the saved strength from 0 to 1. Era is a browsing tag for the visual inspiration. See [the catalogue](../engine/looks.json) for examples and [the parameter registry](../engine/params.json) for ranges, defaults and choice indices. Curves use four channels of ordered control points in `params.curve`.

Import creates a fresh local ID, ignores unknown parameters and photo-specific settings, and clamps known values. External LUTs stay on the originating device. Use files for large presets. A compact code can decompress to at most 64 KiB, and a QR symbol may hold less.

## Collections

An `.shoegaze.json` pack wraps one to 256 ordinary v1 objects in a JSON object with `v` set to 1, `kind` set to `shoegaze.looks` and a `looks` array. See [After Hours](../presets/After-Hours.shoegaze.json) for a complete example. Files are limited to 4 MiB per pack and 128 KiB per entry. Android assigns a fresh ID to each imported look. Repeated imports create independent copies. External LUT files, gallery images, personal photo data and star selections stay local.

The browser lab opens a pack through **Import preset** and adds each entry to the swatch strip. **Export imported looks** saves the imported collection. Use **Export preset** to save slider changes on the current look.

## How mixing works

The mixer interpolates adjustment values after resolving each look's mood controls. Switches and discrete options change at the midpoint. Curves use the combined control points of both curves, with up to 16 points per channel. The mixer's 13 groups leave overall strength and the local LUT alone. Batch paste also lets you choose strength and LUT. The resulting grade saves as an ordinary preset, with no dependency on either source look.
