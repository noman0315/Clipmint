## ClipMint v1.3 — Release Notes

### Multi-Clip Crash / Overheat Fix & Thermal Guard
- **Fixed sudden app closures around clip #2 during large batches (e.g., 10-clip renders):** Previously, FFmpeg filtergraphs (`split`, `scale`, `vstack`, `overlay`, `subtitles`) spawned unbounded CPU threads and large uncompressed 1080p frame buffers with only a 300ms pause between clips, causing overheating and Android Low-Memory-Killer (LMK) force-closes.
- **Added Thermal Guard (`ThermalGuard.kt`)** monitoring real device hardware telemetry:
  - Reads battery temperature (°C) via `ACTION_BATTERY_CHANGED`, Android thermal state via `PowerManager.currentThermalStatus` (API 29+), and free/total RAM via `ActivityManager.MemoryInfo`.
  - Classifies device state into **Cool**, **Warm**, **Hot — cooling**, and **Too hot — paused**.
  - Runs automatic **cooldown pauses between consecutive clips** (`2.5s` cool / `6s` warm / `18s` hot / `25s` critical in Cool Render Mode) and triggers garbage collection so native MediaCodec buffers and heat dissipate cleanly.
  - When a phone gets **HOT**, waits briefly to cool down (up to 5 cooldown windows) before continuing. If it stays **CRITICAL**, the batch **pauses safely without crashing** so progress is preserved.
- **Live Thermal Guard UI & Controls:**
  - **Settings > Processing & encoding:** Live Thermal Guard readout (`level`, `°C`, `RAM free`) plus toggles for **Thermal Guard** and **Low-CPU / Cool Render Mode** (both ON by default).
  - **Create screen** (inline render status card) and **Your clips screen** (under **Render pending**): Show live Thermal Guard temperature, free RAM, and cooldown pause messages.

### Low-CPU & Low-RAM Rendering Mode (2 Cores Max)
- **CPU Thread Cap:** Caps FFmpeg to **half of available cores, max `2` threads** in Cool Render Mode (e.g., `2` cores on 4-core and 8-core phones) and automatically drops to **`1` thread** when `HOT` or `CRITICAL`.
- **Single-Thread Filtergraphs:** Passes `-filter_threads 1 -filter_complex_threads 1` on every FFmpeg render attempt so complex filters never spike CPU heat or RAM usage.
- **Memory-Safe Encoding Flags:**
  - `libx264`: Adds `-x264-params rc-lookahead=8:sync-lookahead=0:ref=1:bframes=0:threads=N` and `-max_muxing_queue_size 512`.
  - `mpeg4` / `h264_mediacodec`: Adds `-max_muxing_queue_size 512`.
- **Automatic 720p Fallback:** Automatically switches render output to `720p` when the device is `HOT`/`CRITICAL`, free RAM is `<= 800 MB`, or Cool Render Mode runs on devices with `<= 4.5 GB` total RAM (cutting YUV frame buffer memory by >55%).
- **Lighter Face Tracking:** Cool Render Mode reduces ML Kit face-layout sampling from `6` frames to `4` frames per clip.
- **Extended Render Timeout:** Raised per-clip safety timeout from `3.5×` / `180s` to `5.0×` / `240s` so slower, cooler 2-core renders finish reliably without premature timeouts.

### Removed `yt-dlp` — Lightweight Local-Video Build
- **Removed `youtubedl-android-library`** (the bundled `yt-dlp` binary and Python 3 runtime) from `app/build.gradle.kts` and deleted `YouTubeSignInScreen.kt`.
- **Kept bundled FFmpeg (`youtubedl-android-ffmpeg`)** so local video importing, audio extraction, captions burning, and Shorts rendering all continue to work 100%.
- **Cleaned up dead UI & code:**
  - Removed YouTube URL input, channel video loader, `cookies.txt` import, YouTube Sign-In screen/buttons, metered-data download dialog, and the **Update yt-dlp** button.
  - Updated **Create**, **Settings**, **Self-Test**, and `strings.xml` to clearly reflect **local video mode** (plus optional `.SRT`/`.VTT` upload).
  - Updated `SourceDownloader.kt` to keep local video copying (`copyLocalVideo`) and cached-source reuse.
  - Also fixed a minor bug in `MainViewModel.kt` so auto-fetched B-roll saves to the protected shared `broll_library/` directory instead of `clipsOutDir`.
