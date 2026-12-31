# HyperShutter — Pro Extended Long Exposure Camera (Android)

**HyperShutter** is an Android Camera2 computational photography app engineered to push smartphone camera sensors to their absolute hardware limits — and far beyond them — enabling **1-minute, 5-minute, 15-minute, 30-minute, and unlimited BULB (`∞`) long exposures** with live progressive preview and a 32-bit floating-point post-capture darkroom.

> **Download Ready-to-Install Signed APK (1.2 MB):**
> Direct download [**HyperShutter-v1.0.0.apk**](https://github.com/Danielgriva/hypershutter/raw/main/releases/HyperShutter-v1.0.0.apk) (or view the [**v1.0.0 Release**](https://github.com/Danielgriva/hypershutter/releases/tag/v1.0.0)).

---

## Why Smartphone Cameras Normally Cap Out (and How HyperShutter Pushes Past Them)

Most Android camera HALs cap single-frame hardware exposure at **0.5s – 32s**, and repeating `TEMPLATE_PREVIEW` streams often silently throttle shutter speeds to ≤ 1s. HyperShutter overcomes both hardware and ISP bottlenecks:

1. **Direct Camera2 Hardware Limit Push**
   - Probes every logical/physical lens via `CameraCharacteristics` (Main, Ultra-Wide, Telephoto, Front) to uncover exact `SENSOR_INFO_EXPOSURE_TIME_RANGE`, `SENSOR_INFO_SENSITIVITY_RANGE`, `SENSOR_MAX_ANALOG_SENSITIVITY`, aperture, focal length, and `RAW_SENSOR` DNG support.
   - Automatically switches to chained **`TEMPLATE_STILL_CAPTURE`** requests whenever sub-frame shutter exceeds `1.0s`, bypassing vendor repeating-request shutter caps to reach true multi-second native sensor exposures (e.g., `4s`, `8s`, `16s`, `32s`).
   - Locks **OIS / EIS OFF** during tripod captures (preventing floating lens drift), lets you turn **ISP Noise Reduction OFF** (preserving pinpoint stars instead of smearing them), disables AWB drift mid-capture, and offers an optional **raw linear tonemap** override.

2. **32-Bit Floating-Point Linear-Light Accumulation Engine**
   - Converts incoming full-resolution `YUV_420_888` frames into exact IEC linear light using precomputed LUTs and multi-threaded CPU row-slicing across cores.
   - Integrates frames continuously for **10s, 30s, 1m, 2m, 5m, 10m, 15m, 30m, Custom (up to 60m), or unlimited `BULB ∞`**.
   - Reduces random shot/read noise by $\sqrt{N}$ (e.g., 64 frames = **−18 dB** cleaner shadows and dramatically wider dynamic range).

---

## Five Specialized Long-Exposure Modes

| Mode | Engine | Best For |
| :--- | :--- | :--- |
| **`ASTRO`** | Deep Hardware Max Push + 32-bit Linear Integration + Dark Frame & Adaptive Hot-Pixel Suppression + ACES Filmic Boost | Milky Way, night skies, pitch-dark landscapes, pushing low-light limits |
| **`SILKY`** | Linear-Light Temporal Averaging (Virtual ND Filter) | Silky waterfalls, glass-smooth oceans, streaking clouds, vanishing crowds — even in daylight/twilight without blowing out highlights |
| **`TRAILS`** | Noise-Gated Live Composite (Olympus-style clean denoised background + thresholded highlight peak layer) | Car headlight trails, fireworks, light painting, star trails over 1–30+ minutes without muddy noisy skies |
| **`MOTION`** | Hybrid Weighted Average + Peak Light Glow | Kinetic urban scenes, waterfalls with specular accents, dreamy ghosting |
| **`RAW MAX`** | Direct Single-Shot Hardware Ceiling Push + `DngCreator` | 10/12/14-bit native `.dng` RAW + companion JPEG at your sensor's maximum native shutter |

---

## Pro Field Features

- **Live Progressive Preview & 64-Bin Histogram**: Watch stars emerge, water turn silky, and light trails draw in real time — tap Stop at any moment to save early.
- **32-Bit Linear Darkroom (Post-Capture Develop Studio)**: Tune Exposure Boost (`-2.5 EV` to `+4.5 EV`), Black Point / Sky Stretch, ACES Filmic Highlight Roll-off, Vibrance/Saturation, Color Temp Shift, and Adaptive Single-Pixel Hot-Pixel Cleanup directly on the 32-bit HDR float buffer, with **Hold-to-Compare Before (Frame #1) vs After (Full Stack)**.
- **Thermal Dark-Frame Calibration**: Cover the lens to record a 3-frame thermal noise & amp-glow reference map subtracted linearly from every subsequent sub-frame.
- **Night-Vision OLED Dim Shield**: Automatically dims to pure black + astronomy crimson telemetry after 15 seconds on ≥30s/BULB shoots to preserve night vision, cut battery drain, and minimize sensor heating.
- **Tripod Ergonomics**:
  - Hardware **Volume Up / Volume Down** shutter trigger (zero touch shake)
  - **Self-Timer** (`3s` / `5s` / `10s`)
  - **Manual Focus + `∞` Infinity Lock** & tap-to-focus reticle
  - **Live Spirit Horizon Level** + 3×3 / Golden Ratio / Astro Crosshair grids
  - **Sensor Limits Inspector (`⚡`)** + live battery temperature readout (`°C`)
  - `PARTIAL_WAKE_LOCK` + `FLAG_KEEP_SCREEN_ON` so Android never sleeps mid-exposure
- **Complete EXIF Telemetry & Built-In Gallery**: Saves to `Pictures/HyperShutter/` as **JPEG 98%**, **Lossless PNG**, or **16-bit DNG** with real total exposure time, ISO, aperture, focal length, and frame count written to EXIF, viewable with pinch-to-zoom right inside the app.

---

## Quick Tips for 1-Minute+ Shots

1. **Stabilize the phone** on a tripod, rock, or flat ledge — any movement during a 60-second stack will blur static subjects.
2. **Use Self-Timer (`3s`) or Volume Button** to fire the shutter without shaking the mount.
3. **Lock Focus to `∞ Infinity`** (tap `FOCUS` → `∞ INFINITY`) for stars, city skylines, and landscapes so autofocus never hunts in the dark.
4. **Calibrate a Dark Frame** (top contrast icon) before 5m–30m astrophotography shoots to wipe out thermal hot pixels and amp glow.
5. **Tap `⚡ MAX ...`** in the top-left corner to inspect your exact phone's Camera2 hardware limits and push single-frame shutter to its maximum.

---

## Building From Source

Requirements: **JDK 17 or 21** and **Android SDK Platform 35** (`minSdk 26`, `targetSdk 35`).

```bash
# Run JVM unit tests (ColorMath, LongExposureStacker, CameraFormatters)
./gradlew testDebugUnitTest

# Build release APK
./gradlew assembleRelease
```

The built APK outputs to `app/build/outputs/apk/release/`.
