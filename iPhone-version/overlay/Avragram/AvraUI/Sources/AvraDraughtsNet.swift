import Foundation
import Postbox

/// AvraDraughts online (port of Android com.avragramm.draughts.DraughtsNet), the same wire format:
/// every move is a hidden message whose last line carries the whole game,
/// "#avradraughts v=1 g=id t=tc rk=1 w=uid b=uid m=c3-d4.f6-e5 c=ms,ms s=mv r=ratings n=name",
/// read and deleted for both by the opponent's Avragram. Time controls are AvraChess's.
struct AvraDraughtsOnlineGame: Codable, Identifiable, Equatable {
    var id: String
    var peer: Int64
    var myColor: Int
    var tc: Int
    var ranked = true
    var moves: [String] = []
    var wms: Int64 = 0
    var bms: Int64 = 0
    var lastMs: Int64 = 0
    var state: Int = AvraDraughtsNet.inviteOut
    var result: Int = 2
    var reason: String = ""
    var applied = false
    var oppName: String = ""
    var oppRating: Int = 1200
    var drawOfferIn = false
    var drawOfferOut = false
    var created: Int64 = 0
    var starter = false
    var cardSent = false
    var inIds: [Int32] = []
    var ratingDelta = 0

    var sideToMove: Int { moves.count % 2 == 0 ? 1 : -1 }
    var myTurn: Bool { state == AvraDraughtsNet.active && sideToMove == myColor }

    func board() -> AvraDraughtsBoard {
        let b = AvraDraughtsBoard()
        for n in moves {
            guard let m = b.parse(n) else { break }
            b.make(m)
        }
        return b
    }

    func remaining(_ color: Int) -> Int64 {
        let now = AvraOnline.now()
        if AvraChessNet.isDaily(tc) {
            if state != AvraDraughtsNet.active || color != sideToMove { return Int64(AvraChessNet.tcs[tc].0) * 1000 }
            return Int64(AvraChessNet.tcs[tc].0) * 1000 - (now - lastMs)
        }
        var stored = color == 1 ? wms : bms
        if state == AvraDraughtsNet.active && color == sideToMove && lastMs > 0 { stored -= now - lastMs }
        return stored
    }
}

enum AvraDraughtsNet {
    static let inviteOut = 0, inviteIn = 1, active = 2, finished = 3, declined = 4
    static let tag = "#avradraughts"

    static func isProtocol(_ text: String) -> Bool { text.contains(tag + " v=") }

    // MARK: storage

    private static let storeKey = "avra.draughts.online"
    private(set) static var games: [String: AvraDraughtsOnlineGame] = {
        guard let data = UserDefaults.standard.data(forKey: storeKey),
              let list = try? JSONDecoder().decode([AvraDraughtsOnlineGame].self, from: data) else { return [:] }
        return Dictionary(uniqueKeysWithValues: list.map { ($0.id, $0) })
    }()

    static func save() {
        var finishedCount = 0
        let list = games.values.sorted { $0.created > $1.created }.filter { g in
            if g.state == finished || g.state == declined {
                finishedCount += 1
                return finishedCount <= 30
            }
            return true
        }
        games = Dictionary(uniqueKeysWithValues: list.map { ($0.id, $0) })
        if let data = try? JSONEncoder().encode(list) { UserDefaults.standard.set(data, forKey: storeKey) }
        AvraOnline.notify()
    }

    static func list() -> [AvraDraughtsOnlineGame] {
        func prio(_ g: AvraDraughtsOnlineGame) -> Int {
            if g.state == inviteIn { return 0 }
            if g.myTurn { return 1 }
            if g.state == active { return 2 }
            if g.state == inviteOut { return 3 }
            return 4
        }
        return games.values.sorted { a, b in
            if prio(a) != prio(b) { return prio(a) < prio(b) }
            return max(a.lastMs, a.created) > max(b.lastMs, b.created)
        }
    }

    // MARK: ratings (separate from chess)

    static func rating(_ cat: Int) -> Int { UserDefaults.standard.object(forKey: "avra.draughts.rating.\(cat)") as? Int ?? 1200 }
    static func gamesPlayed(_ cat: Int) -> Int { UserDefaults.standard.integer(forKey: "avra.draughts.games.\(cat)") }

