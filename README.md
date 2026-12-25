<p align="center">
  <img src="docs/images/icon.png" width="96" height="96" alt="TipVoice icon">
</p>

<h1 align="center">TipVoice</h1>

<p align="center"><strong>Dictate anywhere. On your phone, in your words.</strong></p>

<p align="center">
  Tap a floating droplet, speak, and the text appears in whatever app you are typing in.<br>
  Speech is recognised <strong>on your phone</strong> with a language pack you download once.<br>
  Using a speech-to-text server you run is optional. There is no cloud STT.
</p>

<p align="center">
  <a href="https://github.com/PouryaFA81/TipVoice/actions/workflows/android.yml"><img src="https://github.com/PouryaFA81/TipVoice/actions/workflows/android.yml/badge.svg" alt="Android CI"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-2FA791.svg" alt="License: GPL-3.0-or-later"></a>
  <a href="https://github.com/PouryaFA81/TipVoice/releases/latest"><img src="https://img.shields.io/github/v/release/PouryaFA81/TipVoice?color=7FE0CC" alt="Latest release"></a>
  <a href="https://pouryafa81.github.io/TipVoice/"><img src="https://img.shields.io/badge/website-pouryafa81.github.io-2FA791.svg" alt="Website"></a>
  <a href="https://github.com/PouryaFA81/TipVoice/releases/latest"><img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026)-2FA791?logo=android&logoColor=white" alt="Android 8.0+, API 26"></a>
  <a href="CONTRIBUTING.md"><img src="https://img.shields.io/badge/PRs-welcome-7FE0CC.svg" alt="PRs welcome"></a>
</p>

<p align="center">
  <a href="https://pouryafa81.github.io/TipVoice/">Website</a> ·
  <a href="https://github.com/armin7270/TipVoice/releases/download/latest/app-release.apk">Download the APK</a> ·
  <a href="CONTRIBUTING.md">Contribute</a>
</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/hero-dark.webp">
    <source media="(prefers-color-scheme: dark)" srcset="docs/images/hero-dark.png">
    <source type="image/webp" srcset="docs/images/hero-light.webp">
    <img src="docs/images/hero-light.png" alt="TipVoice on three phones: language setup, profiles, and history" width="800">
  </picture>
</p>