- **Fixed FFmpeg linker error (`libc++_shared.so not found`):**
  - After removing `youtubedl-android-library` (`yt-dlp` + Python runtime), bundled FFmpeg lost 5 small shared libraries that had previously been shipped inside `libpython.zip.so`: **`libc++_shared.so`**, **`libcrypto.so.3`**, **`libexpat.so.1`**, **`libandroid-support.so`**, and **`libandroid-posix-semaphore.so`**.
  - This caused Self-Test and clip rendering to fail with `exit 1: CANNOT LINK EXECUTABLE ... libffmpeg.so: library "libc++_shared.so" not found: needed by librubberband.so`.
  - Bundled **only those 5 minimal runtime libraries** for both `arm64-v8a` and `x86_64` in `assets/ffmpeg_deps/<abi>/` (zero Python, zero `yt-dlp`).
  - Updated `MediaEngineManager` to extract them atomically into `youtubedl-android/packages/ffmpeg/usr/lib/` during `ensureInitialized()` and automatically before every `runFfmpeg()` call.
  - Verified full transitive ELF dependencies across `libffmpeg.so` + `libffprobe.so` (`76` checked libraries per ABI): **`0` missing libraries** on both `arm64-v8a` and `x86_64`.
- **Measured APK Contents & Size (`app-debug.apk`):**
  - Confirmed **0 `yt-dlp` or Python files** remain inside the APK.
  - Measured debug APK size: **`114 MB`** (down from `140 MB`!), including both `arm64-v8a` and `x86_64` ABIs and all 5 minimal FFmpeg runtime dependencies.
  - A phone-only `arm64-v8a` release build drops the `x86_64` native libraries and shrinks debug DEX bytecode further.

### Included from v1.2 — Shizuku-Free Storage (`Android/media/`)
- Moved disposable clipping/working files — source videos, `.SRT`/`.VTT` subtitle files, extracted audio, chunks, temp renders, run working folders, and ZIP export fallbacks — to **`Android/media/com.aistudio.clipmint.vxrkqz/`**.
- On **Android 10+**, you can browse and delete old used videos and `.SRT` files directly in any standard File Manager **without Shizuku or root** (zero extra storage permissions added).
- Existing older runs in `Android/data/com.aistudio.clipmint.vxrkqz/files/runs/` remain accessible for backwards compatibility.
- Updated `FileProvider` paths so sharing clips and ZIP exports from `Android/media/` works smoothly.

### Fixed ZIP Download + `.txt` Metadata (Title, Description & Hashtags)
- Fixed **Download as ZIP** on the **Clips** screen (**Download all • ZIP** and per-run **ZIP (N)**):
  - Builds ZIP archives directly in **`Android/media/com.aistudio.clipmint.vxrkqz/exports/`** with atomic `.part` → `.zip` write.
  - Uses standard **`STORED` (with CRC32)** for `.mp4` videos and `DEFLATED` for `.txt` files for fast, compatible extraction.
  - Deletes orphaned pending `MediaStore` rows if saving to `Downloads/ClipMint/` fails, and shows a **ZIP ready** dialog with **Save to folder…** (zero-permission system picker), **Share**, and the saved path.
  - Added fallback `exports/` entries to `FileProvider` paths so **Share ZIP** works across devices.
- Every ZIP includes **`.txt` metadata with `TITLE`, `DESCRIPTION`, and `HASHTAGS`**:
  - One matching `<clip_name>.txt` beside each `.mp4` (plus Boost details when generated).
  - One combined **`titles_descriptions_hashtags.txt`** listing every clip's title, description, and hashtags.

### Protected Reusable Assets & Upgraded Storage Cleanup
- **Pexels / Pixabay B-roll videos** save to the dedicated protected shared library (`broll_library/`) outside per-run folders.
- **Sound effects (`sfx_library` + generated `sfx`), reactions (`reaction_library`), music (`music_library`), and logos (`logo_library`)** stay safely protected in app-private storage.
- **Settings > Storage & cleanup** clears both `Android/media/` and legacy `Android/data/` disposable files while keeping reusable assets, saved clips, and transcripts untouched.

