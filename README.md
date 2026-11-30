<div align="center">

<img src="art/readme/hero.png" alt="Vboard: speak, and it types clean, punctuated text" width="100%">

<br>

**A private Android keyboard with AI voice typing.**<br>
Speak naturally and get clean, punctuated text, using your own API keys or entirely on your phone.

<br>

<a href="https://github.com/Shivanshxsharma/voiceboard/releases"><img src="https://img.shields.io/github/v/release/Shivanshxsharma/voiceboard?include_prereleases&style=for-the-badge&label=Download&labelColor=000000&color=C6F432" alt="Download"></a>
&nbsp;
<img src="https://img.shields.io/badge/Android-7.0%2B-1C1C1E?style=for-the-badge&labelColor=000000" alt="Android 7.0+">
&nbsp;
<img src="https://img.shields.io/badge/trackers-none-1C1C1E?style=for-the-badge&labelColor=000000" alt="No trackers">
&nbsp;
<img src="https://img.shields.io/badge/license-GPL--3.0-1C1C1E?style=for-the-badge&labelColor=000000" alt="GPL-3.0">

</div>

<br>

## Why Vboard

Most voice typing sends your voice to one company and gives you back raw words. Vboard is a full keyboard
(based on the excellent [HeliBoard](https://github.com/HeliBorg/HeliBoard)) with dictation that **cleans up as you
speak**: filler words gone, self-corrections applied, punctuation in place, formatted for the app you're in. You pick
who hears your voice: a provider you hold the key for, or nobody at all.

> *"um so like I'll reach at 5, no wait, 6 pm"* &nbsp;→&nbsp; **I'll reach at 6 pm.**
>
> *"yaar kal meeting hai na toh I'll be late"* &nbsp;→&nbsp; **Yaar, kal meeting hai na, toh I'll be late.**

<br>

<table>
  <tr>
    <td align="center" width="25%"><img src="art/readme/keyboard.png" alt="Keyboard"><br><sub><b>Rounded, Gboard-style keys</b></sub></td>
    <td align="center" width="25%"><img src="art/readme/themes.png" alt="Theme picker"><br><sub><b>Gboard or Apple style, any theme</b></sub></td>
    <td align="center" width="25%"><img src="art/readme/voice.png" alt="Voice typing settings"><br><sub><b>Pick providers and quality</b></sub></td>
    <td align="center" width="25%"><img src="art/readme/settings.png" alt="Settings"><br><sub><b>Everything in one place</b></sub></td>
  </tr>
</table>

<br>

## Features

| | |
|---|---|
| **🎙️ AI dictation** | Tap the mic at the top right of the keyboard, speak, done. Auto-stops on silence, with Undo and Raw chips after every insert. |
| **✨ Cleanup that sounds like you** | Removes fillers (um, like, matlab), applies "no wait" corrections, adds punctuation. Styles: Clean, Formal, Casual, Bullets, Verbatim, and a style per app. |
| **🔑 Your own keys** | Groq, Google Gemini, Mistral, Z.ai GLM, NVIDIA Nemotron, or any OpenAI-compatible API. Keys are encrypted with Android's hardware keystore. |
| **⚡ Fast, Balanced, Best** | One switch picks the cleanup model for every provider you've set up, with automatic fallback if one fails. |
| **🔒 On-device mode** | Whisper running on your phone through sherpa-onnx. Works in airplane mode. The *Offline* build has no internet permission at all. |
| **🇮🇳 Hinglish first** | Keeps Hindi + English mixed, in Roman script or Devanagari. Your custom vocabulary (names, places, acronyms) is spelled right. |
| **🎨 Feels like home** | One tap makes it look like **Gboard** or like **Apple's keyboard**, with their colours, and every theme still works on top. Graphite and lime design, Ink and Paper themes, a theme picker with live previews. Smooth, quick motion for the voice bar and the toolbar. |
| **😀 Everything else** | Suggestions, autocorrect, emoji search, a GIF tab (GIPHY), clipboard history, one-handed and floating modes, 100+ languages. |

<br>

## Privacy at a glance

- **What you type never leaves your phone.** Suggestions, learned words and clipboard history stay local.
- **Your voice is only recorded after you tap the mic**, kept in memory, and wiped as soon as the request is done.
- **No Vboard server, no account, no analytics, no ads.**
- **No cloud voice in password or incognito fields.** On-device only, and only if you allow it.
- **API keys** are encrypted on the phone, never shown in full again, never logged and never backed up.

Read the full [privacy notes](VOICEBOARD.md#storage-and-privacy-notes).

<br>

## Get started

1. Download the latest APK from [Releases](https://github.com/Shivanshxsharma/voiceboard/releases) and install it.
2. Open Vboard and follow the setup: enable the keyboard, then pick **Cloud** (paste a free [Groq key](https://console.groq.com/keys)) or **Private** (download a speech model).
3. Tap the 🎙️ at the top right of the keyboard anywhere you type.

| Build | For |
|---|---|
| `Vboard-*.apk` | Everything: cloud voice with your keys, on-device voice, GIFs |
| `Vboard-Offline-*.apk` | No internet permission at all. On-device voice only |

<br>

## Build from source

Requires JDK 17+, the Android SDK (platform 37) and NDK `28.0.13004108`.

```bash
git clone https://github.com/Shivanshxsharma/voiceboard.git
cd voiceboard
./gradlew assembleStandardDebug                          # full build
./gradlew assembleOfflineDebug                           # no-internet build
./gradlew assembleStandardDebug -Pvoiceboard.abi=arm64-v8a   # smaller, one ABI
```

The on-device speech library (sherpa-onnx) is downloaded by Gradle and checked against its published SHA-256.
How the fork is organised, and how to merge HeliBoard updates, is in [VOICEBOARD.md](VOICEBOARD.md).

<br>

## Credits

Vboard is a fork of **[HeliBoard](https://github.com/HeliBorg/HeliBoard)** ([original README](HELIBOARD.md)),
which builds on OpenBoard and the Android Open Source Project's LatinIME. Thank you to everyone who built them.

On-device speech: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) with OpenAI Whisper models (MIT).
Icons: [Hugeicons](https://hugeicons.com) free set (MIT). Typeface: [Space Grotesk](https://github.com/floriankarsten/space-grotesk) (OFL).
GIFs: Powered by GIPHY.

**License:** [GPL-3.0](LICENSE), same as HeliBoard.
