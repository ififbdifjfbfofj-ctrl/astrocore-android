# AstroCore

Android computational astrophotography application focused on Milky Way and stars.

## Project decisions
- First test device: Samsung Galaxy S21
- Platform: Android across multiple manufacturers
- App language: Kotlin
- UI: Jetpack Compose
- Camera: Camera2 API
- Processing engine: C++ via Android NDK and JNI
- Initial target: Milky Way and star-field capture/stacking

## Current status
Phase 0 — Product Research & Specification.

## Documents
- `docs/PRODUCT_SPECIFICATION.md`
- `docs/ARCHITECTURE.md`
- `docs/DEVICE_COMPATIBILITY.md`
- `docs/TESTING_STRATEGY.md`
- `docs/ROADMAP.md`

## Engineering rule
Never assume a camera capability exists. Query the device at runtime, record the result, and provide a documented fallback.
