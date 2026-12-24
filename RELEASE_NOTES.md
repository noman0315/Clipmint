## ClipMint v1.2 — Update Notes

### Shizuku-Free Storage (`Android/media/`)
- Moved disposable clipping/working files — source videos, `.SRT`/`.VTT` subtitle files, extracted audio, chunks, temp renders, run working folders, and ZIP export fallbacks — to **`Android/media/com.aistudio.clipmint.vxrkqz/`**.
- On **Android 10+**, you can now browse and delete old used videos and `.SRT` files directly in any normal File Manager **without Shizuku or root** (zero extra storage permissions added).
- Existing older runs in `Android/data/com.aistudio.clipmint.vxrkqz/files/runs/` remain accessible for backwards compatibility.
- Updated `FileProvider` paths so sharing clips and ZIP exports from `Android/media/` works smoothly.

### Fixed ZIP Download + `.txt` Metadata (Title, Description & Hashtags)
- Fixed **Download as ZIP** on the **Clips** screen (both **Download all • ZIP** and per-run **ZIP (N)**):
  - Builds ZIP archives directly in **`Android/media/com.aistudio.clipmint.vxrkqz/exports/`** (no longer limited by small internal `cacheDir`) with atomic `.part` → `.zip` write.
  - Uses standard **`STORED` (with CRC32)** for `.mp4` videos and `DEFLATED` for `.txt` files so every Android, Windows, and macOS extractor opens the archive cleanly and fast.
  - Deletes orphaned pending `MediaStore` rows if saving to `Downloads/ClipMint/` fails on any OEM device, and shows a **ZIP ready** dialog with **Save to folder…** (zero-permission system picker), **Share**, and the exact saved path.
  - Added fallback `exports/` entries to `FileProvider` paths so **Share ZIP** works on all devices.
- Every ZIP now includes **`.txt` metadata with `TITLE`, `DESCRIPTION`, and `HASHTAGS`**:
  - One matching `<clip_name>.txt` beside each `.mp4` (always containing `TITLE:`, `DESCRIPTION:`, and `HASHTAGS:`, plus YouTube Shorts / Instagram Reels / TikTok Boost details when generated).
  - One combined **`titles_descriptions_hashtags.txt`** listing every clip's title, description, and hashtags in a single file.

### Protected Reusable Assets (Never Deleted by Cleanup)
- **Pexels / Pixabay B-roll videos** now save to a dedicated shared protected library (`broll_library/`) outside per-run folders, so they are **never removed** when clearing old videos or cleaning up runs.
- **Sound effects (`sfx_library` + generated `sfx`), reactions (`reaction_library`), music (`music_library`), and logos (`logo_library`)** stay safely protected in app-private storage.
- **Saved clips, transcripts, and run metadata** (`clips/`, `broll/`, `transcript.json`, `highlights.json`, `meta.json`, `scenes.json`) are always preserved.

### Upgraded Storage Cleanup (`Settings > Storage & cleanup`)
- Added the new **Storage & cleanup** card showing your exact `Android/media/com.aistudio.clipmint.vxrkqz/` folder path and what is safe to delete.
- **Clear used videos, .SRT & temp files** now cleans both new `Android/media/` and legacy `Android/data/` disposable files (old source videos, `.SRT`/`.VTT`, audio/chunks, temp renders, cache) while keeping all reusable assets, clips, and transcripts untouched.
- Note: deleting a run's source video prevents re-rendering edits for that old run.

### Included from v1.1.1 & v1.1
- **Gemini 404 Fix:** Default models upgraded to **`gemini-3.5-flash-lite`** and **`gemini-3.8-flash`**, auto-upgrading deprecated saved IDs (`2.5-flash`, `2.5-flash-lite`, `2.0-flash`, `1.5-*`), faster 45s timeout, and smart live-model discovery.
- **Simplified Settings (Gemini & Groq Only):** Removed OpenRouter, Claude, ChatGPT, and Ollama; added **Save** buttons with saved/unsaved feedback under each key; added **Section 1: Transcription models** (`Gemini audio`, `Groq audio`), **Section 2: Ranking models** (`Gemini`, `Groq`), and quick model picker chips.
- **Split-Screen Framing Fix:** Wide (`16:9`) clips and upright/square source videos stay single-frame unless you manually mark a webcam box under **Player > Frame**; auto captions sit on the divider line only for split-screen clips.

### In-Place Update & Install Notes
- Version bumped to **1.2** (`versionCode 4`), displayed in **Settings > About**.
- Uses the **exact same package name (`com.aistudio.clipmint.vxrkqz`) and signing key** as v1.1.1, so **ClipMint v1.2 installs directly over v1.1.1** as a normal update without uninstalling or losing your keys, clips, or reusable assets.
- GitHub Actions runs `apksigner verify` and `zipalign -c 4` on every release APK and prints its SHA-256 and signing certificate fingerprint.
