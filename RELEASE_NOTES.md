## ClipMint v1.4 — Release Notes

### New: Auto Reframe (Smooth Face-Follow for IRL, Podcast & Stage Comedy)
- **CapCut-style single-person horizontal follow-cam (`16:9` → `9:16`)** built on the already-bundled ML Kit Face Detection model and FFmpeg dynamic `crop` expressions (**zero extra libraries or APK bloat**).
- **3 tuned profiles (`AutoReframePlanner.kt`):**
  - **IRL:** Smoothly follows a walking person across handheld or wide shots with balanced speed and dead-zone.
  - **Podcast:** Calm single-speaker framing that ignores small head nods and breathing so the crop stays rock-steady.
  - **Stage comedy:** Wider face detection range and responsive panning to track a solo comedian pacing left-to-right across a stage.
- **Smooth, phone-safe tracking behavior:**
  - **Dead-zone + EMA smoothing + max pan-speed clamping** prevents micro-jitter and sudden jerks.
  - **Scene-cut snap:** Jumps cleanly on large camera-angle cuts instead of panning across walls or empty space.
  - **Hold on miss:** Keeps the last valid position when a face briefly turns away or hides behind a mic.
  - **Continuity lock:** Prefers the active speaker over brief background passers-by.
  - **Pause/filler cut sync:** Remaps reframe timestamps onto the concatenated timeline when dead-air cuts are active.
  - **Zero extra render heat:** Dynamic `crop` `x(t)` expression runs per frame inside FFmpeg with virtually zero extra RAM/CPU overhead, and Cool Render Mode keeps frame sampling lightweight (`OPTION_CLOSEST`, `384px` max side).
- **UI integration:**
  - **Create > Kind:** Added **`IRL`** and **`Stage comedy`** (alongside **`Podcast or interview`**); selecting any of the three automatically selects **`Auto reframe`** with the matching style.
  - **Create > Screen layout (9:16)**, **Create Preview**, **Player > Frame**, and **Clip Editor**: Added **`Auto reframe`** and the **`IRL` / `Podcast` / `Stage comedy`** style selector chips.

### Included from v1.3 — FFmpeg Linker Fix, Thermal Guard & Lightweight Build
- **Fixed FFmpeg linker error (`libc++_shared.so not found`):** Bundled the 5 minimal runtime shared libraries (`libc++_shared.so`, `libcrypto.so.3`, `libexpat.so.1`, `libandroid-support.so`, `libandroid-posix-semaphore.so`) for both `arm64-v8a` and `x86_64` in `assets/ffmpeg_deps/<abi>/` (**zero Python, zero `yt-dlp`**). `MediaEngineManager` extracts them atomically into `youtubedl-android/packages/ffmpeg/usr/lib/` during initialization and before every `runFfmpeg()` call.
- **Multi-Clip Crash Fix & Thermal Guard:** Monitors real battery temperature (°C), `PowerManager.currentThermalStatus`, and free RAM; runs cooldown pauses between clips (`2.5s` cool / `6s` warm / `18s` hot / `25s` critical); pauses safely instead of crashing if the phone stays `CRITICAL`.
- **Low-CPU & Low-RAM Render Mode:** Caps FFmpeg to **2 cores max** (`1` when `HOT`/`CRITICAL`), sets `-filter_threads 1 -filter_complex_threads 1`, low-RAM `libx264` params, `-max_muxing_queue_size 512`, automatic `720p` fallback on heat/low RAM, and extended render timeouts (`5.0×` / `240s`).
- **Removed `yt-dlp`:** Dropped `youtubedl-android-library` (Python + `yt-dlp`) and removed YouTube URL/channel/cookies/sign-in UI while keeping bundled FFmpeg and local video + `.SRT`/`.VTT` mode working 100%.

