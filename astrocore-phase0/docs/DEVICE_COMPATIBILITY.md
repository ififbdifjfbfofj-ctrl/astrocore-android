# Device Compatibility Plan

Status: Draft v0.1

## 1. First device
Samsung Galaxy S21. Record the exact model number, region, Android version, and camera characteristics before implementation decisions are frozen.

## 2. Runtime capability discovery
For each camera, record:
- Camera ID (internal diagnostic only)
- Lens facing
- Hardware level
- RAW capability
- Available output formats and sizes
- Exposure time range
- Sensitivity (ISO) range
- Focus modes and minimum focus distance
- Available request/result keys
- Flash availability
- Physical camera IDs, if exposed

Use Camera2 characteristics and capture results as the source of truth. Do not infer capabilities from the device brand or marketing name.

## 3. Capability tiers
- Tier A: RAW plus required manual controls.
- Tier B: manual controls but no usable RAW path.
- Tier C: limited controls; use a reduced capture workflow.
- Unsupported: camera cannot satisfy minimum safe capture requirements.

The app must explain the selected tier and disabled features.

## 4. Device test matrix
Start with the Galaxy S21. Later add at least one device from another manufacturer and one device with a different hardware capability tier.

## 5. Compatibility acceptance
- No crash when RAW is unavailable.
- Unsupported controls are hidden or disabled.
- Camera session failures are recoverable where possible.
- Device report is saved for bug reports.
