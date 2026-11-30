import Foundation

/// Russian draughts, the same rules and notation as Android's DraughtsBoard (online games are shared):
/// 8×8, 12 men each, white first, dark squares (a1 is dark); men move forward, capture both ways;
/// capturing is compulsory and must be completed; a king flies and lands on any free square behind the
/// captured piece (one that allows a further capture when there is such); a man reaching the last row
/// during a capture becomes a king at once; captured pieces leave after the whole move ("Turkish strike");
/// who cannot move loses; draw by threefold repetition or 30 plies of king moves without captures.
final class AvraDraughtsBoard {
    static let white = 1, black = -1
    static let man = 1, king = 2
    enum Status { case ongoing, whiteWins, blackWins, draw }

    struct Move: Equatable {
        /// from, landing squares…, to
        let path: [Int]
        /// captured squares, in order
        let caps: [Int]
        let promotes: Bool
        var from: Int { path[0] }
        var to: Int { path[path.count - 1] }
        var isCapture: Bool { !caps.isEmpty }
        /// "c3-d4" or "c3:e5:c7"
        var notation: String { path.map { AvraDraughtsBoard.square($0) }.joined(separator: isCapture ? ":" : "-") }
    }

    /// sq[r * 8 + f]: 0 empty, ±1 man, ±2 king (+ white, − black); r = 0 is White's first row.
    private(set) var sq = [Int](repeating: 0, count: 64)
    private(set) var side = AvraDraughtsBoard.white
    /// plies in a row with only king moves and no captures
    private(set) var quiet = 0
    private(set) var history: [Move] = []
    private var undo: [(sq: [Int], side: Int, quiet: Int)] = []
    private var seen: [UInt64: Int] = [:]
    private var keys: [UInt64] = []

    private static let dirs = [(1, 1), (1, -1), (-1, 1), (-1, -1)]
    private static let zobrist: [[UInt64]] = {
        var x: UInt64 = 0xD8A0_6475_9E37_79B9
        func next() -> UInt64 { x ^= x << 13; x ^= x >> 7; x ^= x << 17; return x }
        return (0..<5).map { _ in (0..<64).map { _ in next() } }
    }()
    private static let zSide: UInt64 = 0x5A5A_1234_C0FF_EE01

    init() { reset() }

    func reset() {
        sq = [Int](repeating: 0, count: 64)
        for s in 0..<64 where Self.dark(s) {
            let r = s >> 3
            if r <= 2 { sq[s] = Self.man } else if r >= 5 { sq[s] = -Self.man }
        }
        side = Self.white
        quiet = 0
        history = []
        undo = []
        seen = [:]
        keys = []
        remember()
    }

    func copy() -> AvraDraughtsBoard {
        let b = AvraDraughtsBoard()
        b.sq = sq; b.side = side; b.quiet = quiet; b.history = history
        b.undo = undo; b.seen = seen; b.keys = keys
        return b
    }

    static func dark(_ s: Int) -> Bool { ((s >> 3) + (s & 7)) % 2 == 0 }
    static func square(_ s: Int) -> String {
        let files = Array("abcdefgh"), ranks = Array("12345678")
        return String(files[s & 7]) + String(ranks[s >> 3])
    }
    static func parseSquare(_ t: String) -> Int? {
        let u = Array(t.unicodeScalars)
        guard u.count == 2 else { return nil }
        let f = Int(u[0].value) - 97, r = Int(u[1].value) - 49
        guard (0..<8).contains(f), (0..<8).contains(r) else { return nil }
        return r * 8 + f
    }
    private static func colorOf(_ p: Int) -> Int { p > 0 ? white : (p < 0 ? black : 0) }
    private static func on(_ r: Int, _ f: Int) -> Bool { r >= 0 && r < 8 && f >= 0 && f < 8 }

    var key: UInt64 {
        var k: UInt64 = side == Self.white ? Self.zSide : 0
        for s in 0..<64 where sq[s] != 0 { k ^= Self.zobrist[sq[s] + 2][s] }
        return k
    }

    private func remember() {
        let k = key
        keys.append(k)
        seen[k, default: 0] += 1
    }

    // MARK: moves

    /// Every legal move of the side to move (only captures when there is one).
    func legal() -> [Move] {
        var caps: [Move] = []
        for s in 0..<64 where Self.colorOf(sq[s]) == side { captures(s, &caps) }
        if !caps.isEmpty { return caps }
        var out: [Move] = []
        for s in 0..<64 {
            let p = sq[s]
            guard Self.colorOf(p) == side else { continue }
            let r = s >> 3, f = s & 7
            let isKing = abs(p) == Self.king
            for d in Self.dirs {
                if !isKing && d.0 != side { continue }
                var rr = r + d.0, ff = f + d.1
                while Self.on(rr, ff) && sq[rr * 8 + ff] == 0 {
                    let promote = !isKing && (side == Self.white ? rr == 7 : rr == 0)
                    out.append(Move(path: [s, rr * 8 + ff], caps: [], promotes: promote))
                    if !isKing { break }
                    rr += d.0; ff += d.1
                }
            }
        }
        return out
    }

