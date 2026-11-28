# VoiceBoard fork notes

VoiceBoard is a fork of [HeliBoard](https://github.com/HeliBorg/HeliBoard) (GPL-3.0), currently based on
**HeliBoard v4.2**. This file explains how the fork is laid out so HeliBoard updates can be merged easily.
(HeliBoard's own `README.md` is left as it is. VoiceBoard's README comes in a later phase.)

## Branches and remotes

- `upstream` remote = `https://github.com/HeliBorg/HeliBoard.git`
- `voiceboard` branch = our work, started from tag `v4.2`

## Where VoiceBoard's changes live

| What | Where |
|------|-------|
| New Kotlin code | `app/src/main/java/com/shivansh/voiceboard/` |
| Branding, icon, VoiceBoard strings | `app/src/voiceboard/res/` (added to every flavor; flavor resources override `main`) |
| `standard` flavor (INTERNET permission, backups off, name "VoiceBoard") | `app/src/standard/` |
| `offline` flavor (network permissions removed, backups off, name "VoiceBoard Offline") | `app/src/offline/` |
| Helper scripts | `tools/voiceboard/` |

### Edits to HeliBoard's own files (keep this list short)

| File | Change |
|------|--------|
| `app/build.gradle.kts` | app ID `com.shivansh.voiceboard`, minSdk 24, own version, `HELIBOARD_VERSION_CODE`, flavors, provider authorities from app ID, APK name |
| `app/src/main/java/helium314/keyboard/latin/AppUpgrade.kt` | uses `BuildConfig.HELIBOARD_VERSION_CODE` instead of `VERSION_CODE` |
| `app/src/main/java/helium314/keyboard/settings/SettingsContainer.kt` | registers VoiceBoard's About entries |
| `app/src/main/java/helium314/keyboard/settings/screens/AboutScreen.kt` | shows the Credits entry |
| `app/src/main/res/values/gesture_data.xml` | provider authority removed (now generated from the app ID) |
| `app/src/main/res/values/clip_provider.xml`, `app/src/debug*/res/values/{clip_provider,gesture_data}.xml` | deleted (authorities generated from the app ID) |
| `app/src/debug*/res/values/strings.xml` | "HeliBoard debug" → "VoiceBoard debug" |

Every in-code edit is marked with a `// VoiceBoard` comment.

## Merging a HeliBoard update

```powershell
git fetch upstream --tags
git merge v4.3   # or whichever release tag
```

Then:
1. Set `HELIBOARD_VERSION_CODE` / `HELIBOARD_VERSION_NAME` in `app/build.gradle.kts` to the new HeliBoard values.
2. Regenerate the branded strings: `python tools/voiceboard/rebrand_strings.py`.
3. `./gradlew assembleDebug` and test.

## Build

Needs JDK 17+, Android SDK (platform 37) and NDK `28.0.13004108` (HeliBoard's native dictionary code).

```powershell
./gradlew assembleStandardDebug   # app/build/outputs/apk/standard/debug/
./gradlew assembleOfflineDebug    # app/build/outputs/apk/offline/debug/
```

App IDs: `com.shivansh.voiceboard` (standard), `com.shivansh.voiceboard.offline`; debug builds add `.debug`.
They can all be installed next to each other and next to stock HeliBoard.

## Icon

Vector sources are in `app/src/voiceboard/res/drawable/`. The PNGs for Android 7.x come from
`python tools/voiceboard/render_icon_pngs.py` (needs Pillow), which also writes `art/voiceboard_icon_512.png`.