TipVoice is an independent Android app inspired by [cjpais/Handy](https://github.com/cjpais/Handy); not affiliated. The recording → voice activity detection → speech-to-text → optional LLM cleanup → insert-text pipeline follows Handy's design (MIT). See [NOTICE](NOTICE).

**Status:** early open-source release. Signed APKs are published on GitHub Releases; the rolling `latest` release carries `app-release.apk` and `version.json` for in-app updates. TipVoice is a fork of Dewtype by PouryaFA81 (GPL-3.0-or-later), with live Persian preview, Persian text cleanup, TipsTopNetwork branding and in-app updates. CI builds a debug APK for every pull request. This is not a Play Store build.

## Screenshots

Light and dark variants follow your GitHub theme.

<table>
  <tr>
    <td align="center" width="25%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/onboarding-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/onboarding-dark.png">
        <source type="image/webp" srcset="docs/images/onboarding-light.webp">
        <img src="docs/images/onboarding-light.png" alt="First-run setup: pick languages and download a pack" width="220">
      </picture>
      <br><sub>Onboarding and pack download</sub>
    </td>
    <td align="center" width="25%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/settings-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/settings-dark.png">
        <source type="image/webp" srcset="docs/images/settings-light.webp">
        <img src="docs/images/settings-light.png" alt="Settings with profiles, languages and cleanup" width="220">
      </picture>
      <br><sub>Profiles in Settings</sub>
    </td>
    <td align="center" width="25%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/bubble-keyboard-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/bubble-keyboard-dark.png">
        <source type="image/webp" srcset="docs/images/bubble-keyboard-light.webp">
        <img src="docs/images/bubble-keyboard-light.png" alt="The TipVoice droplet floating above a keyboard in a note" width="220">
      </picture>
      <br><sub>Bubble over the keyboard</sub>
    </td>
    <td align="center" width="25%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/history-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/history-dark.png">
        <source type="image/webp" srcset="docs/images/history-light.webp">
        <img src="docs/images/history-light.png" alt="Optional local history of recent dictations" width="220">
      </picture>
      <br><sub>History</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/files-tab-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/files-tab-dark.png">
        <source type="image/webp" srcset="docs/images/files-tab-light.webp">
        <img src="docs/images/files-tab-light.png" alt="Files tab with a Transcribe a recording button and a list of jobs" width="220">
      </picture>
      <br><sub>Files tab</sub>
    </td>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/files-progress-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/files-progress-dark.png">
        <source type="image/webp" srcset="docs/images/files-progress-light.webp">
        <img src="docs/images/files-progress-light.png" alt="A recording being transcribed, with progress, timestamps, and export buttons" width="220">
      </picture>
      <br><sub>Transcription in progress</sub>
    </td>
    <td align="center" width="33%">
      <picture>
        <source media="(prefers-color-scheme: dark)" type="image/webp" srcset="docs/images/files-result-dark.webp">
        <source media="(prefers-color-scheme: dark)" srcset="docs/images/files-result-dark.png">
        <source type="image/webp" srcset="docs/images/files-result-light.webp">
        <img src="docs/images/files-result-light.png" alt="A finished transcript with timestamps and export to TXT, Markdown or Word" width="220">
      </picture>
      <br><sub>Export TXT, Markdown or Word</sub>
    </td>
  </tr>
</table>

## Features

- **Floating droplet** — TipVoice is not a keyboard. Keep the one you already like. The bubble appears only over a real keyboard (on by default), and you tap or hold it to record.
- **On-device recognition** — [tinyasr](https://github.com/dkaraush/tinyasr) is built in. Download a language pack (about 30 to 37 MB) and dictate offline. Audio never leaves the phone.
- **Files tab** — transcribe a recording (a meeting, a lecture or a voice note) on the phone or on your server. It reads m4a, mp3, ogg, wav and more. You can resume a long job, then edit the text and export TXT, Markdown or Word (.docx), with timestamps and right-to-left text handled. You can also share an audio file to TipVoice from a recorder app.
- **Your own server, optional** — point a profile at any OpenAI-compatible `POST {base_url}/v1/audio/transcriptions` endpoint you run. Server fields stay hidden until you pick this engine.
- **Profiles and auto routing** — each profile has its own engine, languages and cleanup, with an on/off switch. Two enabled profiles detect the language and route cleanup to the matching one; one enabled profile locks that language. Switch from Settings, a long-press on the bubble, or the Quick Settings tile.
- **TranscriptGuard** — filters runaway repeats and words in a script outside your selected languages before anything is inserted (on by default).
- **Cleanup, styles and snippets** — optional LLM cleanup via `POST {llm_url}/v1/chat/completions` (falls back to the raw transcript on error or after 3 seconds), writing styles for different apps, a custom dictionary, and snippet expansion.
- **Safe around secrets** — the droplet hides and TipVoice never records, inserts or reads text in password, card, PIN or one-time-code fields.
- **Yours to keep** — optional local history, quiet-speech controls, and export or import of dictionary, snippets, profiles and settings as JSON (secrets excluded unless you opt in). No analytics, telemetry, crash reporters or Google Play services.

## How it works

```mermaid
flowchart LR
  mic["Microphone"] --> vad["Voice activity detection"]
  vad --> engine{"Engine"}
  engine -->|"On this phone"| tiny["tinyasr"]
  engine -->|"Own server"| stt["Your STT server"]
  tiny --> guard["TranscriptGuard"]
  stt --> guard
  guard --> polish["Cleanup, style and snippets"]
  polish --> insert["Insert via Accessibility"]
```

Recordings without enough detected speech (about 0.3 s) are not transcribed, so silence is not turned into invented text. A session limit (default 5:00) caps a long recording. Text is inserted with `ACTION_SET_TEXT`, then a verified clipboard + `ACTION_PASTE` fallback for fields that ignore `SET_TEXT`. If both methods fail, a toast explains what happened. Typing into some web boxes also falls back to pasting; if a page blocks that, you get a “Copied, paste it” notice.

**Basic command mode:** if text is selected when you start recording, the transcript is sent as an instruction to rewrite that selection (requires a cleanup LLM endpoint).

## Supported languages

Recognised on the phone, from downloadable language packs. Pick one or more at first launch; each pack covers a few related languages.

Right-to-left text stays right-to-left. Packs are pinned to a tinyasr commit and checked by SHA-256; you can download, cancel or delete them in Settings. With your own server, any language that server supports works too.

## Install

1. Download the signed APK (`app-release.apk`) from the [latest GitHub Release](https://github.com/armin7270/TipVoice/releases/download/latest/app-release.apk).
2. Sideload it, then walk through first-run setup: choose your languages, download a pack, and grant overlay, accessibility and microphone access. On Android 13+ a sideloaded build may need the “restricted settings” toggle for accessibility; onboarding explains this.
3. Open a text field so a real keyboard — and the droplet — appear. Tap the droplet and speak.

To use a server you run, add a profile and pick **Own server** — it starts disabled and inactive, so on-device dictation is untouched until you enter its URL and save/enable it. If your server errors or times out, dictation retries once on the phone with the matching language pack. Existing server profiles keep working unchanged.

F-Droid metadata lives in `fastlane/`; a store listing is not submitted yet. See [docs/FDROID.md](docs/FDROID.md).

## Build from source

Requirements: **JDK 17** and an Android SDK with **API 35** (minimum SDK 26).

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. CI runs the same tasks and uploads the APK as an artifact. For a manual test plan, see [TESTING.md](TESTING.md).

## Compatible servers

On-device profiles need no server. For an Own server profile, point TipVoice at a server you control that implements the OpenAI-compatible APIs above. In practice that includes stacks such as **Speaches** (faster-whisper) for STT and **Ollama**, or any other OpenAI-compatible chat endpoint, for optional cleanup. The default STT model name is `whisper-large-v3-turbo` and is configurable.

URL rules enforced by the app:

- `https://` is allowed for any host.
- Plain `http://` is allowed only for localhost, RFC1918 LAN ranges, Tailscale `100.64.0.0/10`, `*.ts.net`, and `*.local`. Public hosts must use HTTPS.

You can optionally trust a user-installed CA per profile. Vendor cloud STT SDKs are not supported. Use placeholders such as `https://stt.example.com` in issues and pull requests — never commit real server URLs or keys.

## Privacy

- On-device profiles keep audio on the phone. For Own server profiles, audio and transcripts go only to the URLs you configure.
- The Accessibility Service is limited to inserting text into the focused field and reading the current selection for command mode. It does not read, store or send other screen content.
- API keys and passwords are stored in EncryptedSharedPreferences. Connection-profile exports omit secrets.

## Permissions

| Permission | Why it is needed |
| --- | --- |
| Microphone | Record dictation audio. |
| Display over other apps (overlay) | Show the floating bubble above the app you are typing in. |
| Accessibility | Find the focused text field and insert text, or read the current selection for command mode. No other screen content is used. |
| Notifications / foreground service | Keep the bubble and recorder alive while you dictate. |
| Ignore battery optimizations (requested) | Reduce the chance the system will kill the bubble service. |
| Internet | Download language packs, and reach only the STT and LLM URLs you configure. |

## Documentation

- [SPEC.md](SPEC.md) — product spec and backlog
- [TESTING.md](TESTING.md) — manual test steps
- [CONTRIBUTING.md](CONTRIBUTING.md) — how to build, test and send a pull request
- [SECURITY.md](SECURITY.md) — reporting vulnerabilities
- [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)
- [AGENTS.md](AGENTS.md) — rules for coding agents
- [NOTICE](NOTICE) — attribution for Handy-inspired pipeline design, tinyasr and Silero VAD
- [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md) — dependency license audit
- [docs/DESIGN.md](docs/DESIGN.md) — design notes

## Contributing

Contributions are welcome. Start with [CONTRIBUTING.md](CONTRIBUTING.md) and look for issues labelled [good first issue](https://github.com/PouryaFA81/TipVoice/labels/good%20first%20issue).

## License

TipVoice is free software, released under the [GNU General Public License v3.0 or later](LICENSE) (GPL-3.0-or-later). Versions up to 0.4.0 were released under the MIT License; those releases stay MIT. Third-party notices live in [NOTICE](NOTICE).

## Credits

- [tinyasr](https://github.com/dkaraush/tinyasr) by Dmitry Karaush (GPL-3.0-or-later) — on-device speech recognition, including the downloadable language packs
- [Silero VAD](https://github.com/snakers4/silero-vad) (MIT) — voice activity detection
- [cjpais/Handy](https://github.com/cjpais/Handy) (MIT) — inspiration for the dictation pipeline and prompts; TipVoice is not affiliated