### Included from v1.1.1 & v1.1
- **Gemini 404 Fix:** Default models upgraded to **`gemini-3.5-flash-lite`** and **`gemini-3.8-flash`**, auto-upgrading deprecated saved IDs (`2.5-flash`, `2.5-flash-lite`, `2.0-flash`, `1.5-*`), faster 45s timeout, and smart live-model discovery.
- **Simplified Settings (Gemini & Groq Only):** Removed OpenRouter, Claude, ChatGPT, and Ollama; added **Save** buttons with saved/unsaved feedback under each key; added **Section 1: Transcription models** (`Gemini audio`, `Groq audio`), **Section 2: Ranking models** (`Gemini`, `Groq`), and quick model picker chips.
- **Split-Screen Framing Fix:** Wide (`16:9`) clips and upright/square source videos stay single-frame unless you manually mark a webcam box under **Player > Frame**; auto captions sit on the divider line only for split-screen clips.

### In-Place Update & Install Notes
- Version bumped to **1.3** (`versionCode 5`), displayed in **Settings > About**.
- Uses the **exact same package name (`com.aistudio.clipmint.vxrkqz`) and signing key** (`SHA-256: 6e1f90e3aedc779b60f483151511b543f755950fb08544f7698192312ed99425`) as v1.2 and v1.1.1, so **ClipMint v1.3 installs directly over v1.2 / v1.1.1** without uninstalling or losing your keys, clips, or reusable assets.

### Automated Test & APK Verification Results
- **Compilation (`compile_applet`):** PASSED (`Build succeeded` with `youtubedl-android-library` removed and `youtubedl-android-ffmpeg` retained).
- **Unit & Robolectric Tests (`./gradlew :app:testDebugUnitTest --stacktrace`):** **33 / 33 PASSED** (`0` failed, `0` skipped, `0` errors across 9 suites):
  - `AppStorageUnitTest`: `3` passed (`0.080s`)
  - `BatchZipExporterUnitTest`: `1` passed (`0.073s`)
  - `ClipMintPhase7UnitTest`: `6` passed (`5.175s`)
  - `ExampleRobolectricTest`: `1` passed (`6.574s`)
  - `ExampleUnitTest`: `1` passed (`0.000s`)
  - `FaceLayoutAnalyzerUnitTest`: `8` passed (`0.012s`)
  - `LlmClientModelUnitTest`: `5` passed (`0.164s`)
  - `MediaEngineManagerUnitTest`: `2` passed (`0.004s`) — verifies ABI selection and that all 5 FFmpeg runtime `.so` libraries are bundled for `arm64-v8a` and `x86_64`.
  - `ThermalGuardUnitTest`: `6` passed (`0.007s`) — validates temperature/RAM classification, 2-core cool-mode cap, 1-core hot fallback, auto 720p threshold, cooldown escalation, FFmpeg low-CPU/RAM flags, and snapshot formatting.
- **APK Metadata (`aapt2 dump badging`):**
  - Package: `com.aistudio.clipmint.vxrkqz`
  - Version: `versionName='1.3'`, `versionCode='5'`
  - SDK: `minSdkVersion='26'`, `targetSdkVersion='36'`, `compileSdkVersion='36'`
  - Permissions: `INTERNET`, `ACCESS_NETWORK_STATE`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED` (no broad storage permissions).
- **APK Signature (`apksigner verify --print-certs`):** V2 verified; SHA-256 `6e1f90e3aedc779b60f483151511b543f755950fb08544f7698192312ed99425` (matches previous releases for seamless in-place update over v1.1.1 / v1.2).
- **APK Alignment (`zipalign -c 4`):** `ZIPALIGN OK`.
- **Native Engine Verification (ELF `DT_NEEDED` audit):** Verified `libffmpeg.so`, `libffmpeg.zip.so`, `libffprobe.so`, and all 5 bundled runtime dependencies resolve **`76 / 76` transitive shared libraries (`0` missing)** on both `arm64-v8a` and `x86_64`, with zero `yt-dlp` or Python files remaining.
