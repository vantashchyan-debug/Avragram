import Foundation
import SwiftUI
import SGSwiftUI
import TelegramCore
import AccountContext

/// One draughts game on the phone: against AvraBot (5 levels), two players, or an online game.
final class AvraDraughtsGame: ObservableObject {
    @Published private(set) var squares: [Int] = AvraDraughtsBoard().sq
    @Published var selected: Int? = nil
    @Published private(set) var targets: [Int] = []
    @Published private(set) var lastMove: AvraDraughtsBoard.Move? = nil
    @Published private(set) var thinking = false
    @Published var level: Int
    @Published private(set) var humanColor = 1
    let twoPlayers: Bool
    let onlineId: String?
    private(set) var board = AvraDraughtsBoard()
    private let ai = AvraDraughtsAi()
    private let queue = DispatchQueue(label: "avra.draughts.ai", qos: .utility)

    init(level: Int, twoPlayers: Bool = false, onlineId: String? = nil) {
        self.level = level
        self.twoPlayers = twoPlayers
        self.onlineId = onlineId
        if let id = onlineId { loadOnline(id) }
    }

    var online: AvraDraughtsOnlineGame? { onlineId.flatMap { AvraDraughtsNet.games[$0] } }

    func loadOnline(_ id: String) {
        guard let g = AvraDraughtsNet.games[id] else { return }
        board = g.board()
        humanColor = g.myColor
        selected = nil
        targets = []
        lastMove = board.lastMove
        squares = board.sq
    }

    var status: AvraDraughtsBoard.Status { board.status() }
    var mustCapture: Bool { board.legal().first?.isCapture ?? false }

    func canMove(_ s: Int) -> Bool {
        let p = squares[s]
        guard p != 0, (p > 0 ? 1 : -1) == board.side, !thinking, status == .ongoing else { return false }
        if let g = online { return g.myTurn }
        return twoPlayers || board.side == humanColor
    }

    func tap(_ s: Int) {
        if let sel = selected, sel != s, !canMove(s) {
            if !tryMove(from: sel, to: s) { select(nil) }
            return
        }
        select(canMove(s) && selected != s ? s : nil)
    }

    func select(_ s: Int?) {
        selected = s
        if let s = s {
            targets = board.legal().filter { $0.from == s }.map { $0.to }
        } else {
            targets = []
        }
    }

    @discardableResult
    func tryMove(from: Int, to: Int) -> Bool {
        guard let m = board.legal().first(where: { $0.from == from && $0.to == to }) else { return false }
        if let id = onlineId {
            AvraDraughtsNet.move(id, notation: m.notation)
            apply(m)
            return true
        }
        apply(m)
        if !twoPlayers && status == .ongoing && board.side != humanColor { botMove() }
        return true
    }

    private func apply(_ m: AvraDraughtsBoard.Move) {
        board.make(m)
        withAnimation(.spring(response: 0.3, dampingFraction: 0.8)) {
            squares = board.sq
            lastMove = m
            selected = nil
            targets = []
        }
        AvraHaptics.tap(m.isCapture)
        AvraChessStyle.play(m.isCapture ? .capture : .move)
        if status != .ongoing { AvraChessStyle.play(.end) }
    }

    private func botMove() {
        thinking = true
        let snapshot = board.copy()
        let lvl = level
        queue.async { [weak self] in
            guard let self else { return }
            let reply = self.ai.think(snapshot, level: lvl)
            DispatchQueue.main.async {
                self.thinking = false
                if let reply = reply, snapshot.key == self.board.key { self.apply(reply) }
            }
        }
    }

    func newGame(asColor color: Int = 1) {
        board = AvraDraughtsBoard()
        humanColor = color
        squares = board.sq
        lastMove = nil
        selected = nil
        targets = []
        if !twoPlayers && humanColor == -1 { botMove() }
    }

    func undo() {
        guard !thinking, onlineId == nil else { return }
        board.unmake()
        if !twoPlayers && board.side != humanColor { board.unmake() }
        squares = board.sq
        lastMove = board.lastMove
        select(nil)
    }

