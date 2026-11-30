import Foundation
import UIKit
import SwiftUI
import SGSwiftUI
import SGSettingsUI
import Display
import TelegramPresentationData
import AccountContext

/// Avragram version of the iPhone app (shown in the hub).
public let avragramIOSVersion = "2.0.0"

struct AvraHubView: View {
    let context: AccountContext
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    @StateObject var updater = AvraIOSUpdater()
    @State var isAdmin = AvraMod.isAdmin

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                if let v = updater.latest, let url = updater.url {
                    Link(destination: url) {
                        HStack {
                            Text(L("⬆️ Вышла новая версия \(v). Скачай IPA и открой в SideStore", "⬆️ Version \(v) is out. Download the IPA and open it in SideStore")).font(.subheadline.bold())
                            Spacer()
                        }
                        .padding(12)
                        .background(RoundedRectangle(cornerRadius: 12).fill(theme.accentColor.opacity(0.18)))
                    }
                }
                VStack(spacing: 6) {
                    Text("Avragram").font(.system(size: 30, weight: .heavy))
                    Text(L("для iPhone · \(avragramIOSVersion)", "for iPhone · \(avragramIOSVersion)")).font(.subheadline).foregroundColor(theme.secondaryTextColor)
                }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)

                section(L("Развлекуха", "Fun")) {
                    row("♟", "AvraChess", L("Шахматы против AvraBot, 4 уровня", "Chess against AvraBot, 4 levels")) {
                        navigation?.push(title: "AvraChess") { AvraChessScreen(level: 1) }
                    }
                    row("👥", L("AvraChess вдвоём", "AvraChess for two"), L("Двое на одном телефоне", "Two players on one phone")) {
                        navigation?.push(title: "AvraChess") { AvraChessScreen(level: 0, twoPlayers: true) }
                    }
                    row("🌐", L("AvraChess онлайн", "AvraChess online"), L("С другом через личку, рейтинг Эло, играет и с Android", "With a friend over a private chat, Elo rating, works with Android too")) {
                        navigation?.push(title: L("AvraChess онлайн", "AvraChess online")) { AvraChessOnlineScreen() }
                    }
                    row("🚢", L("Морской бой", "Sea battle"), L("Против бота", "Against the bot")) {
                        navigation?.push(title: L("Морской бой", "Sea battle")) { AvraSeaScreen(level: 1) }
                    }
                    row("⛀", L("Шашки", "Draughts"), L("Русские шашки против AvraBot, 5 уровней", "Russian draughts against AvraBot, 5 levels")) {
                        navigation?.push(title: L("Шашки", "Draughts")) { AvraDraughtsScreen(level: 1) }
                    }
                    row("👥", L("Шашки вдвоём", "Draughts for two"), L("Двое на одном телефоне", "Two players on one phone")) {
                        navigation?.push(title: L("Шашки", "Draughts")) { AvraDraughtsScreen(level: 0, twoPlayers: true) }
                    }
                    row("🌐", L("Шашки онлайн", "Draughts online"), L("С другом через личку, рейтинг Эло, совместимо с Android", "With a friend over a private chat, Elo rating, works with Android")) {
                        navigation?.push(title: L("Шашки онлайн", "Draughts online")) { AvraDraughtsOnlineLobby() }
                    }
                    row("⚓️", L("Морской бой онлайн", "Sea battle online"), L("С другом через личку, совместим с Android", "With a friend over a private chat, works with Android")) {
                        navigation?.push(title: L("Морской бой онлайн", "Sea battle online")) { AvraSeaOnlineLobby() }
                    }
                }

                section(L("Игры", "Games")) {
                    ForEach(AvraHubView.games) { g in
                        row(g.emoji, g.title, g.info) {
                            navigation?.push(title: g.title) { AvraGameScreenFor(kind: g) }
                        }
                    }
                }

                section(L("Инструменты", "Tools")) {
                    row("📨", L("Спам", "Spam"), L("Отправить сообщение несколько раз в выбранный чат", "Send a message several times to a chosen chat")) {
                        navigation?.push(title: L("Спам", "Spam")) { AvraSpamScreen(context: context) }
                    }
                    row("🎛", L("Саундпад", "Soundpad"), L("12 звуков и свои, слышно собеседнику в звонке", "12 sounds plus your own, heard by the other side in a call")) {
                        navigation?.push(title: L("Саундпад", "Soundpad")) { AvraSoundpadScreen() }
                    }
                    row("🎙", "Voice changer", L("Бас, хелий, робот, эхо, рация, демон и другие", "Bass, helium, robot, echo, radio, demon and more")) {
                        navigation?.push(title: "Voice changer") { AvraVoiceScreen() }
                    }
                }

                section(L("Оформление", "Appearance")) {
                    row("🎨", L("Темы", "Themes"), L("\(AvraStyle.all.count) тем Avragram; ⚙︎ у темы — шрифты, анимации, обои", "\(AvraStyle.all.count) Avragram themes; each theme's ⚙︎ sets fonts, animations, wallpaper")) {
                        navigation?.push(title: L("Оформление", "Appearance")) { AvraAppearanceScreen(context: context) }
                    }
                    row("🔔", L("Звуки сообщений", "Message sounds"), L("Отправка и получение: свои наборы или свой файл", "Sent and received: Avragram packs or your own file")) {
                        navigation?.push(title: L("Звуки сообщений", "Message sounds")) { AvraMessageSoundsScreen() }
                    }
                    row("🎬", L("Видео при запуске", "Launch video"), L("Видео Avragram, свои видео вперемешку или фото", "Avragram videos, your own videos shuffled, or a photo")) {
                        navigation?.push(title: L("Видео при запуске", "Launch video")) { AvraIntroSettingsScreen() }
                    }
                }

                section(L("Приватность", "Privacy")) {
                    row("🔇", L("Мут и «Сказано за спиной»", "Mute and “Said behind your back”"), L("Сообщения замученного удаляются у обоих сразу", "A muted person's messages are deleted for both at once")) {
                        navigation?.push(title: L("Мут", "Mute")) { AvraMuteScreen(context: context) }
                    }
                    row("🤝", L("Доверенная парочка", "Trusted pair"), L("Вдвоём видите чаты, набор, пересылки и онлайн друг друга — только по согласию", "See each other's chats, typing, forwards and online status: only with consent")) {
                        navigation?.push(title: L("Доверенная парочка", "Trusted pair")) { AvraPairScreen() }
                    }
                    row("🗑", L("Удалённые сообщения", "Deleted messages"), L("Сохранять то, что удалил собеседник", "Keep what the other side deleted")) {
                        navigation?.push(title: L("Приватность", "Privacy")) { AvraPrivacyScreen() }
                    }
                }

                if isAdmin {
                    section(L("Разработчик", "Developer")) {
                        row("🛡", L("Админ-панель", "Admin panel"), L("Баны и муты в Avragram", "Bans and mutes in Avragram")) {
                            navigation?.push(title: L("Админ-панель", "Admin panel")) { AvraAdminScreen(context: context) }
                        }
                    }
                }

                section(L("Настройки", "Settings")) {
                    row("⚙️", L("Интерфейс и чаты", "Interface & chats"), L("Вкладки, папки, список чатов, истории, перевод, меню сообщений и другое", "Tabs, folders, chat list, stories, translation, message menu and more")) {
                        navigation?.push(sgSettingsController(context: context))
                    }
                }

                Text(L("Онлайн-игры совместимы с Avragram для Android.", "Online games work with Avragram for Android."))
                    .font(.footnote)
                    .foregroundColor(theme.secondaryTextColor)
                    .padding(.horizontal, 4)
            }
            .padding(16)
        }
        .background(theme.backgroundColor.ignoresSafeArea())
        .onAppear { updater.check(); isAdmin = AvraMod.isAdmin }
        .onReceive(NotificationCenter.default.publisher(for: AvraMod.changed)) { _ in isAdmin = AvraMod.isAdmin }
        .sgNavigationTitle("Avragram")
    }

    /// Avra48 and the snake first (asked for by name), then the rest.
    static let games: [AvraGameKind] = [.g2048, .snake, .blast, .drop, .run, .bird]

    private func section<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title.uppercased()).font(.caption.bold()).foregroundColor(theme.secondaryTextColor).padding(.leading, 6)
            VStack(spacing: 0) { content() }
                .background(theme.secondaryBackgroundColor)
                .cornerRadius(14)
        }
    }

    private func row(_ icon: String, _ title: String, _ subtitle: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack(spacing: 12) {
                Text(icon).font(.system(size: 26)).frame(width: 36)
                VStack(alignment: .leading, spacing: 2) {
                    Text(title).font(.body.weight(.semibold)).foregroundColor(theme.primaryTextColor)
                    Text(subtitle).font(.footnote).foregroundColor(theme.secondaryTextColor)
                }
                Spacer()
                Image(systemName: "chevron.right").foregroundColor(theme.secondaryTextColor)
            }
            .padding(.horizontal, 14)
            .padding(.vertical, 12)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
    }
}

/// Settings → Avragram.
public func avragramSettingsController(context: AccountContext) -> ViewController {
    let presentationData = context.sharedContext.currentPresentationData.with { $0 }
    AvraL10n.languageCode = presentationData.strings.baseLanguageCode
    return SGSwiftUIController(
        title: "Avragram",
        presentationData: presentationData,
        presentationDataSignal: context.sharedContext.presentationData
    ) {
        AvraHubView(context: context)
    }
}

struct AvraGameScreenFor: View {
    let kind: AvraGameKind
    var body: some View {
        switch kind {
        case .blast: AvraBlastScreen()
        case .snake: AvraSnakeScreen()
        case .drop: AvraDropScreen()
        case .run: AvraRunScreen()
        case .bird: AvraBirdScreen()
        case .g2048: Avra2048Screen()
        }
    }
}
