# AR Interior Studio — Android MVP 0.1.0

Android-native live AR interior editor. No Unity, server, account, or cloud inference.

## Try it
- Android 10+ with an [ARCore-certified device](https://developers.google.com/ar/devices) and Google Play Services for AR installed.
- In [Actions](https://github.com/mohamed225369-cmd/AR-Interior-Studio/actions), open a **successful** Android CI run and download the APK artifact. Unzip, then install the debug APK (allow installation from the relevant source if needed). An APK is not available until the build succeeds.
- Grant camera permission. Move slowly in good lighting; textured walls and floors track better than blank/glossy surfaces.
- Pick a color, wood or tile, then tap a detected wall or upward-facing surface. Erase removes that surface's edit.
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
This is a geometry-based MVP, not semantic segmentation or a production release. Wall boundaries are ARCore estimates; door/window masking and thin object occlusion are imperfect, especially without depth. Wood and tile are procedural approximations, not photorealistic materials. No permanent spatial relocalization, room mesh reconstruction, GLB/PBR, true cast shadows, or removal of real furniture. Edits are live for the current session; images are saved, not editable room projects. Debug APK only. CI compilation and a physical-device test are required before declaring it ready for wider use. See docs/DEVICE-TEST.md.

## References
[ARCore Android SDK](https://github.com/google-ar/arcore-android-sdk) · [Depth API](https://developers.google.com/ar/develop/java/depth/developer-guide)