    var statusText: String {
        switch status {
        case .whiteWins: return twoPlayers ? L("🏁 Победили белые", "🏁 White wins") : (humanColor == 1 ? L("🏆 Ты победил", "🏆 You won") : L("💀 Победил бот", "💀 The bot won"))
        case .blackWins: return twoPlayers ? L("🏁 Победили чёрные", "🏁 Black wins") : (humanColor == -1 ? L("🏆 Ты победил", "🏆 You won") : L("💀 Победил бот", "💀 The bot won"))
        case .draw: return L("🤝 Ничья", "🤝 Draw")
        case .ongoing:
            if thinking { return L("🤖 AvraBot думает…", "🤖 AvraBot is thinking…") }
            let who = board.side == 1 ? L("Ход белых", "White to move") : L("Ход чёрных", "Black to move")
            return who + (mustCapture ? L(" · бить обязательно", " · capturing is compulsory") : "")
        }
    }
}

/// The board, in the AvraChess board colors; flat pieces with a glow, a king has a pink ring.
struct AvraDraughtsBoardView: View {
    @ObservedObject var game: AvraDraughtsGame
    @Environment(\.sgTheme) var theme

    var body: some View {
        GeometryReader { geo in
            let size = min(geo.size.width, geo.size.height)
            let cell = size / 8
            let flipped = game.humanColor == -1 && !game.twoPlayers
            let colors = AvraChessStyle.boards[AvraChessStyle.board]
            let light = AvraChessStyle.color(colors.0), dark = AvraChessStyle.color(colors.1)
            let accent = theme.accentColor
            let last = Set(game.lastMove?.path ?? [])
            ZStack(alignment: .topLeading) {
                ForEach(0..<64, id: \.self) { s in
                    let isDark = AvraDraughtsBoard.dark(s)
                    Rectangle()
                        .fill(isDark ? dark : light)
                        .overlay(game.selected == s ? Color.yellow.opacity(0.5) : (last.contains(s) ? Color.yellow.opacity(0.25) : Color.clear))
                        .frame(width: cell, height: cell)
                        .position(center(s, cell, flipped))
                        .onTapGesture { game.tap(s) }
                }
                ForEach(game.targets, id: \.self) { t in
                    Circle().fill(Color.black.opacity(0.25)).frame(width: cell * 0.3, height: cell * 0.3)
                        .position(center(t, cell, flipped)).allowsHitTesting(false)
                }
                ForEach(0..<64, id: \.self) { s in
                    let p = game.squares[s]
                    if p != 0 {
                        piece(p, cell: cell, accent: accent)
                            .position(center(s, cell, flipped))
                            .onTapGesture { game.tap(s) }
                    }
                }
            }
            .frame(width: size, height: size)
            .clipShape(RoundedRectangle(cornerRadius: 10))
        }
        .aspectRatio(1, contentMode: .fit)
    }

    @ViewBuilder
    private func piece(_ p: Int, cell: CGFloat, accent: Color) -> some View {
        let isWhite = p > 0
        let isKing = abs(p) == AvraDraughtsBoard.king
        ZStack {
            Circle()
                .fill(isWhite ? Color(white: 0.96) : accent)
                .shadow(color: (isWhite ? Color.white : accent).opacity(0.55), radius: 5)
            Circle().stroke(isWhite ? accent : Color.white.opacity(0.35), lineWidth: 2.5).padding(1.5)
            if isKing {
                Circle().stroke(Color(red: 0.96, green: 0.45, blue: 0.71), lineWidth: 3.5).padding(cell * 0.16)
            }
        }
        .frame(width: cell * 0.78, height: cell * 0.78)
    }

    private func center(_ s: Int, _ cell: CGFloat, _ flipped: Bool) -> CGPoint {
        let f = s & 7, r = s >> 3
        let col = flipped ? 7 - f : f, row = flipped ? r : 7 - r
        return CGPoint(x: (CGFloat(col) + 0.5) * cell, y: (CGFloat(row) + 0.5) * cell)
    }
}

