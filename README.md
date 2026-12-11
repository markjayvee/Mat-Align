# Brother 12x12 Align — Native Android

This is a native Android application written in Kotlin. It does **not** load the HTML app and does **not** use a WebView.

## Native features

- Open a photo with Android's photo picker.
- Capture a full-resolution photo using the phone's camera app.
- Adjust brightness (-100 to +100) and contrast (0% to 200%).
- Tap four corners in Top Left → Top Right → Bottom Right → Bottom Left order.
- Select a corner for an 8× zoom view and tap to refine it.
- Fine-tune with 1, 5, 10, or 100 px arrow movement; press and hold an arrow for continuous movement.
- Perspective-correct the selected area into a 3600 × 3600 px square (12 × 12 inches at 300 DPI).
- Save a PNG to `Pictures/Brother12x12Align`.
- Trace the corrected image into editable gray/white SVG paths and save to Downloads.
- Save a blank 12 × 12 inch SVG square.

Image correction and vector contour tracing use the native OpenCV Android library. UI, photo selection, camera handoff, and file saving use Android APIs.

## Build with GitHub Actions

1. Create a new GitHub repository.
2. Upload the **contents** of this folder to the repository root (not the ZIP as a single file).
3. Open the repository's **Actions** tab.
4. Select **Build native Android APK** and run it, or push a commit to `main` / `master`.
5. When the workflow finishes, open its run and download the `Brother-12x12-Align-Native-APK` artifact.
6. Extract the artifact ZIP; it contains `app-debug.apk`.

## Build locally

Install Android Studio and JDK 17, open this folder as a project, allow Gradle sync, then run the `app` configuration or execute:

```bash
gradle assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`.

## Notes

- This is a first native implementation based on the supplied HTML workflow. It has not yet been compiled or tested on a physical Android device in this environment.
- Large 3600 × 3600 output images need substantial memory; avoid processing extremely large source photos while other heavy apps are open.
- The SVG export is a true vector contour trace, not an embedded PNG. As with the source app, it converts the corrected image into a two-tone gray/white vector trace, so photographic color detail is not preserved in SVG.
- The camera button launches the device's installed camera app and requests the full-size captured image through Android's standard camera contract.