    private func captures(_ from: Int, _ out: inout [Move]) {
        let piece = sq[from]
        sq[from] = 0
        var path = [from], caps: [Int] = []
        var taken = [Bool](repeating: false, count: 64)
        dfs(from, abs(piece) == Self.king, false, &path, &caps, &taken, &out)
        sq[from] = piece
    }

    private func dfs(_ cur: Int, _ isKing: Bool, _ promoted: Bool, _ path: inout [Int], _ caps: inout [Int], _ taken: inout [Bool], _ out: inout [Move]) {
        var any = false
        let r = cur >> 3, f = cur & 7
        for d in Self.dirs {
            if isKing {
                var rr = r + d.0, ff = f + d.1
                while Self.on(rr, ff) && sq[rr * 8 + ff] == 0 { rr += d.0; ff += d.1 }
                guard Self.on(rr, ff) else { continue }
                let victim = rr * 8 + ff
                if taken[victim] || Self.colorOf(sq[victim]) != -side { continue }
                var landings: [Int] = []
                var lr = rr + d.0, lf = ff + d.1
                while Self.on(lr, lf) && sq[lr * 8 + lf] == 0 { landings.append(lr * 8 + lf); lr += d.0; lf += d.1 }
                if landings.isEmpty { continue }
                taken[victim] = true
                let continuing = landings.filter { canCaptureFrom($0, true, taken) }
                for l in (continuing.isEmpty ? landings : continuing) {
                    any = true
                    path.append(l); caps.append(victim)
                    dfs(l, true, promoted, &path, &caps, &taken, &out)
                    caps.removeLast(); path.removeLast()
                }
                taken[victim] = false
            } else {
                let vr = r + d.0, vf = f + d.1, lr = r + 2 * d.0, lf = f + 2 * d.1
                guard Self.on(lr, lf) else { continue }
                let victim = vr * 8 + vf, land = lr * 8 + lf
                if taken[victim] || Self.colorOf(sq[victim]) != -side || sq[land] != 0 { continue }
                any = true
                taken[victim] = true
                path.append(land); caps.append(victim)
                let becomesKing = side == Self.white ? lr == 7 : lr == 0
                dfs(land, becomesKing, promoted || becomesKing, &path, &caps, &taken, &out)
                caps.removeLast(); path.removeLast()
                taken[victim] = false
            }
        }
        if !any && !caps.isEmpty {
            out.append(Move(path: path, caps: caps, promotes: promoted))
        }
    }

    private func canCaptureFrom(_ cur: Int, _ isKing: Bool, _ taken: [Bool]) -> Bool {
        let r = cur >> 3, f = cur & 7
        for d in Self.dirs {
            var rr = r + d.0, ff = f + d.1
            if isKing { while Self.on(rr, ff) && sq[rr * 8 + ff] == 0 { rr += d.0; ff += d.1 } }
            guard Self.on(rr, ff) else { continue }
            let victim = rr * 8 + ff
            if taken[victim] || Self.colorOf(sq[victim]) != -side { continue }
            let lr = rr + d.0, lf = ff + d.1
            if Self.on(lr, lf) && sq[lr * 8 + lf] == 0 { return true }
        }
        return false
    }

    func make(_ m: Move) {
        undo.append((sq, side, quiet))
        var p = sq[m.from]
        sq[m.from] = 0
        for c in m.caps { sq[c] = 0 }
        if m.promotes { p = side * Self.king }
        sq[m.to] = p
        quiet = (!m.isCapture && abs(p) == Self.king && !m.promotes) ? quiet + 1 : 0
        side = -side
        history.append(m)
        remember()
    }

    func unmake() {
        guard let u = undo.popLast() else { return }
        let k = keys.removeLast()
        if let n = seen[k] { if n <= 1 { seen[k] = nil } else { seen[k] = n - 1 } }
        sq = u.sq; side = u.side; quiet = u.quiet
        history.removeLast()
    }

    var lastMove: Move? { history.last }

    /// The legal move written "c3-d4" / "c3:e5:c7"; nil when it is not legal here.
    func parse(_ n: String) -> Move? { legal().first { $0.notation == n } }