/// Against AvraBot or two players on one phone.
struct AvraDraughtsScreen: View {
    @StateObject var game: AvraDraughtsGame
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation

    init(level: Int, twoPlayers: Bool = false) {
        _game = StateObject(wrappedValue: AvraDraughtsGame(level: level, twoPlayers: twoPlayers))
    }

    var body: some View {
        ScrollView {
            VStack(spacing: 14) {
                if !game.twoPlayers {
                    Picker(L("Уровень", "Level"), selection: $game.level) {
                        ForEach(0..<AvraDraughtsAi.levels, id: \.self) { i in Text("\(i + 1)").tag(i) }
                    }
                    .pickerStyle(.segmented)
                    Text(L("AvraBot · ~\(AvraDraughtsAi.rating[game.level]) Эло", "AvraBot · ~\(AvraDraughtsAi.rating[game.level]) Elo")).font(.footnote).foregroundColor(theme.secondaryTextColor)
                } else {
                    Text(L("👥 Вдвоём на одном телефоне", "👥 Two players on one phone")).font(.footnote).foregroundColor(theme.secondaryTextColor)
                }
                AvraDraughtsBoardView(game: game)
                Text(game.statusText).font(.headline).foregroundColor(theme.primaryTextColor)
                HStack(spacing: 8) {
                    Button(action: { game.undo() }) {
                        Text(L("↶ Отменить ход", "↶ Undo")).frame(maxWidth: .infinity).frame(height: 44)
                    }.buttonStyle(.bordered)
                    Menu {
                        Button(L("Белыми", "As white")) { game.newGame(asColor: 1) }
                        if !game.twoPlayers { Button(L("Чёрными", "As black")) { game.newGame(asColor: -1) } }
                    } label: {
                        Text(L("Новая партия", "New game")).frame(maxWidth: .infinity).frame(height: 44)
                    }.buttonStyle(.bordered)
                }
                Button(L("Доска и звуки — как в AvraChess", "Board and sounds: as in AvraChess")) {
                    navigation?.push(title: L("Оформление шахмат", "Chess style")) { AvraChessSettingsScreen() }
                }
                .font(.footnote)
            }
            .padding(16)
        }
        .background(theme.backgroundColor.ignoresSafeArea())
        .sgNavigationTitle(L("Шашки", "Draughts"))
    }
}

