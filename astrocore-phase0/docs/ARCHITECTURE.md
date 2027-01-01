# AstroCore Architecture

Status: Draft v0.1

## 1. High-level modules

```text
Android App (Kotlin)
  ├── UI (Jetpack Compose)
  ├── Camera capability discovery
  ├── Camera controller (Camera2)
  ├── Capture coordinator
  ├── Session and metadata storage
  └── Processing interface (JNI)
          |
          v
Native Processing Engine (C++)
  ├── Image input / RAW adapter
  ├── Pre-processing
  ├── Star detection
  ├── Star matching and alignment
  ├── Frame rejection / quality checks
  ├── Stacking
  └── Export adapter
```

## 2. Android layer
Responsibilities:
- Permissions and lifecycle.
- Camera2 sessions and capture requests.
- Runtime capability discovery.
- File and session management.
- UI state and progress reporting.
- JNI calls and error translation.

Suggested libraries:
- Kotlin
- Jetpack Compose
- Camera2 API
- Kotlin Coroutines
- AndroidX Lifecycle
- DataStore (settings)
- Room (optional, for session catalogue)
- Android NDK and CMake

## 3. Native layer
Responsibilities:
- Pixel-level processing.
- Star detection and matching.
- Alignment estimation.
- Stacking and image-quality metrics.

Candidate libraries:
- OpenCV: image processing and geometric transforms.
- Eigen: linear algebra if needed.
- LibRaw: candidate RAW decoding library; validate Android build, DNG support, and licence before adoption.
- CMake: native build system.

Do not add dependencies until a prototype demonstrates the need. Record version, licence, ABI support, and build instructions for each dependency.

## 4. Module boundaries
- `CameraRepository`: reports camera capabilities.
- `CaptureController`: owns Camera2 capture lifecycle.
- `CaptureSessionStore`: stores frames and metadata.
- `ProcessingEngine`: Kotlin-facing interface to native processing.
- `AstroProcessor`: C++ processing pipeline.
- `ExportManager`: writes output files.

## 5. Data flow
1. Query camera capabilities.
2. Configure a supported capture session.
3. Capture frames and metadata.
4. Persist originals before processing.
5. Pass bounded batches or file-backed inputs to native processing.
6. Return progress, metrics, and result location.
7. Export without altering originals.

## 6. Design constraints
- Do not assume all devices support RAW.
- Do not assume the same camera IDs or lens ordering across manufacturers.
- Do not assume manual exposure/focus ranges are identical.
- Keep vendor-specific workarounds out of the core algorithm.
- Keep sky alignment separate from landscape handling. A sky-only stack may blur foreground objects if the camera or scene moves.
- Use file-backed or tiled processing to limit peak memory.
- JNI methods must validate dimensions, pixel formats, buffer sizes, and errors.