    func status() -> Status {
        if legal().isEmpty { return side == Self.white ? .blackWins : .whiteWins }
        if let k = keys.last, (seen[k] ?? 0) >= 3 { return .draw }
        if quiet >= 30 { return .draw }
        return .ongoing
    }

    func count(_ color: Int, kind: Int = 0) -> Int {
        sq.filter { Self.colorOf($0) == color && (kind == 0 || abs($0) == kind) }.count
    }
}

/// The draughts bot (port of Android's DraughtsAi): alpha-beta with iterative deepening, forced
/// captures searched further; material (king = 3 men), advancement, centre, back-row guard. 5 levels.
final class AvraDraughtsAi {
    static let levels = 5
    static let rating = [600, 1000, 1400, 1800, 2200]
    private static let depth = [2, 4, 6, 9, 14]
    private static let timeMs: [Double] = [300, 600, 1100, 1800, 2800]
    private static let noise = [90, 30, 8, 0, 0]
    private static let blunderPct = [30, 10, 0, 0, 0]
    private static let inf = 1_000_000, win = 100_000

    private var deadline: TimeInterval = 0
    private var stopped = false
    private var nodes = 0

    /// Best move for the side to move; call off the main thread.
    func think(_ src: AvraDraughtsBoard, level rawLevel: Int) -> AvraDraughtsBoard.Move? {
        let level = max(0, min(Self.levels - 1, rawLevel))
        let b = src.copy()
        var moves = b.legal()
        if moves.isEmpty { return nil }
        if moves.count == 1 { return moves[0] }
        if Int.random(in: 0..<100) < Self.blunderPct[level] { return moves.randomElement() }
        deadline = Date().timeIntervalSince1970 + Self.timeMs[level] / 1000
        stopped = false
        var best = moves[0]
        for d in 1...Self.depth[level] {
            var alpha = -Self.inf, bestScore = -Self.inf
            var bestHere: AvraDraughtsBoard.Move?
            var scored: [(AvraDraughtsBoard.Move, Int)] = []
            for m in moves {
                b.make(m)
                var score = -search(b, d - 1, -Self.inf, Self.noise[level] > 0 ? Self.inf : -alpha, 1)
                b.unmake()
                if stopped { break }
                if Self.noise[level] > 0 { score += Int.random(in: -Self.noise[level]...Self.noise[level]) }
                scored.append((m, score))
                if score > bestScore { bestScore = score; bestHere = m }
                if score > alpha { alpha = score }
            }
            if let bh = bestHere, !stopped || scored.count == moves.count { best = bh }
            if stopped { break }
            moves = scored.sorted { $0.1 > $1.1 }.map { $0.0 }
            if bestScore > Self.win - 1000 { break }
        }
        return best
    }

    private func search(_ b: AvraDraughtsBoard, _ depth: Int, _ alphaIn: Int, _ beta: Int, _ ply: Int) -> Int {
        nodes += 1
        if nodes & 1023 == 0 && Date().timeIntervalSince1970 > deadline { stopped = true }
        if stopped { return 0 }
        var moves = b.legal()
        if moves.isEmpty { return -(Self.win - ply) }
        let forced = moves[0].isCapture
        if depth <= 0 && !forced { return Self.evaluate(b) }
        if depth <= -6 { return Self.evaluate(b) }
        if b.quiet >= 30 { return 0 }
        if forced && moves.count > 1 { moves.sort { $0.caps.count > $1.caps.count } }
        var alpha = alphaIn
        for m in moves {
            b.make(m)
            let score = -search(b, depth - 1, -beta, -alpha, ply + 1)
            b.unmake()
            if stopped { return 0 }
            if score >= beta { return beta }
            if score > alpha { alpha = score }
        }
        return alpha
    }

    /// From the side to move's point of view.
    static func evaluate(_ b: AvraDraughtsBoard) -> Int {
        var score = 0
        let men = b.sq.filter { abs($0) == AvraDraughtsBoard.man }.count
        let endgame = men <= 6
        for s in 0..<64 {
            let p = b.sq[s]
            if p == 0 { continue }
            let color = p > 0 ? 1 : -1
            let r = s >> 3, f = s & 7
            var v: Int
            if abs(p) == AvraDraughtsBoard.king {
                v = 300
                if r + f == 7 || r == f { v += 10 }
            } else {
                let adv = color == 1 ? r : 7 - r
                v = 100 + adv * (endgame ? 8 : 4)
                if f >= 2 && f <= 5 && r >= 2 && r <= 5 { v += 6 }
                if adv == 0 && !endgame { v += 8 }
                if f == 0 || f == 7 { v -= 4 }
            }
            score += color * v
        }
        return b.side == AvraDraughtsBoard.white ? score : -score
    }
}
