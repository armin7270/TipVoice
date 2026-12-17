# Contributing to TipVoice

Thanks for helping. TipVoice is an Android dictation app (Kotlin, Jetpack Compose) that sends audio only to a speech-to-text server you run.

## Build and test

Requirements: JDK 17 and the Android SDK (API 35). Set `sdk.dir` in `local.properties` or `ANDROID_HOME`.

```bash
./gradlew testDebugUnitTest   # unit tests
./gradlew assembleDebug       # debug APK in app/build/outputs/apk/debug/
```

For manual device testing, follow [TESTING.md](TESTING.md).

## Style

- Kotlin only. No cloud SDKs, analytics or Firebase.
- Follow the existing code style and the design notes in [docs/DESIGN.md](docs/DESIGN.md).
- The Accessibility Service may only insert text into the focused field and read the selection. It must never read, store or send other screen content.
- Never commit secrets, real server URLs, API keys or personal data. Use placeholders such as `https://stt.example.com`.
- Add or update unit tests for logic changes, and update TESTING.md when user-visible behaviour changes.

## Pull request flow

1. Open or comment on an issue first for anything bigger than a small fix. Look for `good first issue`.
2. Fork, then branch from `main` (`feat/...`, `fix/...`).
3. Keep PRs small and focused. Fill in the PR template.
4. CI (`build-and-test`) must pass. `main` is protected and PRs are squash-merged.

## Sign-off (DCO)

Sign off each commit to certify you wrote it or have the right to submit it under the GPL-3.0-or-later license ([developercertificate.org](https://developercertificate.org/)):

```bash
git commit -s -m "fix: describe the change"
```

## Conduct and security

Be kind: see [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md). Report vulnerabilities privately as described in [SECURITY.md](SECURITY.md).