    private static func applyRating(_ g: inout AvraDraughtsOnlineGame) {
        defer { g.applied = true }
        if g.applied || !g.ranked || g.result == 2 || g.moves.count < 2 { return }
        let cat = AvraChessNet.tcs[g.tc].2
        let r = rating(cat), n = gamesPlayed(cat)
        let score: Double = g.result == 0 ? 0.5 : g.result == g.myColor ? 1 : 0
        let expected = 1.0 / (1 + pow(10, Double(g.oppRating - r) / 400))
        let delta = Int((Double(n < 20 ? 40 : 20) * (score - expected)).rounded())
        g.ratingDelta = delta
        UserDefaults.standard.set(max(100, r + delta), forKey: "avra.draughts.rating.\(cat)")
        UserDefaults.standard.set(n + 1, forKey: "avra.draughts.games.\(cat)")
    }

    // MARK: actions

    private static func newId() -> String {
        let a = Array("abcdefghijkmnpqrstuvwxyz23456789")
        return String((0..<6).map { _ in a.randomElement()! })
    }

    @discardableResult
    static func invite(peer: Int64, name: String, tc: Int, color: Int, ranked: Bool) -> AvraDraughtsOnlineGame {
        var g = AvraDraughtsOnlineGame(id: newId(), peer: peer, myColor: color == 0 ? (Bool.random() ? 1 : -1) : color, tc: tc)
        g.ranked = ranked
        g.wms = Int64(AvraChessNet.tcs[tc].0) * 1000
        g.bms = g.wms
        g.created = AvraOnline.now()
        g.starter = true
        g.oppName = name
        games[g.id] = g
        save()
        send(g, status: "inv", human: "Давай сыграем в шашки!")
        sendInviteCard(g)
        return g
    }

    static func accept(_ id: String) {
        guard var g = games[id], g.state == inviteIn else { return }
        g.state = active
        g.lastMs = AvraOnline.now()
        games[id] = g
        save()
        send(g, status: "acc", human: "Вызов принят. Ход белых.")
    }

    static func decline(_ id: String) {
        guard var g = games[id], g.state == inviteIn || g.state == inviteOut else { return }
        let wasIn = g.state == inviteIn
        g.state = declined
        games[id] = g
        save()
        send(g, status: "dec", human: wasIn ? "Вызов отклонён." : "Вызов отменён.")
    }

    static func move(_ id: String, notation: String) {
        guard var g = games[id], g.myTurn, g.board().parse(notation) != nil else { return }
        if !AvraChessNet.isDaily(g.tc) {
            let left = g.remaining(g.myColor) + Int64(AvraChessNet.tcs[g.tc].1) * 1000
            if g.myColor == 1 { g.wms = max(0, left) } else { g.bms = max(0, left) }
        }
        g.lastMs = AvraOnline.now()
        g.moves.append(notation)
        g.drawOfferIn = false
        var human = "Ход \((g.moves.count + 1) / 2): \(notation)"
        let status = g.drawOfferOut ? "dof" : "mv"
        checkEnd(&g)
        if g.state == finished { human += " · " + resultText(g) }
        games[id] = g
        save()
        send(g, status: status, human: human)
        if g.state == finished { onFinished(g) }
    }

    static func resign(_ id: String) {
        guard var g = games[id], g.state == active else { return }
        finish(&g, result: -g.myColor, reason: "resign")
        games[id] = g
        save()
        send(g, status: "res", human: "Сдаюсь.")
        onFinished(g)
    }

    static func offerDraw(_ id: String) {
        guard var g = games[id], g.state == active else { return }
        if g.drawOfferIn {
            finish(&g, result: 0, reason: "agreed")
            games[id] = g
            save()
            send(g, status: "dac", human: "Ничья по соглашению.")
            onFinished(g)
        } else {
            g.drawOfferOut = true
            games[id] = g
            save()
            send(g, status: "dof", human: "Предлагаю ничью.")
        }
    }

    static func declineDraw(_ id: String) {
        guard var g = games[id], g.drawOfferIn else { return }
        g.drawOfferIn = false
        games[id] = g
        save()
        send(g, status: "ddc", human: "Ничья отклонена, играем дальше.")
    }

    static func claimTimeout(_ id: String) {
        guard var g = games[id], g.state == active else { return }
        let side = g.sideToMove
        guard g.remaining(side) <= 0 else { return }
        finish(&g, result: -side, reason: "time")
        games[id] = g
        save()
        send(g, status: "flag", human: resultText(g))
        onFinished(g)
    }

