# Making a look

1. Run `npm run lab` and open a photo of your own. Try a face, a bright sky and a night street before you trust a look.
2. Start from the nearest look, move the sliders, then press **Copy look**.
3. Paste the line into `engine/looks.json`. Give it an `id`, a `name`, a one-line `blurb` and two box colours: `[background, ink]`.
4. Run these:

   ```sh
   node tools/fixtures.js   # expected values for the Android tests
   node tools/thumbs.js     # picker thumbnails
   npm test
   ```

5. Open a pull request with a before and after.

Things that make a look worth having:

- **An original name.** No film or camera trademarks.
- **Skin that still looks like skin**, unless ruining it is the point.
- **A reason.** Say what it copies or what it's for.

# Changing the engine

`engine/params.json` lists every slider. A parameter with a `group` appears in the editor and the lab by itself. In a shader it arrives as `u_<id>`.

`engine/pipeline.json` lists the passes. `when` skips a pass unless all the named values are on, `whenAny` unless at least one is. A skipped pass hands on its first input.

`lab/engine.js` and `GlEngine.kt` are the same small interpreter written twice. Change one and you must change the other. `resolve.js` and `Recipe.kt` are paired in the same way, and `engine/fixtures` checks that pair.

Don't copy code from projects under licences that don't fit MPL-2.0, such as the GPL.

# Releasing

`tools/release.sh 0.0.2 notes.md` builds, checks and publishes a version. It needs the signing key, which only the maintainer has. Android refuses an update signed with a different key, so losing it means everyone has to reinstall.

The app offers whatever GitHub calls the latest release. The APK's SHA-256 digest from GitHub has to match before it's installed.
