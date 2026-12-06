# AR Interior Studio — Android MVP 0.3.1

Android-native live AR interior editor. No Unity, server, account, or cloud inference.

## Try it
- Android 10+ with an [ARCore-certified device](https://developers.google.com/ar/devices) and Google Play Services for AR installed.
- In [Actions](https://github.com/mohamed225369-cmd/AR-Interior-Studio/actions), open a **successful** Android CI run and download the APK artifact. Unzip, then install the debug APK (allow installation from the relevant source if needed). An APK is not available until the build succeeds.
- Grant camera permission. Move slowly in good lighting; textured walls and floors track better than blank/glossy surfaces.
- The startup panel reports permission, AR service install/update, camera initialization and live tracking. Scanning is indeterminate: ARCore provides no total room-scan percentage. No AI model is downloaded by the app.
- Blue outlines = tracked vertical planes; amber outlines = upward surfaces (including tables). Aim the center marker at a surface; green and the enabled Apply button mean the current tool can use the target. Select a color/wood/tile, then tap Apply or tap any detected wall or upward-facing surface. Erase removes that surface's edit. Guides can be hidden; saved images exclude scan outlines.
- Read live wall/upward plane counts, approximate depth availability and guidance for low light, excessive motion or missing visual features.
- Choose Sofa, Table, Chair or Cabinet and tap the floor. Select, Next, Move, rotation, size and Delete edit furniture.
- Import OBJ: geometry-only, Y-up, triangulated/convex faces, at most 2 MB, no material files/textures, automatically normalized to 0.8 m maximum dimension. Scale to fit.
- Save image exports the current rendered camera scene to Pictures/Interior Studio. Reset clears all live edits.

## Build locally
JDK 17, Android SDK platform 35, Gradle 8.9 (or generate a wrapper with `gradle wrapper --gradle-version 8.9`), Android Studio with AGP 8.7 support.
```sh
gradle --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Design
Kotlin + Android UI + ARCore + a purpose-built OpenGL ES camera/scene renderer. One camera source; GL-thread-confined scene state, anchors for objects, tracked plane polygons for finishes, optional ARCore Depth API for approximate real-world occlusion. Procedural meshes and bounded OBJ parser; the screenshot and OBJ I/O run off the UI thread.

## Limits / honest first release
This is a geometry-based MVP, not semantic segmentation or a production release. Wall boundaries are ARCore estimates; door/window masking and thin object occlusion are imperfect, especially without depth. Wood and tile are procedural approximations, not photorealistic materials. No permanent spatial relocalization, room mesh reconstruction, GLB/PBR, true cast shadows, or removal of real furniture. Edits are live for the current session; images are saved, not editable room projects. Signed APK releases and debug CI builds are available. CI compilation and a physical-device test are required before declaring it ready for wider use. See docs/DEVICE-TEST.md.

## References
[ARCore Android SDK](https://github.com/google-ar/arcore-android-sdk) · [Depth API](https://developers.google.com/ar/develop/java/depth/developer-guide)

## In-app updates (sideloaded builds)
The app checks the public GitHub Releases endpoint automatically on launch (at most once every six hours per running app process). A newer compatible signed release offers Update now, shows download progress, validates the SHA-256, package, version and signing certificate, then opens Android's installer after the user taps Install. Android requires permission and confirmation; this app never silently installs. The AR camera and AI features do not use the network. A signed release must be published before the updater can offer an update. Debug CI APKs have ephemeral signing keys; migrate once to the stable signed release. See [release setup](docs/RELEASE.md).

### v0.3.1
Shows the installed version in the camera header and the update download size and progress. A previously downloaded APK is reused after app restart only if its size, SHA-256, package, newer version and signer still match the latest published manifest. Missing cache files offer a new download; failed/no-release checks can retry automatically on resume after one minute, and manual checks remain available. Use signed v0.3.0 to test updating to v0.3.1.

### v0.4.0
Camera-first Paint/Furniture tabs, optional live preview, custom HEX colors, opacity, paint undo and compact menu. Targets require a 280 ms stable lock and conservative plane/depth validation. Paint uses multisample depth visibility and improved shading. Not semantic segmentation; windows, doors and occlusion remain imperfect. Device accuracy and performance require testing.

### v0.5.0 on-device semantic paint (experimental)
Uses the published DeepLabV3 MobileNetV2 ADE20K TFLite variant v2 with LiteRT 1.4.2, not a dummy network. CI fetches the versioned model, verifies its input/output and labels, executes inference, and includes the identical tested bytes in the signed APK. Local build: use Python 3.11 and `pip install numpy==1.26.4 tflite-runtime==2.14.0`, then `python scripts/prepare_indoor_model.py`. No per-device model download and no camera upload. A single bounded worker processes camera YUV frames, accounts for display crop/rotation and letterboxing, and produces 151-class pixel labels. Only wall (1) and floor (4) are allowed for paint; reproject masks into the world and reject stale or moved masks. Paint pauses until a fresh mask is available. ARCore polygons, depth and stable targeting still constrain the result. Toggle AI precision in the Studio menu to use geometry-only editing. No measured device FPS/IoU yet; labels, lighting and motion may cause false rejection or missed objects. See [model sources](app/src/main/assets/models/NOTICE.txt) and device tests. Review dataset/model terms before commercial distribution.

### v0.6.0 Atelier interface
Matte light/dark palettes, system appearance option, live theme changes without replacing AR renderer, three tool tabs, inline opacity, curated color samples and real wood/tile material previews, collapsible sheet and camera-first controls. AI model and paint engine are unchanged from v0.5.0. See [design rationale](docs/ATELIER-DESIGN.md). Physical device review remains necessary.

### v0.6.1 responsiveness hotfix
Surface editing no longer waits indefinitely for AI. Geometry and available depth work during model initialization/refresh/failure, and the UI identifies surface mode. A valid semantic mask still rejects mismatched targets and refines rendering; fallback can be less precise around doors and furniture. Mask lifetime accounts for inference completion, bounded total age and pose drift. Adaptive inference cadence, throttled UI reports and no spinner during ordinary scanning. The validated model file and tensor contract are unchanged; graph/output memory optimization is not included. Phone performance and visual accuracy still require verification.