    // MARK: protocol out

    private static func send(_ g: AvraDraughtsOnlineGame, status: String, human: String) {
        let me = AvraOnline.selfId
        let white = g.myColor == 1 ? me : g.peer, black = g.myColor == 1 ? g.peer : me
        var t = "⛀ AvraDraughts · \(AvraChessNet.tcTitle(g.tc))\n\(human)\n"
        t += "\(tag) v=1 g=\(g.id) t=\(g.tc) rk=\(g.ranked ? 1 : 0) w=\(white) b=\(black)"
        t += " m=\(g.moves.isEmpty ? "-" : g.moves.joined(separator: ".")) c=\(g.wms),\(g.bms) s=\(status)"
        if g.state == finished { t += " res=\(g.result) why=\(g.reason)" }
        let cat = AvraChessNet.tcs[g.tc].2
        t += " r=" + (0..<4).map { c in String(gamesPlayed(c) > 0 || c == cat ? rating(c) : 0) }.joined(separator: ",")
        if !AvraOnline.selfName.isEmpty { t += " n=" + AvraOnline.enc(AvraOnline.selfName) }
        AvraOnline.sendHidden(userId: g.peer, text: t)
    }

    private static func sendInviteCard(_ g: AvraDraughtsOnlineGame) {
        let game = "Шашки"
        let text = "⛀ Тебе бросили вызов!\nИгра: \(game)\n\(AvraChessNet.tcTitle(g.tc)) · \(g.ranked ? "Рейтинговая" : "Дружеская")"
        if let r = text.range(of: game) {
            AvraOnline.sendCard(userId: g.peer, text: text, linkRange: r, url: AvraOnline.cardUrl + "avradraughts-\(g.id)-inv")
        }
    }

    private static func sendResultCard(_ g: AvraDraughtsOnlineGame) {
        let over = "Игра завершена!"
        let who: String
        if g.result == 0 {
            who = "Ничья"
        } else {
            let winner = g.result == g.myColor ? (AvraOnline.selfName.isEmpty ? "ты" : AvraOnline.selfName) : (g.oppName.isEmpty ? "соперник" : g.oppName)
            who = "Победил(а) \(winner)"
        }
        let text = "🏁 \(over) \(who)\n⛀ Шашки · \(reasonTextRu(g.reason)) · \(AvraChessNet.tcTitle(g.tc))"
        if let r = text.range(of: over) {
            AvraOnline.sendCard(userId: g.peer, text: text, linkRange: r, url: AvraOnline.cardUrl + "avradraughts-\(g.id)-end")
        }
    }

