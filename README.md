<p align="center"><img src=".github/icon.png" width="128" alt="Avragram"></p>

<h1 align="center">Avragram</h1>

<p align="center">An unofficial Telegram client for Android with deleted messages, a voice changer, games and styles.</p>

## Download

The latest version is in **[Releases](../../releases/latest)**.

| Device | File |
|---|---|
| Older 32-bit devices (armeabi-v7a), e.g. Galaxy Note 10.1 | `Avragram-armv7.apk` |
| Modern phones (arm64-v8a), e.g. Honor Magic 7 Lite | `Avragram-arm64.apk` |
| Android 6 (32-bit), e.g. Galaxy J1 Mini Prime | `Avragram-android6.apk` |

The arm64 and armv7 builds need Android 7.0 or newer. The app updates itself from this page: Settings → Updates.

## Features

**Chats**
- **Deleted messages** stay in the chat, marked as deleted.
- **View-once media** is saved to the gallery, screenshots are allowed.
- **Voice changer** for voice messages, round videos and calls, set per chat: ⋮ → Voice changer.
- **Spam**: repeat a message N times with an interval from 100 ms: ⋮ → Spam.
- **Speech to text** for voice messages and round videos. The button next to the waveform is shown until you play the first voice message in a session; after that, long-press a voice message → Speech to text. Without Telegram Premium it works offline (the speech model is downloaded once).

**Privacy** (Settings → Privacy)
- **Now playing**: the track from Spotify, YouTube Music, Yandex Music, SoundCloud or Telegram's own player can be shown in your bio while it plays (opt-in; everyone in Telegram sees it, the old bio comes back afterwards). In Avragram the chat header shows the other person's track as a running line instead of "online" — tap it to open the track or the playlist. Reading the player needs notification access; notifications themselves are not read.
- **Trusted pair**: you send a friend an invitation card; after they press Confirm, you see a 4-emoji code (⋮ → digits) and they type it within 5 minutes. Then both of you see which chat the other one has open, whom they are typing to, and get a notice when one forwards the other's messages. Either side turns it off at once — at the bottom of the friend's profile — and the other one is notified.

**Games** (Settings → Fun, or ⋮ → Fun in a chat)
- **AvraChess** with **Stockfish 11**: play the bot on eight levels (about 600 to 3300 Elo), review finished games move by move (brilliant, great, best, good, book, inaccuracy, mistake, blunder), or play friends online with ratings and a leaderboard.
- **Draughts** (Russian rules): bot on five levels, two players on one phone, or online with a clock — rated or friendly games, Elo ratings per time control and a leaderboard.
- **Sea battle** online and against the bot, plus small arcade games.
- Every online game has a **chat button** and a **sticker button**: stickers you send pop up on your opponent's screen, their messages appear over the board.

**Calls**
- **Rap Lab** — a rap studio inside a private voice call (button on the call screen). The studio opens for both. Jam / freestyle (1 minute, your own time or endless) or a 1-on-1 rap battle with turns. Four built-in beats (Boom Bap, Trap, Lo-Fi, Drill) synthesised on the phone, beat / voice balance, a prompter with random words and starter lines, voice effects (clean, autotune, echo / concert), a live equaliser and reactions. Whoever raps streams the beat into the call, so both hear the same beat in time with the voice. An offline judge recognises the verses and scores rhymes, meaning, prompt words and rhythm, then shows the winner. The round is recorded and mixed into an .m4a you can send to the chat, keep in Saved Messages or download.
- **Soundpad** and the **voice changer** work in calls too.

**Look**
- **Styles** that change not only colours but the shape of the interface: B Glass (light and dark), Air, Obsidian, Signal, Neon Sunset, Sakura, Ocean, Matrix and more. The default is the plain Telegram theme.
- **13 app icons** with a paper plane.
- **One settings tab** with Telegram, client and style settings together.
- **exteraGram plugins** are supported.
- **Stylus input fix**: the keyboard opens on the first tap.

## Authors

- [@mangofag](https://t.me/mangofag)
- [@obijenniy_baka](https://t.me/obijenniy_baka)

Report problems in Settings → Report a problem. Mention the version, the theme and the steps to reproduce. Do not send chats, phone numbers or keys.

## Based on, license

Avragram is based on **[exteraGram](https://github.com/exteraSquad/exteraGram)** (channel [@exteraGram](https://t.me/exteraGram)). It is not an official version of exteraGram or Telegram.
It is distributed under the GNU GPL v3 with exteraGram's additional terms.

## Building from source

1. `git clone --recursive` this repository.
2. Create an `API_KEYS` file in the root with your own `APP_ID` and `APP_HASH` from https://my.telegram.org, and the passwords of your keystore. The file is not part of the repository.
3. `./gradlew :TMessagesProj:assembleFullArmv7Release` or `assembleFullArm64Release`.

## Third-party components

- **[Stockfish 11](https://github.com/official-stockfish/Stockfish/tree/sf_11)** (GNU GPL v3), shipped unmodified as `TMessagesProj/jniLibs/<abi>/libstockfish.so`. Rebuild it with `Tools/stockfish/build.sh <path to Stockfish sf_11/src>` and the Android NDK.
- Bundled fonts are licensed under the SIL Open Font License 1.1: Manrope, Inter, Unbounded, Golos Text, Onest, JetBrains Mono, Rubik, Montserrat, Nunito, Comfortaa, Exo 2, Oswald, Raleway, Lora, Playfair Display, Caveat, Press Start 2P, Kurale, Ruslan Display (© Oleg Snarsky, Denis Masharov, Vladimir Rabdu), Russo One (© Jovanny Lemonad). Ruslan Display and Russo One are included unmodified.