/// Online draughts: challenge a friend, the list of games.
struct AvraDraughtsOnlineLobby: View {
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    @State var games = AvraDraughtsNet.list()
    @State var tc = 2
    @State var color = 0
    @State var ranked = true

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
                Toggle(L("Рейтинговая (меняет рейтинг)", "Rated (changes the rating)"), isOn: $ranked)
                Button(L("Выбрать друга и бросить вызов", "Pick a friend and challenge")) { pickFriend() }
            }
            Section(header: Text(L("Рейтинг Эло", "Elo rating"))) {
                ForEach(0..<4, id: \.self) { c in
                    HStack {
                        Text(AvraChessNet.categoryEmoji[c] + " " + [L("Пуля", "Bullet"), L("Блиц", "Blitz"), L("Рапид", "Rapid"), L("3 дня", "3 days")][c])
                        Spacer()
                        Text("\(AvraDraughtsNet.rating(c))").foregroundColor(theme.secondaryTextColor)
                    }
                }
            }
            Section(header: Text(L("Партии", "Games"))) {
                if games.isEmpty { Text(L("Пока нет онлайн-партий", "No online games yet")).foregroundColor(theme.secondaryTextColor) }
                ForEach(games) { g in
                    Button(action: { navigation?.push(title: L("Шашки", "Draughts")) { AvraDraughtsOnlineGameScreen(gameId: g.id) } }) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text(g.oppName.isEmpty ? L("Соперник", "Opponent") : g.oppName).foregroundColor(theme.primaryTextColor)
                            Text(stateText(g) + " · " + AvraChessNet.tcTitle(g.tc)).font(.footnote).foregroundColor(theme.secondaryTextColor)
                        }
                    }
                }
            }
            Section {
                Text(L("Партия идёт через вашу личку скрытыми сообщениями, как AvraChess. Совместимо с Avragram для Android.", "The game runs through your private chat as hidden messages, like AvraChess. Works with Avragram for Android."))
                    .font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
        }
        .onReceive(NotificationCenter.default.publisher(for: AvraOnline.changed)) { _ in games = AvraDraughtsNet.list() }
        .sgNavigationTitle(L("Шашки онлайн", "Draughts online"))
    }

    private func stateText(_ g: AvraDraughtsOnlineGame) -> String {
        switch g.state {
        case AvraDraughtsNet.inviteIn: return L("📨 Тебе бросили вызов", "📨 You have been challenged")
        case AvraDraughtsNet.inviteOut: return L("⏳ Ждём ответа", "⏳ Waiting for an answer")
        case AvraDraughtsNet.declined: return L("Отклонён", "Declined")
        case AvraDraughtsNet.finished: return g.result == 0 ? L("🤝 Ничья", "🤝 Draw") : g.result == g.myColor ? L("🏆 Победа", "🏆 Win") : L("💀 Поражение", "💀 Loss")
        default: return g.myTurn ? L("🎯 Твой ход", "🎯 Your move") : L("Ход соперника", "Opponent's move")
        }
    }

    private func pickFriend() {
        guard let context = AvraOnline.context else { return }
        let controller = context.sharedContext.makePeerSelectionController(PeerSelectionControllerParams(context: context, filter: [.onlyPrivateChats, .onlyWriteable, .excludeDisabled], hasChatListSelector: true, hasContactSelector: true, hasGlobalSearch: false, title: L("Кого вызвать", "Who to challenge")))
        let tcValue = tc, colorValue = color, rankedValue = ranked
        controller.peerSelected = { [weak controller] peer, _ in
            controller?.dismiss()
            guard case let .user(user) = peer, user.botInfo == nil, peer.id != context.account.peerId else { return }
            let g = AvraDraughtsNet.invite(peer: AvraOnline.userId(peer.id), name: user.addressName.map { "@" + $0 } ?? peer.debugDisplayTitle, tc: tcValue, color: colorValue, ranked: rankedValue)
            navigation?.push(title: L("Шашки", "Draughts")) { AvraDraughtsOnlineGameScreen(gameId: g.id) }
        }
        navigation?.push(controller)
    }
}

/// One online game: board, clocks, accept / decline, draw, resign.
struct AvraDraughtsOnlineGameScreen: View {
    let gameId: String
    @StateObject var game: AvraDraughtsGame
    @State var tick = Date()
    @Environment(\.sgTheme) var theme
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    init(gameId: String) {
        self.gameId = gameId
        _game = StateObject(wrappedValue: AvraDraughtsGame(level: 0, onlineId: gameId))
    }

    var body: some View {
        let g = AvraDraughtsNet.games[gameId]
        ScrollView {
            VStack(spacing: 12) {
                if let g = g {
                    clock(g, color: -g.myColor, name: g.oppName.isEmpty ? L("Соперник", "Opponent") : g.oppName)
                    AvraDraughtsBoardView(game: game)
                    clock(g, color: g.myColor, name: L("Ты", "You"))
                    Text(statusLine(g)).font(.headline).foregroundColor(theme.primaryTextColor).multilineTextAlignment(.center)
                    actions(g)
                } else {
                    Text(L("Партия ещё не пришла. Если тебе бросили вызов только что, подожди пару секунд.", "The game has not arrived yet. If you were challenged just now, wait a couple of seconds."))
                        .foregroundColor(theme.secondaryTextColor).padding(30)
                }
            }
            .padding(16)
        }
        .background(theme.backgroundColor.ignoresSafeArea())
        .onReceive(NotificationCenter.default.publisher(for: AvraOnline.changed)) { _ in game.loadOnline(gameId) }
        .onReceive(timer) { now in
            tick = now
            if let g = AvraDraughtsNet.games[gameId], g.state == AvraDraughtsNet.active, g.remaining(g.sideToMove) <= 0 {
                AvraDraughtsNet.claimTimeout(gameId)
            }
        }
        .sgNavigationTitle(L("Шашки", "Draughts"))
    }

