# Avragram for iPhone

The iPhone version of Avragram is built on **[Swiftgram](https://github.com/Swiftgram/Telegram-iOS)**, an open-source fork of the official [Telegram for iOS](https://github.com/TelegramMessenger/Telegram-iOS) distributed under the GPL. Swiftgram's sources are not copied here because they weigh several gigabytes; this folder keeps only what Avragram changes:

| Path | What it is |
| --- | --- |
| `SWIFTGRAM_COMMIT` | the Swiftgram commit Avragram is built on |
| `VERSION`, `CODENAME` | the Avragram version (the same release tag as Android) |
| `prepare.sh` | turns Swiftgram's sources into Avragram: name, icon, api_id, texts, Avragram code and patches |
| `branding/` | the Avragram app icon |
| `overlay/` | Avragram's own Swift code copied over Swiftgram: the `Avragram/AvraUI` module (settings hub, games, themes, wallpapers, sounds, trusted pair…) and small files added to Telegram modules |
| `patches/` | numbered changes to Swiftgram / Telegram code, applied in order |
| `tools/` | scripts that draw the status-bar badge and icons, synthesize the message sounds and translate the Avragram texts |

## Building

The IPA is built by GitHub Actions on macOS with Xcode 27 ([`.github/workflows/avragram-ios.yml`](../.github/workflows/avragram-ios.yml)): Actions → **Avragram iOS** → **Run workflow**. The Bazel build cache is kept between runs, so a small change rebuilds in about 25 minutes instead of two hours. `Avragram-iOS.ipa` is uploaded to the release `v<VERSION>`, next to the Android APKs.

The api_id and api_hash are not stored in the repository: the build takes them from the repository secrets `AVRA_API_ID` and `AVRA_API_HASH`.

On your own Mac (Xcode 27.1):

```sh
git clone https://github.com/Swiftgram/Telegram-iOS.git sg && cd sg
git checkout $(cat ../iPhone-version/SWIFTGRAM_COMMIT) && git submodule update --init --recursive
AVRA_API_ID=… AVRA_API_HASH=… bash ../iPhone-version/prepare.sh .
python3 build-system/Make/ImportCertificates.py --path build-system/fake-codesigning/certs
python3 build-system/Make/Make.py --cacheDir ~/avragram-bazel-cache build \
  --configurationPath=build-system/avragram-configuration.json \
  --codesigningInformationPath=build-system/fake-codesigning --configuration=release_arm64 --buildNumber=1
```

## Installing on an iPhone

iOS 17 or newer. The IPA carries a test signature, so the iPhone re-signs it with your own Apple ID; a paid developer account is not needed.

1. Install **SideStore** (https://sidestore.io) following its guide. A computer is needed once, to create the pairing file (`jitterbugpair` works on Linux too).
2. On the iPhone turn on **Settings → Privacy & Security → Developer Mode** and restart.
3. Download `Avragram-iOS.ipa` from the [latest release](https://github.com/vantashchyan-debug/Avragram/releases/latest) and open it in SideStore. When asked about app extensions, let it remove them: a free Apple ID allows only a few app identifiers.
4. With a free Apple ID the app works for 7 days; SideStore renews the signature by itself while the phone is on the same Wi-Fi.

Limits of a SideStore install: no widgets, Share extension or Siri. Push notifications may not arrive, because Apple delivers them only to apps with Telegram's real App ID; messages arrive while the app is open or running in the background.

## Features

Everything is in Settings → **Avragram**. The Avragram texts follow the app language (Russian or English).

- **Fun:** AvraChess (bot with 4 levels, two players, online with Elo and time controls, game review), Draughts (Russian rules, bot with 5 levels, two players, online, rated or friendly), Sea battle (bot and online), Avra48, snake and other arcade games. Online games use the same hidden-message protocol as Android, so Android and iPhone play each other.
- **Tools:** Spam, Soundpad, Voice changer for voice messages, calculator and `/calc` in messages.
- **Chat long-press menu → Avragram:** spam into this chat, voice changer, challenge to chess, draughts or sea battle, fun.
- **Appearance:** themes; each theme's ⚙︎ opens a live preview with a font for each part of the interface (titles, messages, chat list, menus, time), bubble corners, animations (message appearance, live chat background, opening a chat, send button), wallpaper and sounds.
- **Wallpaper:** a live MP4 wallpaper (dim, blur, speed, fill) or a shuffle of your photos changed by a double tap on an empty part of the chat or by a timer; paused in Low Power Mode and below 20 % battery.
- **Message sounds:** 15 own sounds for sent and received messages or your own audio file, globally or per theme.
- **Launch video:** Avragram videos, your own video or photo, or a shuffle of your own videos; tap to skip.
- **Privacy:** mute and "Said behind your back", deleted messages kept and marked with 🗑, the 🅰 badge, and the **trusted pair** (consent by a code; partner's chat and typing in the chat header, forward notices, online / offline notices).
- **Interface & chats:** Swiftgram's own settings (tabs, folders, chat list, stories, translation, message menu…), now inside Avragram.

Not on iPhone yet: Rap Lab (an Android user's Rap Lab invitation shows a notice instead), Python plugins, view-once saving, speech to text and "Now playing".
