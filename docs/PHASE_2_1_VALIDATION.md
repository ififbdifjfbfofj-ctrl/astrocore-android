# Phase 2.1 — Camera Engine Hardening & RAW Reliability

## Status

| Area | Status |
| --- | --- |
| Camera2/RAW implementation | Implemented |
| JVM unit tests | **26 passed in CI** |
| Android instrumentation tests | **2 compiled in CI; not executed** |
| Debug APK and native C++ build | **Passed in CI** |
| Android lint | **Passed in CI** |
| Native library packaging | **Passed in CI** |
| Samsung Galaxy S21 Exynos validation | **PENDING — no physical device test has been performed** |

This document covers Phase 2.1 only. Phase 3 astrophotography processing is not implemented by this change.

## A1 — RAW capability detection

- RAW support is derived from `REQUEST_AVAILABLE_CAPABILITIES_RAW`; it is not inferred from camera IDs, lens facing, or hardware level.
- The provider inspects `SCALER_STREAM_CONFIGURATION_MAP.getOutputSizes(ImageFormat.RAW_SENSOR)` and records the reported sizes.
- Pixel array, pre-correction active array, and active array dimensions are retained separately. The pixel-array key is available from API 21, so the unnecessary API 29 guard was removed. The physical-camera method retains its required API 28 guard for the project's API 26 minimum.
- RAW capture is enabled only when the capability and a compatible reported RAW/metadata size are available. A size is never invented as a fallback. Devices with ambiguous metadata report the limitation and disable capture rather than risking an invalid DNG.
- JVM tests cover missing capabilities, missing output sizes, missing array metadata, ambiguous sizes, pre-correction/active-array selection, and capability-name parsing.

## A2 — Focus capabilities

The Camera information section now exposes:

- `CONTROL_AF_AVAILABLE_MODES` as OFF, AUTO, MACRO, CONTINUOUS_VIDEO, CONTINUOUS_PICTURE, EDOF, or UNKNOWN.
- `LENS_INFO_MINIMUM_FOCUS_DISTANCE` and `LENS_INFO_HYPERFOCAL_DISTANCE`.
- `LENS_INFO_FOCUS_DISTANCE_CALIBRATION` as UNCALIBRATED, APPROXIMATE, CALIBRATED, or UNKNOWN.

A null AF-mode list means “not reported.” A reported list containing only OFF with a zero minimum focus distance is classified as fixed focus. A positive minimum focus distance indicates application-controlled focus. Unknown AF values are not treated as proof of fixed focus. Cameras supporting both AF and application focus retain both flags; the primary displayed type is AUTOFOCUS.

## A3 — RAW capture and DNG reliability

- Uses `CameraDevice.TEMPLATE_STILL_CAPTURE` for the RAW request.
- Creates an `ImageReader` with `ImageFormat.RAW_SENSOR` and the reported compatible dimensions.
- Matches each `Image` with its `TotalCaptureResult` using `SENSOR_TIMESTAMP`; either callback order is supported.
- Uses `DngCreator` with the camera characteristics and matching capture result. JPEG data is never converted or renamed as RAW/DNG.
- Validates the acquired image format and dimensions before writing and removes incomplete output files on failure.
- Uses a 60-second capture timeout and explicit failure/cancellation cleanup.
- Saves to `Android/data/com.astrocore/files/Pictures/AstroCore/` (or the app-specific internal fallback).

## A4 — Lifecycle and cancellation

- Camera open, session, and capture operations use generation identifiers so stale callbacks cannot clear newer resources.
- Starting, stopping, permission revocation, surface destruction, device disconnect/error, and operation replacement invalidate active capture work.
- Capture cleanup has a single `finally` path, including early cancellation. Pending images and results are closed/cleared.
- The Camera screen provides a Cancel capture action. Cancellation returns through a preview-restoration state instead of leaving the UI permanently in CAPTURING.
- A dedicated RAW session replaces the preview session during capture; the preview session is recreated afterward. This can briefly interrupt preview and remains subject to device validation.

## A5 — Tests

CI command:

```text
./gradlew --no-daemon checkDebugAarMetadata testDebugUnitTest assembleDebug assembleDebugAndroidTest lintDebug --console=plain
```

Successful CI run: https://github.com/ififbdifjfbfofj-ctrl/astrocore-android/actions/runs/53200900536

- **26 JVM tests passed**, covering capability parsing/selection, focus classification, state transitions/cancellation, capture metadata, and RAW timestamp matching.
- **2 instrumentation tests compiled** in `Camera2DiscoveryInstrumentationTest`; they query CameraManager and camera characteristics on a device. They have **not been executed** in CI and require a device/emulator plus CAMERA permission.
- No physical-camera, telescope, or real-world RAW result is claimed.

Instrumentation tests can be run on a prepared device with:

```text
adb shell pm grant com.astrocore android.permission.CAMERA
./gradlew connectedDebugAndroidTest
```

## A6 — CI and artifacts

The workflow runs unit tests, debug assembly (including the NDK/CMake build), instrumentation-test compilation, lint, native-library packaging verification, and APK upload.

- Debug APK artifact: https://api.github.com/repos/ififbdifjfbfofj-ctrl/astrocore-android/actions/artifacts/18425033859/zip
- Pull request: https://github.com/ififbdifjfbfofj-ctrl/astrocore-android/pull/5
- Phase 2.1 commits: `004526e`, `62aae15` (documentation commit follows).

GitHub reports non-blocking deprecation warnings for the existing v4 Actions; they did not fail the build.

## Physical validation checklist — PENDING

- [ ] Enumerate cameras and compare reported capabilities with the Camera information screen.
- [ ] Confirm which S21 Exynos cameras expose RAW_SENSOR and compatible RAW output sizes.
- [ ] Verify live preview orientation, switching, background/reopen, and permission denial behavior.
- [ ] Capture genuine RAW_SENSOR frames and verify matching ISO/exposure/timestamp metadata.
- [ ] Open the resulting DNG in an independent RAW reader and verify pixels, dimensions, CFA, black/white levels, and metadata.
- [ ] Exercise timeout, failure, cancellation, repeated captures, and background transitions without stuck state or leaked camera resources.

Until these checks are performed, hardware validation remains **PENDING**.
