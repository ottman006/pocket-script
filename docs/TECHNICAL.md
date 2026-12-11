# Pocket Script: technical notes

For developers and script authors. The plain-language overview is in the main README.

Android app that turns Google Apps Script web app links (`/exec`) into a full-screen phone app.
Package `com.ott.pocketscript`, versionCode 6, minSdk 23 (Android 6), targetSdk 36 (Android 16).
No Google Play Services, Firebase, ML Kit or AndroidX: plain Android framework plus open-source ZXing.

## Layout
- `AndroidManifest.xml`: launcher trampoline, menu, scanner, script screen, capture provider;
  INTERNET + CAMERA permissions; share (SEND text/plain) intent; IMAGE_CAPTURE package query.
- `src/com/ott/pocketscript/`
  - `MainActivity.java`: the launcher icon only. Invisible (Theme.NoDisplay, own task, no history,
    excluded from recents). On every icon tap it looks at the app's task: none -> menu + starred script;
    menu on top -> bring forward + open starred script; script/scanner on top -> just bring forward.
  - `HomeActivity.java`: script list (menu), first-run screen, paste dialog, naming, long-press menu
    (Open on launch / Show QR code / Rename / Copy link / Remove), share intake. Never auto-opens,
    so Back from a script always lands here.
  - `ScanActivity.java`: QR scanner (android.hardware.Camera + ZXing), alternates Hybrid/GlobalHistogram
    binarizers, center-crop preview. Two uses: adding a script (accepts only /exec links, "Paste a link
    instead"), and page scans (`mode` extra = "qr": returns any QR text, "Type it instead").
  - `WebActivity.java`: full-screen WebView for one script; deliberate pull-to-reload (starts in a band
    40–120 dp below the status bar, must drag past half the screen); error screen; outside links open in
    the browser; Android 13+ back callback; getUserMedia camera passthrough for script hosts;
    file inputs (see below); the `window.PocketScript` bridge (see below).
  - `CaptureProvider.java`: minimal non-exported ContentProvider (stand-in for AndroidX FileProvider)
    serving `cache/capture/photo-<time>.jpg` to the camera app (write) and the WebView (upload).
  - `TagReader.java`: tag digit reader (port of tagread.js) + NV21 frame -> upright RGB.
  - `Scripts.java`: saved scripts (SharedPreferences JSON), startup script, `/exec` link validation.
  - `EdgeToEdge.java`: edge-to-edge on all versions; navy behind status bar, pads for bars, cutouts, keyboard.
- `res/`: strings, themes/colors, launcher icons, `raw/tagnet.bin` (tag reader weights). `make_icon.py` redraws the icons (Pillow).
- `third_party/tagreader/`: original tagread.js, model.json and the Python training scripts (reference).
- `tools/make_tagnet.py`: model.json -> res/raw/tagnet.bin.
- `third_party/zxing/`: ZXing 3.3.3 core, QR-code subset only (Apache 2.0, see LICENSE/NOTICE).
- `build-release.sh`: builds the signed .apk and .aab without Gradle (aapt2, javac, d8, bundletool).

## Releases
Signed APKs are on the [Releases](https://github.com/ottman006/pocket-script/releases) page. The matching
`PocketScript-<version>.aab` (for Google Play) is not attached to releases; download it from the release build's
run on the Actions page (kept 30 days; re-run the tag's build to get it again).

GitHub Actions (`.github/workflows/build.yml`):
- Every push and pull request: test build, signed with a throwaway key (proves it compiles; not for installing
  over a real copy). The APK is attached to the run as an artifact.
- Pushing a tag `vX.Y.Z` that matches `versionName` in AndroidManifest.xml: release build signed with the real
  key from the repo secrets `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD`; the APK is published on the GitHub Release.

To release: bump `versionCode` and `versionName` in AndroidManifest.xml and commit. Then either publish a
release on github.com (Releases -> Draft a new release -> new tag `v1.0.2` on `main` -> Publish), or push a tag
(`git tag v1.0.2 && git push origin v1.0.2`). The build attaches the signed APK and AAB a few minutes later.

## Building locally
See the variables at the top of `build-release.sh`. Sign with the same `pocketscript-release.jks` key
(alias `pocketscript`) every time, or installed copies can't update. The key and password are not in this
archive on purpose.

## File inputs in pages
- `<input type="file" accept="image/*" capture="environment">` (capture set, images accepted):
  asks for CAMERA permission if needed, then opens the camera app directly (ACTION_IMAGE_CAPTURE,
  EXTRA_OUTPUT = CaptureProvider URI). The photo goes back to the page as a content:// URI.
  Cancelled / no camera / camera app missing -> the page gets null. Permission denied -> normal picker.
- Without `capture`: the normal file picker, as before.
- The page's callback is always answered exactly once (also if the screen is closed).

## window.PocketScript (page scanner bridge)
Added with `addJavascriptInterface` before the first load, so it exists in every frame, including
Apps Script's nested sandboxed iframes. Results are polled because evaluateJavascript only reaches
the top frame. Only these methods exist:
- `version()` -> app versionName, e.g. "1.0.1"
- `scan(mode)` -> true if the scan screen opened. False if a scan is already running, the mode is not
  supported, or the top page is not https on script.google.com / *.googleusercontent.com.
  Modes: `"qr"` (any QR code, accepted on the first read; QR has its own checksum) and `"tag"`
  (vehicle tag digits; QR codes are checked in the same frames and whichever is found first wins).
- `poll()` -> "" until done, then one JSON string (reading clears it):
  `{"kind":"qr","text":"..."}`, `{"kind":"tag","text":"3214"}`, `{"cancel":true}`, or
  `{"cancel":true,"manual":true}` ("Type it instead").

## Tag reader (scan mode "tag")
`TagReader.java` is a line-for-line port of `third_party/tagreader/tagread.js` (pure Java, no OpenCV):
saturation ink mask with Otsu cut after a small blur, 8-connected blobs, digit-sized blob filter, line fit
nudged with digit bottoms/tops, each digit drawn level into 20x28, then the 560->128->10 int8 network.
- Weights: `res/raw/tagnet.bin`, made from `third_party/tagreader/model.json` by `tools/make_tagnet.py`.
  After retraining, replace model.json and rerun that script.
- Camera frames (NV21) are box-downscaled to about 640 px on the long side, converted to RGB and turned
  upright using the preview's display rotation (`TagReader.uprightRgb`), then read every frame.
- A number is accepted only when the same text is read 3 frames in a row with every digit p >= 0.8 and no
  digit shorter than 0.8x the tallest (tagread.js "sure"). The live read shows on screen (gray = not sure).
- Checked against tagread.js in Node on 40 generated tags: identical text, "sure" and p on all 40.

Page side, for example:
```js
if (window.PocketScript && PocketScript.scan("qr")) {
  const t = setInterval(() => {
    const r = PocketScript.poll();
    if (!r) return;
    clearInterval(t);
    const res = JSON.parse(r);
    if (res.text) useValue(res.text); else if (res.manual) focusTypingBox();
  }, 250);
}
```
Note: Android injects the bridge into every frame regardless of origin; the scanner opens a visible
screen, the top-page host check applies, and nothing but scan text is ever returned.

## Behavior notes
- Accepted links: `https://script.google.com/macros/s/<id>/exec` and `/a/macros/<domain>/s/<id>/exec`.
  `/dev` links are rejected with an explanation.
- Startup (starred) script: opens on every launcher tap unless a script or the scanner is already showing.
  With exactly one saved script it is the startup script automatically; adding a second keeps the first.
- Navigation stays in-app for script.google.com, *.googleusercontent.com and accounts.google.com.
- Cleartext traffic is off; SSL errors are never bypassed.

## License
GNU General Public License v3.0 (see LICENSE). ZXing (third_party/zxing) is Apache-2.0, which is compatible.