### Included from v1.2, v1.1.1 & v1.1
- **Shizuku-Free Storage (`Android/media/`):** Disposable working files (source videos, `.SRT`/`.VTT`, audio/chunks, temp renders, ZIP exports) live in `Android/media/com.aistudio.clipmint.vxrkqz/` (no extra storage permissions, deletable without Shizuku on Android 10+).
- **ZIP Download Fix + `.txt` Metadata:** Atomic ZIP writes with `STORED` (CRC32) `.mp4` and `DEFLATED` `.txt` files, per-clip `<name>.txt` + combined `titles_descriptions_hashtags.txt`, and **ZIP ready** dialog (**Save to folder…** / **Share**).
- **Protected Reusable Libraries:** Pexels/Pixabay B-roll (`broll_library/`), SFX, reactions, music, logos, saved clips, and transcripts are protected from cleanup.
- **Gemini 404 Fix & Simplified Settings:** Defaults to `gemini-3.5-flash-lite` / `gemini-3.8-flash` (auto-upgrading deprecated IDs), Gemini + Groq only with explicit **Save** buttons, transcription/ranking model selectors, and quick model chips.
- **Split-Screen Framing Fix:** Wide (`16:9`) clips and upright/square sources stay single-frame unless a webcam box is manually marked.

### In-Place Update & Install Notes
- Version bumped to **1.4** (`versionCode 6`), displayed in **Settings > About**.
- Uses the **exact same package name (`com.aistudio.clipmint.vxrkqz`) and signing key** (`SHA-256: 6e1f90e3aedc779b60f483151511b543f755950fb08544f7698192312ed99425`) as v1.3, v1.2, and v1.1.1 — installs cleanly as an in-place update without losing your keys, clips, or reusable assets.

### Automated Test & APK Verification Results
- **Compilation (`compile_applet`):** PASSED (`Build succeeded`).
- **Unit & Robolectric Tests (`./gradlew :app:testDebugUnitTest --stacktrace`):** **43 / 43 PASSED** (`0` failed, `0` skipped, `0` errors across 10 suites):
  - `AppStorageUnitTest`: `3` passed (`0.078s`)
  - `AutoReframePlannerUnitTest`: `10` passed (`38.028s`) — validates IRL, Podcast, and Stage Comedy profiles, walking follow-cam smoothness, dead-zone jitter rejection, hold-on-miss, scene-cut snap, continuity lock, FFmpeg dynamic `crop` syntax, segment remapping, cool-mode sample bounds, and JSON persistence.
  - `BatchZipExporterUnitTest`: `1` passed (`0.045s`)
  - `ClipMintPhase7UnitTest`: `6` passed (`39.163s`)
  - `ExampleRobolectricTest`: `1` passed (`51.884s`)
  - `ExampleUnitTest`: `1` passed (`0.000s`)
  - `FaceLayoutAnalyzerUnitTest`: `8` passed (`0.014s`)
  - `LlmClientModelUnitTest`: `5` passed (`0.097s`)
  - `MediaEngineManagerUnitTest`: `2` passed (`0.004s`) — verifies ABI selection and all 5 bundled FFmpeg runtime `.so` libraries.
  - `ThermalGuardUnitTest`: `6` passed (`0.005s`) — verifies heat/RAM classification, 2-core cap, 1-core hot fallback, auto 720p threshold, cooldown escalation, and FFmpeg safety flags.
- **APK Metadata (`aapt2 dump badging`):**
  - Package: `com.aistudio.clipmint.vxrkqz`
  - Version: `versionName='1.4'`, `versionCode='6'`
  - SDK: `minSdkVersion='26'`, `targetSdkVersion='36'`, `compileSdkVersion='36'`
  - Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` (no broad storage permissions).
- **APK Size (`app-debug.apk`):** **`114 MB`** (dual-ABI `arm64-v8a` + `x86_64`, zero `yt-dlp`/Python).
- **APK Signature (`apksigner verify --print-certs`):** V2 verified; SHA-256 `6e1f90e3aedc779b60f483151511b543f755950fb08544f7698192312ed99425`.
- **APK Alignment (`zipalign -c 4`):** `ZIPALIGN OK`.
- **Native Engine Verification (ELF `DT_NEEDED` audit):** `76 / 76` transitive shared libraries resolved (`0` missing) on both `arm64-v8a` and `x86_64`.
