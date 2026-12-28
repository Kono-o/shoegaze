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
