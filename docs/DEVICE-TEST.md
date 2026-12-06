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
