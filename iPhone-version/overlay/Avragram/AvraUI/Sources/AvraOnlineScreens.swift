import Foundation
import SwiftUI
import SGSwiftUI
import Postbox
import TelegramCore
import AccountContext

/// AvraChess online lobby: challenge a friend (time control, color), your games, ratings.
struct AvraChessOnlineScreen: View {
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    @State var games = AvraChessNet.list()
    @State var tc = 2
    @State var color = 0

    var body: some View {
        Form {
            Section(header: Text(L("Вызвать друга", "Challenge a friend"))) {
                Picker(L("Контроль времени", "Time control"), selection: $tc) {
                    ForEach(0..<AvraChessNet.tcs.count, id: \.self) { Text(AvraChessNet.tcTitle($0)).tag($0) }
                }
                Picker(L("Цвет", "Color"), selection: $color) {
                    Text(L("Случайно", "Random")).tag(0)
                    Text(L("Белые", "White")).tag(1)
                    Text(L("Чёрные", "Black")).tag(-1)
                }
                .pickerStyle(.segmented)
                Button(L("Выбрать друга и бросить вызов", "Pick a friend and challenge")) { pickFriend() }
            }
            Section(header: Text(L("Рейтинг Эло", "Elo rating"))) {
                ForEach(0..<4, id: \.self) { c in
                    HStack {
                        Text(AvraChessNet.categoryEmoji[c] + " " + AvraChessNet.categories[c])
                        Spacer()
                        Text("\(AvraChessNet.rating(c))").bold()
                        Text(L("· \(AvraChessNet.gamesPlayed(c)) парт.", "· \(AvraChessNet.gamesPlayed(c)) games")).foregroundColor(theme.secondaryTextColor)
                    }
                }
            }
            Section(header: Text(L("Партии", "Games"))) {
                if games.isEmpty {
                    Text(L("Пока нет онлайн-партий", "No online games yet")).foregroundColor(theme.secondaryTextColor)
                }
                ForEach(games) { g in
                    Button(action: {
                        navigation?.push(title: "AvraChess") { AvraChessOnlineGameScreen(gameId: g.id, cardKind: "") }
                    }) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(g.oppName.isEmpty ? L("Соперник", "Opponent") : g.oppName).foregroundColor(theme.primaryTextColor)
                            Text(stateText(g) + " · " + AvraChessNet.tcTitle(g.tc)).font(.footnote).foregroundColor(theme.secondaryTextColor)
                        }
                    }
                }
            }
            Section {
                Text(L("Партия идёт через вашу личку скрытыми сообщениями: они не видны и удаляются после прочтения, в том числе у Android-версии Avragram. В чате остаются только карточки вызова и итога.", "The game runs through your private chat as hidden messages: they are invisible and deleted once read, Avragram for Android included. Only the challenge and result cards stay in the chat."))
                    .font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: AvraOnline.changed)) { _ in games = AvraChessNet.list() }
        .sgNavigationTitle(L("AvraChess онлайн", "AvraChess online"))
    }

    private func stateText(_ g: AvraChessOnlineGame) -> String {
        switch g.state {
        case AvraChessNet.inviteIn: return L("📨 Тебе бросили вызов", "📨 You have been challenged")
        case AvraChessNet.inviteOut: return L("⏳ Ждём ответа", "⏳ Waiting for an answer")
        case AvraChessNet.declined: return L("Отклонён", "Declined")
        case AvraChessNet.finished: return g.result == 0 ? L("🤝 Ничья", "🤝 Draw") : g.result == g.myColor ? L("🏆 Победа", "🏆 Win") : L("💀 Поражение", "💀 Loss")
        default: return g.myTurn ? L("🎯 Твой ход", "🎯 Your move") : L("Ход соперника", "Opponent's move")
        }
    }

    private func pickFriend() {
        guard let context = AvraOnline.context else { return }
        let controller = context.sharedContext.makePeerSelectionController(PeerSelectionControllerParams(context: context, filter: [.onlyPrivateChats, .onlyWriteable, .excludeDisabled], hasChatListSelector: true, hasContactSelector: true, hasGlobalSearch: false, title: L("Кого вызвать", "Who to challenge")))
        let tcValue = tc, colorValue = color
        controller.peerSelected = { [weak controller] peer, _ in
            controller?.dismiss()
            guard case let .user(user) = peer, user.botInfo == nil, peer.id != context.account.peerId else { return }
            let g = AvraChessNet.invite(peer: AvraOnline.userId(peer.id), name: user.addressName.map { "@" + $0 } ?? peer.debugDisplayTitle, tc: tcValue, color: colorValue)
            navigation?.push(title: "AvraChess") { AvraChessOnlineGameScreen(gameId: g.id, cardKind: "") }
        }
        navigation?.push(controller)
    }
}

/// One online game: the board, clocks, draw / resign, accept / decline for a challenge.
struct AvraChessOnlineGameScreen: View {
    let gameId: String
    let cardKind: String
    @StateObject var game: AvraChessGame
    @State var tick = Date()
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    let timer = Timer.publish(every: 0.5, on: .main, in: .common).autoconnect()

