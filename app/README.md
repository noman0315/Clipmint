# ClipMint for Android

Native Android app (Kotlin + Jetpack Compose + Material 3) inspired by the open-source desktop app [ClipMint](https://github.com/kleZ799/clipmint) (MIT License, © Parth Bhadana). Turns long videos into ranked, vertical short-form clips with burned-in captions, auto-editing, and upload-ready titles/SEO — 100% client-side on your phone.

## Features (Phases 1–7)

1. **Setup, Encrypted Keys & Self-Test**: Bring your own API keys (Gemini + spare keys, Groq, OpenRouter, OpenAI, Claude, or local Ollama LAN server). Keys are encrypted at rest with **Android Keystore (AES-256-GCM)**. Includes built-in FFmpeg / `libass` / `yt-dlp` / Groq Whisper self-test.
2. **Source Ingestion & Resumable Transcription**: Share a YouTube link straight into ClipMint or pick a local video. Downloads via `youtubedl-android`, extracts mono 16 kHz FLAC via FFmpeg, and transcribes with chunk checkpoints (Groq Whisper word-level timestamps or Gemini Audio). Includes in-app YouTube sign-in cookie helper.
3. **AI Highlight Ranking**: Uses ClipMint's virality prompts with automatic content-type classification (`gaming_stream`, `vlog`, `podcast`, `tutorial`, `sports`, `other`), cold-open rules, Stranger Test, and multi-provider LLM fallback.
4. **Rendering, Face Layout & Player**: Renders `9:16`, `4:5`, `1:1`, or `16:9` clips with ML Kit face tracking / stacked webcam layout, ASS word-by-word highlighted captions (`Bold`, `Punch`, `Clean`, `Comic`), Media3 ExoPlayer preview, save to `Movies/ClipMint`, and share sheet.
5. **Auto-Edit & Clip Studio**: Non-destructive per-clip editor with **Trim**, **Cut pauses**, **Cut fillers (`um`/`uh`)**, **1.14× punch-in zooms**, **2s replay opener**, **auto emoji captions**, synthesized **whoosh/pop/ding SFX**, **hook line / persistent title**, **edit caption words**, **logo watermark**, **background music with auto-ducking**, **reaction badge/image**, and real **Pexels / Pixabay B-roll** fetcher.
6. **Boost & Post**: One-tap AI packaging for **YouTube Shorts**, **Instagram Reels**, and **TikTok** (titles, alt hooks, descriptions/captions, hashtags, pinned comment ideas, best posting time), copy/share buttons, posted checklist, and a local **"How your Short did"** stats tracker (views, likes, comments, engagement %).
7. **Channel Profiles & Tests**: Save reusable caption-style & watermark-corner presets per channel inside **Settings → Channel profiles**, plus unit tests covering prompt parsing, auto-editing, captions, and persistence codecs.

## Building an APK

### Option A: GitHub Actions (No PC required)
This repo includes `.github/workflows/build-apk.yml`.
1. Push changes to GitHub.
2. Open the **Actions** tab and wait for the green checkmark on **Build APK**.
3. Download the **`ClipMint-debug-apk`** artifact, unzip, and install `app-debug.apk`.

### Option B: Android Studio (Debug or Release APK)
- **Debug APK**: Open the project in Android Studio → **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
  Output: `app/build/outputs/apk/debug/app-debug.apk`.
- **Release Signed APK**: Set environment variables `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` pointing to your upload keystore (`upload` alias), then run:
  ```bash
  ./gradlew :app:assembleRelease
  ```

### Running Unit Tests
```bash
./gradlew :app:testDebugUnitTest
```

## Privacy & Open-Source Attribution
- All video processing, caption rendering, and key storage happen **on-device**.
- API calls go directly from your phone to the providers you configure. No backend server, no analytics, no hardcoded keys.
- Prompt design and caption preset specifications adapted from **ClipMint** (MIT License, © Parth Bhadana).
