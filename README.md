<p align="center"><img src=".github/icon.png" width="128" alt="Avragram"></p>

<h1 align="center">Avragram</h1>

<p align="center">An unofficial Telegram client for <b>Android</b> and <b>iPhone</b>: deleted messages, a voice changer, online games, themes and a lot of customization.</p>

## What it is built on

| Platform | Based on | Upstream |
|---|---|---|
| **Android** | **[exteraGram](https://github.com/exteraSquad/exteraGram)**, a fork of the official [Telegram for Android](https://github.com/DrKLO/Telegram) | Java / Kotlin, the source is this repository |
| **iPhone** | **[Swiftgram](https://github.com/Swiftgram/Telegram-iOS)**, a fork of the official [Telegram for iOS](https://github.com/TelegramMessenger/Telegram-iOS) | Swift; this repository keeps only Avragram's changes in [`iPhone-version/`](iPhone-version) |

Avragram is not an official Telegram, exteraGram or Swiftgram app. Both versions use their own Telegram API id and talk to each other: online games, the trusted pair and the 🅰 badge work between Android and iPhone.

## Download

Every release has all files: **[Releases](../../releases/latest)**.

| Device | File |
|---|---|
| Android, modern phones (arm64-v8a) | `Avragram-arm64.apk` |
| Android, older 32-bit devices (armeabi-v7a) | `Avragram-armv7.apk` |
| Android 6 (32-bit) | `Avragram-android6.apk` |
| iPhone (iOS 17 or newer) | `Avragram-iOS.ipa` |

- **Android:** the arm64 and armv7 builds need Android 7.0 or newer. The app updates itself: Settings → Updates.
- **iPhone:** install the IPA with [SideStore](https://sidestore.io) or AltStore with your own free Apple ID, step by step in [`iPhone-version/README.md`](iPhone-version/README.md#installing-on-an-iphone). The app tells you when a new IPA is out.

## Features

✅ available · — not yet on this platform

### Chats and privacy

| | Android | iPhone |
|---|:-:|:-:|
| **Deleted messages** stay in the chat, marked as deleted | ✅ | ✅ |
| **Mute and "Said behind your back"**: a muted person's new messages are deleted for both of you as soon as they arrive, a private copy stays on your phone | ✅ | ✅ |
| **🅰 badge** next to people who also use Avragram | ✅ | ✅ |
| **Trusted pair**: two friends who both agreed (the friend types a code you tell them) see which chat the other one has open, whom they are typing to, and get a notice when one forwards the other's messages. Either side turns it off at once and the other one is notified | ✅ | ✅ |
| Trusted pair: a notice when your partner comes online or goes offline | — | ✅ |
| **View-once media** saved to the gallery, screenshots allowed | ✅ | — |
| **Speech to text** for voice messages and round videos, offline without Premium | ✅ | — |
| **Now playing**: your current track in your bio, the other person's track in the chat header | ✅ | — |
| **Spam**: repeat a message N times with an interval | ✅ | ✅ |
| **Calculator** and `/calc` expressions in messages | ✅ | ✅ |
| **Chat long-press menu** with Avragram actions (spam, voice changer, challenge to a game) | — | ✅ |

### Voice and calls

| | Android | iPhone |
|---|:-:|:-:|
| **Voice changer** for voice messages (bass, helium, robot, echo, radio, demon and more, plus pitch) | ✅ | ✅ |
| Voice changer for round videos and calls, set per chat | ✅ | — |
| **Soundpad**: 12 sounds plus your own, heard by the other side in a call | ✅ | ✅ |
| **Rap Lab**: a rap studio inside a voice call with beats, a prompter, voice effects, an offline judge and a recording | ✅ | — |
| **Message sounds**: 15 own sent / received sounds (soft, 8-bit, melodic, theme sounds) or your own audio file, per theme | — | ✅ |

### Games

All online games run through your private chat as hidden messages and work between Android and iPhone.

| | Android | iPhone |
|---|:-:|:-:|
| **AvraChess**: bot, two players on one phone, online with Elo ratings and time controls, game review with move grades, board and piece sets | ✅ (Stockfish 11, 8 levels) | ✅ (own engine, 4 levels) |
| **Draughts** (Russian rules): bot on five levels, two players, online, rated or friendly | ✅ | ✅ |
| **Sea battle**: bot and online, with a check that nobody moved their ships | ✅ | ✅ |
| Arcade: Avra48 (2048), snake, blocks, runner, bird and more | ✅ | ✅ |
| Chat and sticker buttons inside online games | ✅ | — |

### Look

| | Android | iPhone |
|---|:-:|:-:|
| **Themes**: B Glass, Air, Obsidian, Signal, Neon Sunset, Sakura, Ocean, Matrix, Gothic, Neon Miami and more | ✅ | ✅ |
| **Anime** theme with a shuffle of your own wallpapers | — | ✅ |
| Styles that also change the shape of the interface (B Glass, Air…) | ✅ | — |
| **20 bundled fonts** | ✅ | ✅ |
| **A font per part of the interface** (titles, messages, chat list, menus, time) set in each theme's ⚙︎ with a live preview | — | ✅ |
| **Theme animations**: how messages appear, live chat backgrounds (candles, petals, neon, snow, stars, digital rain), opening a chat, the send button | — | ✅ |
| **Live wallpapers** from your MP4 (dim, blur, speed) and a **wallpaper shuffle** of your photos (double tap or timer), paused in Low Power Mode | — | ✅ |
| **Launch video**: Avragram videos, your own video or photo, tap to skip | ✅ | ✅ |
| Launch video: a shuffle of several of your own videos | — | ✅ |
| **13 app icons** with a paper plane | ✅ | — |
| **exteraGram plugins** (Python) | ✅ | — |
| Interface in Russian and English, following the app language | ✅ | ✅ |

## Authors

- [@mangofag](https://t.me/mangofag)
- [@obijenniy_baka](https://t.me/obijenniy_baka)

Report problems on Android in Settings → Report a problem, or open an issue here. Mention the version, the platform, the theme and the steps to reproduce. Do not send chats, phone numbers or keys.

## License

Avragram is distributed under the **GNU GPL v3**. The Android version keeps exteraGram's additional terms; the iPhone version follows Swiftgram's and Telegram's GPL license.

## Building from source

**Android**

1. `git clone --recursive` this repository.
2. Create an `API_KEYS` file in the root with your own `APP_ID` and `APP_HASH` from https://my.telegram.org and the passwords of your keystore. The file is not part of the repository.
3. `./gradlew :TMessagesProj:assembleFullArm64Release` or `assembleFullArmv7Release`.

**iPhone:** see [`iPhone-version/README.md`](iPhone-version/README.md). The IPA is built by GitHub Actions on macOS (Actions → Avragram iOS → Run workflow).

## Third-party components

- **[Stockfish 11](https://github.com/official-stockfish/Stockfish/tree/sf_11)** (GNU GPL v3), Android only, shipped unmodified as `TMessagesProj/jniLibs/<abi>/libstockfish.so`. Rebuild it with `Tools/stockfish/build.sh <path to Stockfish sf_11/src>` and the Android NDK.
- Bundled fonts are licensed under the SIL Open Font License 1.1: Manrope, Inter, Unbounded, Golos Text, Onest, JetBrains Mono, Rubik, Montserrat, Nunito, Comfortaa, Exo 2, Oswald, Raleway, Lora, Playfair Display, Caveat, Press Start 2P, Kurale, Ruslan Display (© Oleg Snarsky, Denis Masharov, Vladimir Rabdu), Russo One (© Jovanny Lemonad). Ruslan Display and Russo One are included unmodified.
- The iPhone version's message sounds, icons and status-bar badge are Avragram's own (synthesized or drawn by the scripts in `iPhone-version/tools`).
