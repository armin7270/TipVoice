# F-Droid and IzzyOnDroid readiness

Status: **ready to submit, not yet submitted.** Nothing here has been sent to F-Droid or IzzyOnDroid.

## Checklist

| Requirement | Status |
|---|---|
| Open-source license | GPL-3.0-or-later, see [LICENSE](../LICENSE) and [NOTICE](../NOTICE) |
| No proprietary dependencies | Yes. Runtime dependencies are AndroidX, Jetpack Compose, Material, OkHttp, kotlinx (all Apache-2.0) and `androidx.security:security-crypto` (pulls Tink and Gson, Apache-2.0). No Google Play Services, Firebase, ads or analytics SDKs |
| No tracking or network calls of its own | Yes. The app only contacts the speech and LLM servers the user configures |
| Fastlane metadata | [`fastlane/metadata/android/en-US`](../fastlane/metadata/android/en-US): title, short and full description, changelogs named after the versionCode, phone screenshots |
| Dependency metadata blocks | Removed from the APK and AAB (`dependenciesInfo` in `app/build.gradle.kts`), as F-Droid and reproducible builds require |
| Source build without secrets | `./gradlew assembleRelease` works without signing secrets and produces an unsigned APK |
| Version | `tipvoice.versionName` and `tipvoice.versionCode` in `gradle.properties`; a tag `vX.Y.Z` yields versionCode `X*10000 + Y*100 + Z` |

## Anti-features to declare

- **NonFreeNet**: none. The app talks only to servers chosen by the user.
- **NonFreeAssets, NonFreeDep, Tracking, Ads**: none.
- The app asks for sensitive permissions (overlay, microphone, accessibility). The accessibility service is limited to inserting text and reading the selection, which the descriptions explain.

## Reproducible build notes

- JDK 17, Android SDK platform 35, build-tools as resolved by AGP; Gradle wrapper pinned in `gradle/wrapper`.
- Build from a tag: `git checkout v0.3.0 && ./gradlew assembleRelease`. The version comes from `gradle.properties` unless `GITHUB_REF_NAME` is a `vX.Y.Z` tag.
- Release APKs on GitHub are signed with the maintainer's key. For F-Droid to publish the maintainer-signed APK, use `Binaries:` and `AllowedAPKSigningKeys` in the F-Droid recipe once a reproducible match is confirmed. Until then F-Droid signs its own build, and updates will not install over the GitHub APK (uninstall first).
- Things that can break reproducibility: embedded dependency info (disabled), timestamps in resources (AGP normalises these), and Kotlin compiler non-determinism. Verify with `diffoscope` against the GitHub release before enabling `Binaries:`.

## Draft F-Droid recipe

For a merge request to [fdroiddata](https://gitlab.com/fdroid/fdroiddata) as `metadata/ir.tipstopnetwork.tipvoice.yml`. Review before use.

```yaml
Categories:
  - Writing
  - Multimedia
License: GPL-3.0-or-later
WebSite: https://pouryafa81.github.io/TipVoice/
SourceCode: https://github.com/PouryaFA81/TipVoice
IssueTracker: https://github.com/PouryaFA81/TipVoice/issues
Changelog: https://github.com/PouryaFA81/TipVoice/releases

AutoName: TipVoice

RepoType: git
Repo: https://github.com/PouryaFA81/TipVoice.git

Builds:
  - versionName: 0.3.0
    versionCode: 300
    commit: v0.3.0
    subdir: app
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags ^v[0-9.]+$
CurrentVersion: 0.3.0
CurrentVersionCode: 300
```

## IzzyOnDroid

IzzyOnDroid takes the signed APK from GitHub Releases. Open an issue or merge request at [gitlab.com/IzzyOnDroid/repo](https://gitlab.com/IzzyOnDroid/repo) with the repository URL, once the maintainer decides to submit.

## Maintainer decisions before submitting

1. Whether to let F-Droid sign its own builds (simplest) or pursue a reproducible match for the maintainer key.
2. Whether to add a 512x512 `icon.png` and a feature graphic to the fastlane folder (the launcher icon is used otherwise).
3. Persian store metadata (`fastlane/metadata/android/fa`) if wanted.
