## ClipMint v1.1 — Update Notes

### No more unwanted split-screen clips
- **Wide (16:9) clips**, as well as clips from **upright (portrait)** or **square** videos, now stay as **one single picture** instead of splitting into two halves.
- Auto **stacked** layout no longer forces a normal centered talking-head face into a top/bottom split.
- **Want split-screen anyway?** Open the clip in the Player, tap **Frame**, and mark your webcam box manually.
- **No stretched halves:** the top webcam panel crops to fill cleanly and the bottom panel preserves aspect ratio with padding.
- **Better caption placement:** auto captions sit on the divider line only when a clip actually uses split-screen; otherwise they sit lower down, off your face.
- Normal landscape streams with a corner webcam keep the same split layout as before.
- **Live preview updated:** Create screen live preview stays as a single picture when **16:9** is selected, matching the final render.
- **Note:** A close-up upright face will still be cropped in `16:9`; use `9:16` to keep more of it visible. Re-render older clips after updating to apply the new framing.

### Under the hood
- **App version:** bumped to **1.1** (`versionCode 2`), now shown in **Settings > About**.
- **Audio processing:** ClipMint already uses bundled **FFmpeg** to extract and chunk mono 16 kHz FLAC audio for transcription and captions.
- **License:** ClipMint remains under the **MIT License** (based on ClipMint MIT v1.40.3 / earlier, with `youtubedl-android` GPL-3.0 and bundled FFmpeg).

### How to install / update
Download **`ClipMint-v1.1.apk`** below and open it on your Android phone to install or update in place.
