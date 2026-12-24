## ClipMint v1.1.1 — Update Notes

### Fixed Gemini 404 / Deprecated Model Error
- Updated default **Google Gemini** model from deprecated `gemini-2.5-flash` / `gemini-2.0-flash` (which now return HTTP 404 for new users) to **`gemini-3.5-flash-lite`** and **`gemini-3.8-flash`**.
- Automatically upgrades previously saved deprecated Gemini model IDs (`2.5-flash`, `2.5-flash-lite`, `2.0-flash`, `1.5-*`) to **`gemini-3.5-flash-lite`** without manual edits.
- Improved live model discovery so active Gemini 3.x models are prioritized first and tried immediately if a model returns HTTP 404 or 400.
- Lowered LLM request timeout from 90s to 45s so hung aliases fail over faster.

### Simplified API Keys & Model Selection (Settings & First-Run Setup)
- Kept **only Google Gemini and Groq** — removed **OpenRouter, Claude (Anthropic), ChatGPT (OpenAI), and Ollama** from setup and Settings to keep the app clean and focused.
- Added dedicated **Save** buttons directly underneath both the **Gemini** and **Groq** key inputs, with clear **saved status / unsaved changes** feedback so you always know your key is saved.
- Added two quick selection sections directly below the keys:
  1. **Transcription models:** `1. Gemini audio` · `2. Groq audio`
  2. **Ranking models:** `1. Gemini` · `2. Groq`
- Added **built-in model picker chips** for both Gemini (`gemini-3.5-flash-lite`, `gemini-3.8-flash`, `gemini-flash-latest`) and Groq (`llama-3.3-70b-versatile`, `llama-3.1-8b-instant`, `openai/gpt-oss-120b`, `openai/gpt-oss-20b`), plus live models loaded when tapping **Test**.

### Included from v1.1 (Split-Screen Framing Fix)
- Wide (`16:9`) clips and clips from upright (portrait) or square videos stay as one picture instead of splitting into two halves (mark your webcam box manually under **Player > Frame** if you still want split-screen).
- Auto captions sit on the divider line only on split-screen clips; otherwise they sit lower down, off your face.
- Create screen live preview stays single-frame when `16:9` is selected.
- ClipMint already uses bundled **FFmpeg** for audio extraction/chunking and remains under the **MIT License** (based on ClipMint v1.40.3 MIT, with `youtubedl-android` GPL-3.0 and bundled FFmpeg).

### APK Build & Install Notes
- Version bumped to **1.1.1** (`versionCode 3`), displayed in **Settings > About**.
- GitHub Actions now runs `apksigner verify` and prints the APK SHA-256 and signing certificate fingerprint on every release build.
- **Installing / updating:** Download **`ClipMint-v1.1.1.apk`** (`~139 MB`). If an older version was signed with a different key and Android shows a package conflict/invalid error, **uninstall the old ClipMint first** and install v1.1.1 fresh.
