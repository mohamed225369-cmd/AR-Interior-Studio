# Physical-device acceptance checklist

Record phone model, Android version, ARCore version, depth support and lighting. Do not mark any item as passed without testing.
- Fresh install: permission grant/denial, ARCore install/update, unsupported device explanation.
- Camera upright and aligned; resume after switching apps or using the OBJ picker.
- Scan floor and walls; tap each color, tile and wood; erase a painted surface.
- Pan/translate and verify the finish remains on its plane. Test furniture and windows in front; note bleed with and without depth.
- Place each built-in model; select, cycle, move, rotate, resize and delete; reset scene.
- Import a valid small OBJ and a malformed/oversized OBJ; invalid inputs must not crash.
- Save an image; verify in gallery and that orientation matches view.
- 5 minute session: watch tracking, frame rate, heat, memory, battery and ANRs. Target 30 FPS where feasible, not yet benchmarked.
- Test tracking loss/recovery and low light. Confirm UI remains responsive.
- No uploads or network inference; permission list includes camera only at application level (ARCore library manifest may add permissions).

Next engineering milestones: semantic indoor wall masks + temporal reprojection, measured depth/pose alignment, persistent scene relocalization, physically based materials and GLB assets, automated on-device tests, signed release.

## 0.2.0 live scan feedback
- Verify cold startup and AR service installation stages, low-light and fast-motion guidance, no fake percentage.
- With the center over empty space, Apply must be disabled. Aim at an eligible plane; outline/reticle turns green and Apply enables. Re-aim at empty space and verify it disables. Tap Apply and confirm the finish changes.
- Test blue vertical and amber upward outlines, a wall in placement mode (not ready), erase on an unpainted surface (not ready), move without selection, guides off, and screenshots without guide overlays.
- Pause/resume and confirm status recovers; check physical device shader initialization and aim alignment.

## 0.3.0 updater
- First launch with no release: show no signed release, without blocking the camera. Offline and rate limits must be recoverable via Check updates.
- On two stable APKs signed by the same key: install older, publish newer; verify automatic check, Update now, percent, verification and installer. Deny then allow installation permission; cancel then retry install. Confirm newer version replaces older and no download after update.
- Reject wrong hash, wrong package, different signer, equal or lower version for installation. A debug build should offer migration rather than download an incompatible update.
- Verify camera remains responsive while checking/downloading. Test on Samsung A55, including Samsung Auto Blocker restrictions and system installer confirmation.

## v0.3.0 to v0.3.1 migration test
1. Install signed v0.3.0 (not CI debug) and open the app online. Use Check updates if the app was already open.
2. Verify v0.3.1 is offered. Download and confirm Android's installer. Do not uninstall v0.3.0.
3. Reopen and verify the header reads v0.3.1 and update state reads current. Confirm the camera, scanning guides and gallery export work.
4. For future updates, test cached APK reuse after app restart, cache deletion recovery, bad hashes, and offline check/retry. Device execution is required; release publication alone does not prove successful installation.

## v0.4.0
Test Paint/Furniture tabs, custom color, opacity, preview, undo, and update flow. Verify target lock resets when moving across surfaces. Test foreground furniture and doorways, depth unavailable, paint spill and tracking in different lighting. Confirm saved photo excludes preview and guides. Compare task time, false hits, FPS and spill against v0.3.0 on A55; no measured accuracy claimed.

## v0.5.0 semantic paint device tests
- Install signed release, turn network off, confirm AI model initializes and processes frames without a separate download. On A55, record inference milliseconds and camera FPS in typical rooms.
- Aim at wall beside window/door/sofa/painting; confirm AI paint only affects predicted wall pixels. Aim at floor next to rug, confirm non-floor excluded. Test mistaken or uncertain classes and low light.
- Move quickly and across corners; stale masks must be rejected and paint paused, then recover on a stable view. Check same wall from both orientations and distances; confirm correct crop/rotation alignment. Disable/enable AI precision to verify explicit geometry fallback. Check save, undo, and furniture placement unaffected.
- CI smoke test validates tensors/labels and invokes real model; device accuracy and latency still require physical verification. Benchmark against geometry-only on the same scene.

## v0.6.0 Atelier UI
- On Galaxy A55, paint a wall and place an object, then switch Light/Dark/Follow system in Studio settings. Verify AR edits, camera feed, current selection, and active updater remain intact. Relaunch and verify appearance persistence.
- Check 320–411dp widths, large font settings, collapse/expand, scrollable palette, fixed Apply button, contrast, TalkBack selection labels and focus. Confirm camera reticle remains visible, and touch-through camera works outside panels. Check all three tool tabs and material selection, opacity, custom HEX, Undo, Save, OBJ import, Reset, AI status, permission denied and offline update states.
- Verify actual live wall color stays the same when appearance switches. Do not infer physical UI quality or AR accuracy from CI alone.

## v0.6.1 loading regression
Check on A55 that stable AR surfaces allow paint while AI loads or refreshes, and that surface-mode versus AI-assisted status is visible. Hold still through slow inference; a result taking more than 1.2 s should not expire immediately. Move and test stale mask rejection, a door/window, geometry-only fallback, paint continuity, camera tracking loss and recovery, and signed update. Record real latency and FPS. Fallback can paint beyond semantic edges; test this explicitly.