    private static func onFinished(_ g: AvraDraughtsOnlineGame) {
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) {
            guard var current = games[g.id] else { return }
            if current.starter && !current.cardSent {
                current.cardSent = true
                games[g.id] = current
                save()
                sendResultCard(current)
            }
            AvraOnline.deleteForBoth(current.inIds)
        }
    }

    // MARK: protocol in

    static func receive(peerId: PeerId, messageId: Int32, outgoing: Bool, text: String, date: Int32) {
        if outgoing { return }
        let from = AvraOnline.userId(peerId)
        if var g = process(from: from, text: text, dateMs: Int64(date) * 1000) {
            if !g.inIds.contains(messageId) { g.inIds.append(messageId) }
            games[g.id] = g
            save()
        }
        AvraOnline.deleteForBoth([messageId])
    }

    private static func process(from sender: Int64, text: String, dateMs: Int64) -> AvraDraughtsOnlineGame? {
        guard let f = AvraOnline.fields(text, tag: tag), let id = f["g"], id.count <= 16,
              let white = f["w"].flatMap(Int64.init), let black = f["b"].flatMap(Int64.init),
              let tc = f["t"].flatMap(Int.init), tc >= 0, tc < AvraChessNet.tcs.count else { return nil }
        let me = AvraOnline.selfId
        guard white == me || black == me else { return nil }
        let peer = white == me ? black : white
        guard sender == peer else { return nil }
        var status = f["s"] ?? ""
        var g: AvraDraughtsOnlineGame
        var isNew = false
        if let existing = games[id] {
            g = existing
        } else {
            g = AvraDraughtsOnlineGame(id: id, peer: peer, myColor: white == me ? 1 : -1, tc: tc)
            g.ranked = f["rk"] != "0"
            g.wms = Int64(AvraChessNet.tcs[tc].0) * 1000
            g.bms = g.wms
            g.state = status == "inv" ? inviteIn : active
            g.created = dateMs
            isNew = true
        }
        guard g.peer == peer else { return nil }
        if let n = f["n"] { g.oppName = String(AvraOnline.dec(n).prefix(64)) }
        if let r = f["r"] {
            let rs = r.split(separator: ",").compactMap { Int($0) }
            let cat = AvraChessNet.tcs[tc].2
            if cat < rs.count, rs[cat] > 0, rs[cat] < 4000, g.state != finished { g.oppRating = rs[cat] }
        }
        var theirs: [String] = []
        if let m = f["m"], m != "-", !m.isEmpty { theirs = m.split(separator: ".").map(String.init) }
        var moved = false
        if theirs.count > g.moves.count && Array(theirs.prefix(g.moves.count)) == g.moves && legal(theirs) {
            g.moves = theirs
            moved = true
        }
        if let c = f["c"], moved || isNew {
            let cs = c.split(separator: ",").compactMap { Int64($0) }
            if cs.count == 2 { g.wms = cs[0]; g.bms = cs[1] }
        }
        if moved || isNew { g.lastMs = dateMs }
        if theirs.count != g.moves.count { status = "" }
        switch status {
        case "inv":
            break
        case "acc":
            if g.state == inviteOut || g.state == inviteIn { g.state = active; g.lastMs = dateMs }
        case "dec":
            if g.state == inviteOut || g.state == inviteIn { g.state = declined }
        case "res":
            if g.state == active { finish(&g, result: g.myColor, reason: "resign") }
        case "dof":
            if g.state == active { g.drawOfferIn = true }
        case "ddc":
            g.drawOfferOut = false
        case "dac":
            if g.state == active { finish(&g, result: 0, reason: "agreed") }
        case "flag":
            if g.state == active, let res = f["res"].flatMap(Int.init), res >= -1, res <= 1 { finish(&g, result: res, reason: "time") }
        default:
            if g.state == inviteOut || g.state == inviteIn { g.state = active }
        }
        if moved {
            g.drawOfferOut = false
            if status == "dof" { g.drawOfferIn = true }
            AvraHaptics.tap()
        }
        if g.state == active { checkEnd(&g) }
        games[id] = g
        save()
        if g.state == finished { onFinished(g) }
        return g
    }

    private static func legal(_ moves: [String]) -> Bool {
        if moves.count > 600 { return false }
        let b = AvraDraughtsBoard()
        for n in moves {
            if b.status() != .ongoing { return false }
            guard let m = b.parse(n) else { return false }
            b.make(m)
        }
        return true
    }

    private static func checkEnd(_ g: inout AvraDraughtsOnlineGame) {
        switch g.board().status() {
        case .ongoing: return
        case .draw: finish(&g, result: 0, reason: "draw")
        case .whiteWins: finish(&g, result: 1, reason: "blocked")
        case .blackWins: finish(&g, result: -1, reason: "blocked")
        }
    }

    private static func finish(_ g: inout AvraDraughtsOnlineGame, result: Int, reason: String) {
        if g.state == finished { return }
        g.state = finished
        g.result = result
        g.reason = reason
        g.drawOfferIn = false
        g.drawOfferOut = false
        applyRating(&g)
    }

    /// For the chat cards (Android reads them in Russian too).
    private static func reasonTextRu(_ r: String) -> String {
        switch r {
        case "resign": return "сдача"
        case "time": return "по времени"
        case "agreed": return "по соглашению"
        case "draw": return "повтор или нет прогресса"
        default: return "ходов не осталось"
        }
    }

    static func reasonText(_ r: String) -> String {
        switch r {
        case "resign": return L("сдача", "resignation")
        case "time": return L("по времени", "on time")
        case "agreed": return L("по соглашению", "by agreement")
        case "draw": return L("повтор или нет прогресса", "repetition or no progress")
        default: return L("ходов не осталось", "no moves left")
        }
    }

    static func resultText(_ g: AvraDraughtsOnlineGame) -> String {
        let who = g.result == 1 ? L("Победили белые", "White wins") : g.result == -1 ? L("Победили чёрные", "Black wins") : L("Ничья", "Draw")
        return who + " · " + reasonText(g.reason)
    }
}