    init(gameId: String, cardKind: String) {
        self.gameId = gameId
        self.cardKind = cardKind
        _game = StateObject(wrappedValue: AvraChessGame(online: gameId))
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if let g = AvraChessNet.games[gameId] {
                    clock(g, color: -g.myColor, name: g.oppName.isEmpty ? L("Соперник", "Opponent") : g.oppName, rating: g.oppRating)
                    AvraChessBoardView(game: game)
                    clock(g, color: g.myColor, name: L("Ты", "You"), rating: AvraChessNet.rating(AvraChessNet.tcs[g.tc].2))
                    Text(game.statusText).font(.headline)
                    actions(g)
                    Text(game.moveList()).font(.system(size: 14, design: .monospaced)).foregroundColor(theme.secondaryTextColor)
                        .frame(maxWidth: .infinity, alignment: .leading).padding(10)
                        .background(theme.secondaryBackgroundColor).cornerRadius(12)
                } else {
                    Text(L("Партия ещё не пришла. Если тебе бросили вызов только что, подожди пару секунд.", "The game has not arrived yet. If you were challenged just now, wait a couple of seconds."))
                        .multilineTextAlignment(.center).padding(30)
                }
            }
            .padding(16)
        }
        .background(theme.backgroundColor.ignoresSafeArea())
        .onReceive(timer) { now in
            tick = now
            if let g = AvraChessNet.games[gameId], g.state == AvraChessNet.active, g.myTurn, g.remaining(g.myColor) <= 0 {
                AvraChessNet.claimTimeout(gameId)
            }
        }
        .sgNavigationTitle("AvraChess")
    }

    private func clock(_ g: AvraChessOnlineGame, color: Int, name: String, rating: Int) -> some View {
        let ms = max(0, g.remaining(color))
        let active = g.state == AvraChessNet.active && g.sideToMove == color
        return HStack {
            VStack(alignment: .leading) {
                Text(name).font(.headline)
                Text("\(rating)").font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
            Spacer()
            Text(format(ms, daily: AvraChessNet.isDaily(g.tc)))
                .font(.system(size: 22, weight: .bold, design: .monospaced))
                .padding(.horizontal, 12).padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 8).fill(active ? (ms < 10_000 && !AvraChessNet.isDaily(g.tc) ? Color.red : theme.accentColor) : theme.secondaryBackgroundColor))
                .foregroundColor(active ? .white : theme.secondaryTextColor)
        }
        .id(tick)
    }

    private func format(_ ms: Int64, daily: Bool) -> String {
        if daily {
            let h = ms / 3_600_000
            return h >= 24 ? L("\(h / 24) д \(h % 24) ч", "\(h / 24) d \(h % 24) h") : L("\(h) ч \(ms / 60_000 % 60) мин", "\(h) h \(ms / 60_000 % 60) min")
        }
        if ms < 10_000 { return String(format: "%d.%d", ms / 1000, ms / 100 % 10) }
        let s = ms / 1000
        return String(format: "%d:%02d", s / 60, s % 60)
    }

    @ViewBuilder
    private func actions(_ g: AvraChessOnlineGame) -> some View {
        HStack(spacing: 10) {
            switch g.state {
            case AvraChessNet.inviteIn:
                Button(L("✅ Принять", "✅ Accept")) { AvraChessNet.accept(gameId) }.buttonStyle(.borderedProminent)
                Button(L("❌ Отклонить", "❌ Decline")) { AvraChessNet.decline(gameId) }.buttonStyle(.bordered)
            case AvraChessNet.inviteOut:
                Button(L("✖ Отменить вызов", "✖ Cancel challenge")) { AvraChessNet.decline(gameId) }.buttonStyle(.bordered)
            case AvraChessNet.active:
                if g.drawOfferIn {
                    Button(L("Принять ничью", "Accept draw")) { AvraChessNet.offerDraw(gameId) }.buttonStyle(.borderedProminent)
                    Button(L("Отклонить", "Decline")) { AvraChessNet.declineDraw(gameId) }.buttonStyle(.bordered)
                } else {
                    Button(g.drawOfferOut ? L("Ничья предложена", "Draw offered") : L("🤝 Ничья", "🤝 Draw")) { if !g.drawOfferOut { AvraChessNet.offerDraw(gameId) } }.buttonStyle(.bordered)
                }
                if !g.myTurn && g.remaining(g.sideToMove) <= 0 {
                    Button(L("Время вышло — победа", "Time is up: you win")) { AvraChessNet.claimTimeout(gameId) }.buttonStyle(.borderedProminent)
                }
                Button(L("🏳 Сдаться", "🏳 Resign")) { AvraChessNet.resign(gameId) }.buttonStyle(.bordered).tint(.red)
            default:
                Button(L("🔁 Реванш", "🔁 Rematch")) {
                    AvraChessNet.invite(peer: g.peer, name: g.oppName, tc: g.tc, color: -g.myColor)
                }.buttonStyle(.borderedProminent)
                if !g.moves.isEmpty {
                    Button(L("🔍 Обзор игры", "🔍 Game review")) {
                        let moves = g.moves
                        navigation?.push(title: L("Обзор игры", "Game review")) { AvraChessReviewScreen(moves: moves) }
                    }.buttonStyle(.bordered)
                }
            }
        }
    }
}
