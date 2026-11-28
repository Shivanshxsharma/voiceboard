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
| Network code (OkHttp), provider presets `providers.json` | `app/src/standard/` only, so the offline APK has none |
| Offline stub for the network layer | `app/src/offline/java/` |
| VoiceBoard unit tests | `app/src/test/java/com/shivansh/`, `app/src/testStandard/java/` (MockWebServer) |

### Edits to HeliBoard's own files (keep this list short)

| File | Change |
|------|--------|
| `app/build.gradle.kts` | app ID `com.shivansh.voiceboard`, minSdk 24, own version, `HELIBOARD_VERSION_CODE`, flavors, provider authorities from app ID, APK name |
| `app/src/main/java/helium314/keyboard/latin/AppUpgrade.kt` | uses `BuildConfig.HELIBOARD_VERSION_CODE` instead of `VERSION_CODE` |
| `app/src/main/java/helium314/keyboard/settings/SettingsContainer.kt` | registers VoiceBoard's About entries |
| `app/src/main/java/helium314/keyboard/settings/screens/AboutScreen.kt` | shows the Credits entry |
| `app/src/main/java/helium314/keyboard/settings/screens/MainSettingsScreen.kt` | "Voice typing" row at the top |
| `app/src/main/java/helium314/keyboard/settings/SettingsNavHost.kt` | registers VoiceBoard's settings screens |
| `app/src/main/java/helium314/keyboard/latin/LatinIME.java` | calls `VoiceBoardIme` on create/destroy, strip setup, start/finish input view, voice key; public `getInputLogic()` |
| `app/src/main/java/helium314/keyboard/latin/InputAttributes.java` | voice key also shows when VoiceBoard dictation is usable in the field |
| `app/src/main/java/helium314/keyboard/keyboard/KeyboardSwitcher.java`, `PopupKeysKeyboardView.java` | voice key enabled for VoiceBoard dictation too |
| `app/build.gradle.kts` (Phase 5) | sherpa-onnx AAR fetched by `fetchSherpaOnnx` (SHA-256 checked, `app/libs/`, not in git); `voiceboard-rules.pro`; `-Pvoiceboard.abi=` |
| `app/src/main/java/helium314/keyboard/keyboard/emoji/EmojiPalettesView.java` | GIF tab in the emoji category strip; hide the GIF panel on category change / close |
| `app/src/main/java/helium314/keyboard/latin/LatinIME.java` (Phase 6) | `onEvent` / `onTextInput`: keys go to the GIF search query while searching |
| `app/src/main/java/helium314/keyboard/latin/ClipboardHistoryManager.kt` | never store sensitive clips, copies from password fields, or clips made in incognito |
| `app/src/main/java/helium314/keyboard/latin/settings/Defaults.kt` | clipboard history kept 60 min by default (HeliBoard: 10) |
| `app/src/main/java/helium314/keyboard/settings/SettingsActivity.kt` | shows VoiceBoard's first-run steps after HeliBoard's setup wizard |
| `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` | VoiceBoard colour themes listed first and resolved before user themes |
| `app/src/main/java/helium314/keyboard/latin/settings/Defaults.kt` (design) | Rounded style, key borders on, Graphite light / Graphite as default day / night themes |
| `app/src/main/java/helium314/keyboard/latin/utils/Theme.kt` | settings app uses `VoiceBoardBrandTheme` (Graphite and lime) instead of dynamic colours |
| `README.md` | VoiceBoard's own README; HeliBoard's is kept as `HELIBOARD.md` |
| `gradle.properties` | Gradle heap 1 GB → 3 GB (R8 runs out of memory with Tink + OkHttp) |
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

### Release builds and signing

Gradle has no release signing config on purpose: no key or password ever goes into the repo.

```powershell
./gradlew assembleStandardRelease assembleOfflineRelease -Pvoiceboard.abi=arm64-v8a   # phone builds
./gradlew assembleStandardRelease                                                      # universal (all ABIs)
```

