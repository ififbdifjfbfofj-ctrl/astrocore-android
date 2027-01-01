# AstroCore Product Specification

Status: Draft v0.1 — Phase 0  
Product: AstroCore  
Platform: Android

## 1. Product vision
Build a native Android computational astrophotography app that captures multiple frames of the night sky and processes them into a cleaner, more detailed image, with an initial focus on the Milky Way and stars.

AstroCore is an independent implementation. It does not claim to reproduce Samsung's proprietary Expert RAW algorithms.

## 2. Initial target
- First physical test device: Samsung Galaxy S21.
- Long-term compatibility goal: Android devices from multiple manufacturers.
- Primary scene: night sky, Milky Way, stars.
- Architecture: Kotlin application + C++ processing engine through JNI.

## 3. MVP scope
### Must have
- Runtime camera capability discovery.
- Camera2-based capture session.
- Detect RAW/DNG support and supported manual controls.
- Capture a controlled sequence of frames where supported.
- Save capture metadata and original frames.
- Import a test sequence for offline processing.
- Basic star detection and image alignment prototype.
- Basic stacking prototype.
- Export a processed image and preserve originals.

### Should have
- Capture progress and cancellation.
- Processing progress and cancellation.
- Device capability report.
- Safe handling of storage and memory limits.
- JPEG export; TIFF/DNG workflow to be evaluated.

### Not in MVP
- Guaranteed support for every Android phone.
- Exact parity with Samsung Expert RAW.
- Guaranteed real-time preview of the final stacked image.
- Full foreground/sky segmentation.
- Advanced AI enhancement or generative reconstruction.
- Guaranteed professional Milky Way results in all sky/weather/light-pollution conditions.

## 4. Core user journey
1. Open AstroCore.
2. App checks camera capabilities.
3. App shows supported capture options and limitations.
4. User frames the sky and starts a capture sequence.
5. App stores frames and metadata.
6. Processing engine detects stars, estimates alignment, and stacks frames.
7. User reviews the result.
8. User exports the result while retaining source frames.

## 5. Functional requirements
- FR-01: Enumerate camera devices.
- FR-02: Query RAW capability, output sizes, exposure ranges, sensitivity ranges, focus modes, and hardware level.
- FR-03: Never expose unsupported controls as active.
- FR-04: Capture and store metadata for every frame.
- FR-05: Allow processing from stored sample images independently of camera capture.
- FR-06: Detect stars and return coordinates with confidence values.
- FR-07: Estimate frame-to-reference alignment and report alignment quality.
- FR-08: Stack aligned frames using a documented baseline method.
- FR-09: Report processing errors without losing source files.
- FR-10: Export a result and record processing settings.

## 6. Non-functional requirements
- Stability: capture and processing must survive cancellation and recoverable errors.
- Memory: avoid loading an unbounded number of full-resolution frames into RAM.
- Performance: measure processing time and peak memory on the S21.
- Portability: isolate vendor-specific behavior behind capability checks.
- Reproducibility: processing settings and source metadata must be recorded.
- Privacy: photos remain local unless the user explicitly exports or shares them.

## 7. Success criteria for MVP
- App launches on the S21.
- Capability report correctly reflects the camera APIs' reported capabilities.
- Supported capture path saves frames and metadata.
- Offline test pipeline can process a fixed sample sequence.
- Star detector and alignment are evaluated against a labelled test set.
- Stacking output is reproducible and does not modify source frames.
- Unsupported camera features fail gracefully with a clear explanation.

## 8. Open technical questions
- Exact S21 model/region and camera characteristics.
- Android OS version on the test device.
- Which rear camera is best for the initial night-sky workflow.
- RAW output sizes and actual capture constraints.
- Minimum Android API level after testing required Camera2 features.
- Licensing and Android build feasibility for selected RAW decoder.
