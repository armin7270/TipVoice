# SPEC: TipVoice

Source: [github.com/PouryaFA81/TipVoice](https://github.com/PouryaFA81/TipVoice).

## Goal
An Android app that works like Wispr Flow: dictate into ANY text field in ANY app, get clean punctuated text.
Speech-to-text runs **on the phone** by default (tinyasr, offline, Persian
first). A server you host is an **optional, off-by-default** profile type
(0.1.35): audio/text leave the phone only to a server the user explicitly
configured and enabled, with on-device/raw-text fallback on server error.
Never in a vendor cloud. (The sections below are the original upstream
spec; where they say server-only, this paragraph wins.)

## Why not a Tauri fork of Handy
Handy is Tauri 2 desktop. Its global shortcuts, tray and auto-paste do not exist on Android, STT is in-process only, and upstream closed the Android tracker (#496) and the remote-STT request (#937). So: **native Kotlin**, reusing Handy's pipeline *design* and prompts (MIT; keep attribution in NOTICE). When it works, post in Handy Discussions to show it; do not send a big PR unasked.

## Interaction model (same as Wispr Flow Android): NO custom keyboard
- A small **floating bubble** (overlay, `SYSTEM_ALERT_WINDOW`) that stays on screen over any app. The user uses their normal keyboard.
- Tap or hold the bubble to record. The bubble shows when the soft keyboard is up and hides when it is dismissed (this is the default; it can be set to stay on screen).
- An **AccessibilityService** finds the focused editable node and inserts the text: `ACTION_SET_TEXT` with the existing text and cursor handled, with a clipboard + `ACTION_PASTE` fallback for fields that refuse SET_TEXT. Selected text is available to the service for command mode.
- First-run onboarding walks the user through: overlay permission, accessibility permission (with a plain explanation of why), microphone permission, battery-optimisation exemption. Handle the Android 13+ "restricted setting" prompt for sideloaded apps with a clear help screen.
- Foreground service with a notification keeps the bubble and recorder alive.

## Architecture
- Kotlin, Jetpack Compose for settings, min SDK 26.
- Audio: `AudioRecord` 16 kHz mono PCM16. Simple on-device VAD (energy-based or Silero ONNX) only to trim silence and auto-stop. No on-device STT.
- STT client: `POST {base_url}/v1/audio/transcriptions` (OpenAI compatible; multipart `file`, `model`, optional `language`, `prompt`). Compatible STT: any OpenAI-compatible endpoint (for example **Speaches** running faster-whisper). Bearer API key optional.
- Languages: **English and Persian (fa)** are required. Default model name configurable; recommended server model is Whisper large-v3-turbo (or large-v3). Language setting: auto, en, fa. Persian output must stay right-to-left text without mangled characters (check ZWNJ / half-space handling and Arabic vs Persian letters ي/ک).
- Cleanup client (optional, toggle): `POST {llm_url}/v1/chat/completions` (OpenAI compatible, e.g. Ollama or another self-hosted chat endpoint). System prompt removes filler words, fixes punctuation, applies the custom dictionary, keeps meaning, keeps the original language (never translate unless asked). Fall back to raw STT text on error or after 3 s.
- Settings in DataStore; API keys in EncryptedSharedPreferences.
- Network: user-set URLs only. Works over Tailscale/LAN and HTTPS. No analytics, no telemetry, no Google services.
- Distribution v0.1: signed APK from GitHub Releases (also fine for Obtainium/F-Droid later). No Play Store requirement.

## Features (Wispr Flow parity, in priority order)
1. Dictate anywhere via the floating bubble + accessibility insertion: tap or hold, live "recording" state, text inserted on stop.
2. AI cleanup: filler removal, punctuation, capitalisation, lists/paragraphs when spoken.
3. Custom dictionary (names, jargon) sent as STT `prompt` and as LLM hint.
4. Snippets: short trigger phrase expands to saved text.
5. Language: auto-detect or fixed; Persian (fa) and English must both work.
6. Command mode: select text, say "make this shorter / fix grammar / translate to English"; LLM rewrites the selection.
7. Per-app tone presets (casual, formal, code-friendly) chosen from the foreground app package name (via the accessibility event).
8. History of last N dictations (local, off by default, clearable).
9. Quick Settings tile as a second entry point (nice to have).

## Settings screen
Server URL, API key, STT model name, language, cleanup on/off + LLM URL/model/prompt, dictionary, snippets, "Test connection" button (sends 1 s silence, shows latency and errors).

## Not in scope
Cloud STT providers, on-device models, iOS, Play Store packaging, a custom keyboard (IME).

## Definition of done (v0.1)
- Debug APK builds in GitHub Actions and attaches as artifact.
- On a real phone: grant overlay + accessibility + mic, dictate English and Persian into Notes, a browser field and a chat app, text appears correctly.
- Wrong server URL or no network shows a clear error and does not crash or lose the typed text.
- Unit tests for the multipart request builder, cleanup fallback and dictionary/snippet logic.

## Connection profiles
The user can save several server profiles and pick the active one (also from the bubble long-press or the Quick Settings tile). Each profile: name, base URL, auth type, STT model, optional separate cleanup URL/model.
Presets offered when creating a profile:
1. **Tailscale / private network (HTTP)**: e.g. `http://100.x.y.z:8010`. Bearer API key.
2. **Local network (HTTP)**: e.g. `http://192.168.x.x:8010`. Bearer API key.
3. **Public domain (HTTPS)**: e.g. `https://stt.example.com`. Auth choices: Bearer API key, HTTP Basic (username + password, for servers behind a login-protected reverse proxy), or custom header name + value. Also works for any third-party public OpenAI-compatible endpoint someone else hosts.
Rules:
- Plain `http://` is allowed only for private targets: localhost, RFC1918 ranges, Tailscale `100.64.0.0/10`, `*.ts.net`, `*.local`. For any other host, `http://` is refused with a clear message (HTTPS required).
- Remove blanket cleartext permission: use a network security config that allows cleartext only where needed and keep user-added CA trust off unless the user enables "trust my own CA" in settings.
- "Test connection" runs per profile and shows latency, HTTP status and a plain-language reason (wrong key, unreachable, TLS error, wrong model).
- Secrets stay in EncryptedSharedPreferences; profiles can be exported without secrets.

## Silence guard (found in testing)
Whisper invents text from pure silence (observed: a 1 s silent WAV returned made-up letters). Never send a recording to the server unless the VAD found speech above a threshold; if nothing was heard, show "No speech detected" and insert nothing. Also trim leading/trailing silence, and drop results that arrive for audio under ~0.3 s of detected speech.

## Backlog
Bugs and planned features are tracked as GitHub issues (see the `roadmap` label). Ask in an issue before adding scope.