Copy the unsigned APKs to `dist/release/` as `VoiceBoard-<version>[-universal]-unsigned.apk` and
`VoiceBoard-Offline-<version>-unsigned.apk`, then run `tools/voiceboard/sign-release.ps1` yourself. On the first run
it creates the release key (`D:\Android\keys\voiceboard-release.jks`, RSA 4096, alias `voiceboard`) with `keytool`,
asking for the password in your terminal; after that it only asks for the password and signs with `apksigner`
(v1 + v2 + v3). **Back up the keystore and its password.** Every future update must be signed with the same key, or
Android refuses to install it over the old version.

## Tests

```powershell
./gradlew testStandardDebugUnitTest --tests "com.shivansh.*"
./gradlew testOfflineDebugUnitTest --tests "com.shivansh.*"
```

HeliBoard's own Robolectric tests need Java 21 (Robolectric sandbox for SDK 36).

## Storage and privacy notes

- API keys: `SecretStore` (Tink AES-256-GCM, keyset wrapped by an Android Keystore key), DataStore file
  `voiceboard_secrets` in credential-encrypted storage. Never logged; the UI only gets masked keys.
- Provider settings and routing: DataStore `voiceboard_settings` (not part of HeliBoard's backup/restore).
- Backups: `allowBackup=false` and `vb_data_extraction_rules.xml` (no cloud backup; device-to-device transfer
  never includes the keys or their keyset).
- Provider defaults in `providers.json` were checked against the providers' docs on the `verified` date.

## Provider layer

- `ai/Providers.kt`: `SttProvider`, `LlmProvider`, `SinglePassProvider`, `ProviderFactory` (no network deps).
- `net/` (standard only): one `OpenAiCompatibleSttProvider` (multipart `/audio/transcriptions`; vocabulary as
  Whisper `prompt` or Mistral's repeated `context_bias`), one `OpenAiCompatibleLlmProvider`, and
  `GeminiAudioProvider` (audio as `input_audio` in chat; also single-pass transcribe + clean).
- `requestExtras` in `providers.json` turn "thinking" off for speed; a 400 retries once without them.
- `FallbackChain` + `VoiceEngine`: primary, then the user's order, any error moves on; with fallback off,
  only the primary is ever used. Cleanup failing everywhere still returns the raw transcript.
- STT calls use a 60 s timeout (uploads); everything else 30 s.

## Dictation in the keyboard

- `ime/VoiceBoardIme`: the only entry point HeliBoard calls. Adds a mic button at the left of the suggestion
  strip and a `DictationBar` overlay (recording / working / Undo + Raw / messages) to `SuggestionStripView`.
  The voice key (layout or toolbar) starts VoiceBoard dictation; if dictation isn't set up and another voice
  IME is installed, HeliBoard's old behaviour (switch to it) still applies.
- `ime/DictationController`: record → `VoiceEngine` → insert via HeliBoard's `RichInputConnection`.
  Text is only inserted into the field the dictation started in; leaving the keyboard cancels.
- `audio/`: `VoiceRecorder` (AudioRecord 16 kHz mono, in memory only, wiped after the request),
  `EnergyVad` (auto-stop on silence, trims silence), `Wav`.
- `ime/FieldRules`: no cloud voice in password fields or fields with `IME_FLAG_NO_PERSONALIZED_LEARNING`.
- `ime/MicPermissionActivity`: transparent; asks for RECORD_AUDIO on the keyboard's behalf.
- Timings (numbers only) are kept on the phone: Voice typing › Recent timings.

## On-device voice (Phase 5)

- Engine: sherpa-onnx 2.0.3 (`static-link-onnxruntime` AAR) with Whisper tiny/base/small int8 models,
  pinned to Hugging Face revisions and SHA-256 (`ondevice/OnDeviceModels`). Models are never bundled.
- `ondevice/ModelStore`: download with progress and HTTP Range resume (standard flavor), or import the files
  with the system file picker (offline flavor, which has no INTERNET permission). Files are matched by SHA-256.
- `ondevice/OnDeviceStt`: loads the recognizer once (preloaded while the user speaks), splits audio longer
  than 28 s at the quietest moment (Whisper hears 30 s at a time).
- `ondevice/RuleCleanup`: fillers, "no wait" corrections, spoken punctuation, stutters, capitals.
- `ondevice/Transliterate`: Devanagari → Hinglish Roman with Hindi schwa deletion.
- Private fields: only on-device + rules, only if "Voice in password and private fields" is on (off by default).
- Small builds for testing: `./gradlew assembleStandardDebug -Pvoiceboard.abi=arm64-v8a`.

## GIFs and clipboard (Phase 6)

- GIF tab (standard flavor only): `gif/GiphyGifs` + `GifViews` (panel inside the emoji palette, search bar in the
  strip, keys captured while searching), `GiphyApi` (v1 trending/search, user's key, rating, no analytics),
  Coil 3 for previews (40 MB disk cache), GIFs sent with `commitContent` through a FileProvider
  (`${applicationId}.gifprovider`, cache/gifs, deleted after a day). Apps that don't accept GIFs get the link copied.
  "Powered by GIPHY" is shown in the panel and settings (GIPHY's terms; results are never reordered or mixed).
- GIPHY key: Voice typing › Other services › GIPHY (stored in `SecretStore` as `giphy`).
- Clipboard: `clipboard/ClipboardRules` (sensitive flag, password fields, incognito); expired clips are also
  cleared when the keyboard opens; pinned clips never expire. History stays on the phone (no sync).

## Onboarding, privacy, polish (Phase 7)

- `settings/Onboarding`: after HeliBoard's wizard (enable + select keyboard), once: voice mode (Groq quick start,
  or download Whisper Tiny / import on the offline build) and optional extras (Hinglish/Hindi dictionaries,
  gesture library FAQ, GIPHY key). Done flag in SharedPreferences `voiceboard_onboarding`.
- `settings/PrivacyScreen`: what goes where, provider privacy links; optional history switch.
- `ai/DictationHistory`: last 20 dictations, one encrypted blob in `SecretStore` (`blob:` prefix, not listed with
  keys), off by default, wiped when switched off, never for private fields or voice edits.
- Per-app style: `DictationPrefs.perAppStyles`; apps listed via a `<queries>` launcher intent (no QUERY_ALL_PACKAGES).
- `ai/SettingsBackup`: JSON export/import of VoiceBoard settings; API keys only with explicit opt-in + warning.

## Design (v0.2)

- Brand: Graphite and lime (`theme/BrandTheme.kt`: black/graphite surfaces, lime #C6F432 accent, olive #3F5A00 on
  light), Space Grotesk headings (`res/font`, OFL in `tools/voiceboard/fonts`), setup wizard colours in
  `res/values*/vb_colors.xml`.
- Keyboard themes: `theme/VoiceBoardThemes.kt` (Graphite, Graphite light, Ink, Paper).
- Theme picker: `settings/ThemePickerScreen.kt` (previews drawn from each theme's colours).
- Cleanup quality presets: `CleanupQuality` + curated `models` per provider in `providers.json`.
- README art: `art/readme/*.png` (emulator screenshots), banner from `tools/voiceboard/render_readme_banner.py`.

## Icons

Voice UI icons are Lucide (ISC). Sources in `tools/voiceboard/lucide/`; regenerate the vector drawables with
`python tools/voiceboard/lucide_to_vector.py` (it also normalises compact SVG arc flags for Android).

## Icon

Vector sources are in `app/src/voiceboard/res/drawable/`. The PNGs for Android 7.x come from
`python tools/voiceboard/render_icon_pngs.py` (needs Pillow), which also writes `art/voiceboard_icon_512.png`.
