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
| `app/src/debug*/res/values/strings.xml` | "HeliBoard debug" → "Vboard debug" |
| `app/src/main/java/helium314/keyboard/latin/settings/Defaults.kt` (v1.1) | toolbar auto show / auto hide on (Gboard-style tools when idle, suggestions while typing) |
| `app/src/main/java/helium314/keyboard/latin/utils/ToolbarUtils.kt` | default toolbar keys Emoji, Clipboard, Settings (no Voice key: the mic sits at the right end of the strip) |
| `app/src/main/java/helium314/keyboard/keyboard/internal/KeyboardIconsSet.kt` | rounded style: toolbar expand key is a grid icon |
| `app/src/main/java/helium314/keyboard/latin/utils/Icons.kt` | thinner, muted next-screen chevron |
| `app/src/main/java/helium314/keyboard/settings/preferences/Preference.kt` | rows as rounded cards, `PreferenceGroup`, icon tiles, category titles without dividers |
| `app/src/main/java/helium314/keyboard/settings/SearchScreen.kt` | groups the rows between category titles into one card; top bar uses the page colour |
| `app/src/main/java/helium314/keyboard/settings/screens/MainSettingsScreen.kt` (v1.1) | rows wrapped in three `PreferenceGroup`s |
| `app/src/main/java/helium314/keyboard/settings/SettingsActivity.kt` (v1.1) | opens a screen named in the `vboard_open_screen` extra (keyboard's Theme button, mic before setup) |
| `app/src/main/java/helium314/keyboard/latin/common/Colors.kt` (v1.2) | `selectAndColorDrawable` asks `KeyboardStyles.keyBackground` first (Apple-style key backgrounds) |
| `app/src/main/java/helium314/keyboard/keyboard/KeyboardTheme.kt` (v1.2) | `getColorsForCurrentTheme` loads the keyboard style |
| `app/src/main/java/helium314/keyboard/latin/suggestions/SuggestionStripView.kt` | `setToolbarVisibility` fades the toolbar / suggestions in when they swap (`StripMotion`) |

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

VoiceBoard is shared as a sideloaded APK, so release builds are signed with this machine's Android debug key
(`signingConfig = debug` in `app/build.gradle.kts`). They are still real release builds (R8, not debuggable,
app ID `com.shivansh.voiceboard`, label "VoiceBoard").

```powershell
./gradlew assembleStandardRelease -Pvoiceboard.abi=arm64-v8a   # the APK on GitHub Releases
./gradlew assembleOfflineRelease -Pvoiceboard.abi=arm64-v8a    # no-internet build
./gradlew assembleStandardRelease                              # universal (all ABIs)
```

Build releases on the same machine (same debug key), or Android won't install an update over the previous one.
Before a Play Store release, switch to a proper release keystore.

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

## Design (v1.1): Vboard

- Name: **Vboard** in everything users see (strings via `tools/voiceboard/rebrand_strings.py`); package names and
  the app ID stay `com.shivansh.voiceboard` so updates install over 1.0.0.
- Keyboard strip, Gboard-style: grid key left (`KeyboardIconsSet` rounded `NAME_TOOLBAR_KEY` → `vb_ic_grid`), tools
  when idle and suggestions while typing (`Defaults` auto show / auto hide toolbar = true), default tools Emoji,
  Clipboard, Settings (`ToolbarUtils.defaultToolbarPref`) plus GIF and Theme buttons that `VoiceBoardIme` adds, and
  the mic as the strip's last child (top right). The toolbar container gets weight 1 so the mic keeps its room.
  The mic shows before setup too; tapping it then opens Voice typing (`settings/OpenScreen.kt`, extra
  `vboard_open_screen`, also used by the Theme button).
- Settings: rows are rounded cards (`Preference`), grouped by `PreferenceGroup` (24 dp outer corners, 2 dp gaps);
  `SearchSettingsScreen` groups the rows between category titles automatically, other screens wrap them by hand.
  Icons sit in a 40 dp tile tinted with the primary colour. Category titles are small accent labels.

## Styles and motion (v1.2)

- **Keyboard styles** (`theme/KeyboardStyles.kt`, pref `vb_keyboard_style`, picked at the top of the Theme screen):
  *Gboard* (HeliBoard's Rounded keys, tools above the keys, Gboard light / dark colours sampled from Gboard) and
  *Apple* (6 dp keys with a bottom shadow from `vb_key_apple_shape.xml`, "space" on the space bar, no key hints,
  grey return key, tools only behind the grid key, Apple light / dark colours). Picking a style writes those
  HeliBoard prefs and the style's own day / night colours; any colour theme can be chosen afterwards. The Apple key
  drawable is tinted with MULTIPLY like HeliBoard's, so its grey shadow layer becomes a darker shade of the key.
- **Dictation bar** (`ime/DictationBar.kt`): a frame-synced wave (`WaveView`) replaces the scrolling meter. It eases
  towards the voice level (quick rise, slow fall, frame-rate independent), is tallest in the middle and fades to the
  edges, breathes slightly in silence, and turns into a calm travelling wave while transcribing / cleaning up.
  State changes use one `TransitionSet` (fade + bounds, 180 ms, `VB_EASE`); the bar slides up over the suggestions
  and fades them out; the status text crossfades; the timer only redraws once a second.
- **Strip**: the mic is a round button in the key colour (Gboard) or a plain icon (Apple) and springs back on
  release; toolbar and suggestions crossfade when they swap, with the tool buttons rising in one after another.

## Icons

Hugeicons Stroke Rounded, free set (MIT, `tools/voiceboard/hugeicons/LICENSE`). The SVG sources are in
`tools/voiceboard/hugeicons/`; `python tools/voiceboard/hugeicons_to_vector.py` regenerates the drawables (add
`--extract path/to/icons.json` from npm `@iconify-json/hugeicons` to pull new ones). Drawables with HeliBoard names
(`ic_settings_*`, `sym_keyboard_*_rounded`, ...) replace HeliBoard's icons through the resource overlay.

## App icon

A "V" made of five voice bars, lime on black. Since v1.2 the bars sit on an even 11-unit pitch and shorten towards
the centre (tops step 13 units, bottoms 7), so the V tapers to its point and stays inside the adaptive-icon safe
zone. `python tools/voiceboard/render_icon.py` (needs Pillow) writes the adaptive foreground and monochrome layers,
the Android 7.x PNGs and `art/vboard_icon_512.png` from that one geometry; the README banner reuses it.