    private func clock(_ g: AvraDraughtsOnlineGame, color: Int, name: String) -> some View {
        let ms = max(0, g.remaining(color))
        let active = g.state == AvraDraughtsNet.active && g.sideToMove == color
        let text: String
        if AvraChessNet.isDaily(g.tc) {
            let h = Int(ms / 3_600_000)
            text = h >= 24 ? L("\(h / 24) д \(h % 24) ч", "\(h / 24) d \(h % 24) h") : L("\(h) ч \(ms / 60_000 % 60) мин", "\(h) h \(ms / 60_000 % 60) min")
        } else {
            text = String(format: "%d:%02d", Int(ms / 60_000), Int(ms / 1000 % 60))
        }
        return HStack {
            Text((color == 1 ? "⚪ " : "🟣 ") + name).foregroundColor(theme.primaryTextColor)
            Spacer()
            Text(text).font(.system(.body, design: .monospaced).weight(.semibold))
                .padding(.horizontal, 10).padding(.vertical, 4)
                .background(RoundedRectangle(cornerRadius: 8).fill(active ? theme.accentColor.opacity(0.3) : theme.secondaryBackgroundColor))
        }
    }

    private func statusLine(_ g: AvraDraughtsOnlineGame) -> String {
        switch g.state {
        case AvraDraughtsNet.inviteIn: return L("📨 Тебе бросили вызов · ", "📨 You have been challenged · ") + (g.ranked ? L("рейтинговая", "rated") : L("дружеская", "friendly"))
        case AvraDraughtsNet.inviteOut: return L("⏳ Ждём, пока соперник примет вызов", "⏳ Waiting for the opponent to accept")
        case AvraDraughtsNet.declined: return L("Вызов отклонён", "Challenge declined")
        case AvraDraughtsNet.finished:
            let delta = g.ranked && g.ratingDelta != 0 ? " (\(g.ratingDelta > 0 ? "+" : "")\(g.ratingDelta))" : ""
            return AvraDraughtsNet.resultText(g) + delta
        default:
            if g.drawOfferIn { return L("🤝 Соперник предлагает ничью", "🤝 Your opponent offers a draw") }
            return (g.myTurn ? L("Твой ход", "Your move") : L("Ход соперника", "Opponent's move")) + (game.mustCapture ? L(" · бить обязательно", " · capturing is compulsory") : "")
        }
    }

    @ViewBuilder
    private func actions(_ g: AvraDraughtsOnlineGame) -> some View {
        HStack(spacing: 8) {
            switch g.state {
            case AvraDraughtsNet.inviteIn:
                Button(L("✅ Принять", "✅ Accept")) { AvraDraughtsNet.accept(gameId) }.buttonStyle(.borderedProminent)
                Button(L("❌ Отклонить", "❌ Decline")) { AvraDraughtsNet.decline(gameId) }.buttonStyle(.bordered)
            case AvraDraughtsNet.inviteOut:
                Button(L("✖ Отменить вызов", "✖ Cancel challenge")) { AvraDraughtsNet.decline(gameId) }.buttonStyle(.bordered)
            case AvraDraughtsNet.active:
                if g.drawOfferIn {
                    Button(L("Принять ничью", "Accept draw")) { AvraDraughtsNet.offerDraw(gameId) }.buttonStyle(.borderedProminent)
                    Button(L("Отклонить", "Decline")) { AvraDraughtsNet.declineDraw(gameId) }.buttonStyle(.bordered)
                } else {
                    Button(g.drawOfferOut ? L("Ничья предложена", "Draw offered") : L("🤝 Ничья", "🤝 Draw")) { AvraDraughtsNet.offerDraw(gameId) }
                        .buttonStyle(.bordered).disabled(g.drawOfferOut)
                }
                Button(L("🏳 Сдаться", "🏳 Resign"), role: .destructive) { AvraDraughtsNet.resign(gameId) }.buttonStyle(.bordered)
            default:
                EmptyView()
            }
        }
    }
}
