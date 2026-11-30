import Foundation
import UIKit
import SwiftUI
import CryptoKit
import SwiftSignalKit
import Postbox
import TelegramCore
import AccountContext
import SGSwiftUI

/// "Trusted pair" (port of Android AvraPair, the same protocol): two friends who BOTH agreed see what the
/// other does in Avragram: which chat is open, whom they are typing to, when one forwards the other's
/// messages, and (iPhone) when the partner comes online or goes offline.
///  - Consent: the invitation carries only a hash of a 4-digit code; the inviter tells the code in person
///    and the friend types it. Nothing is shared before that.
///  - Either side turns it off at once; the other side is told and stops too.
///  - Transport: hidden messages "🤝 Avragram\n#avrapair v=1 t=…" in their private chat, deleted after reading.
public enum AvraPair {
    static let tag = "#avrapair"
    static let out = 0, incoming = 1, active = 2, code = 3
    static let codeMs: Int64 = 5 * 60_000
    static let emoji = ["🍎", "🐱", "🚀", "⚽", "🌙", "🎸", "🔥", "🐟", "🌵", "🎈"]
    private static let you = "\u{1}you"
    private static let typingMs: Int64 = 9_000, chatMs: Int64 = 15 * 60_000
    private static let silentMs: Int64 = 3 * 24 * 3600_000

    struct Pair: Codable, Identifiable, Equatable {
        var peer: Int64
        var state: Int
        var pid: String = ""
        var hash: String = ""
        var code: String = ""
        var since: Int64 = 0
        var deadline: Int64 = 0
        var inviter = false
        var bannerHidden = false
        var lastHeard: Int64 = 0
        var name: String = ""
        // live, not important to keep
        var chat: String?
        var chatAt: Int64 = 0
        var typing: String?
        var typingAt: Int64 = 0
        var lastSent: String?
        var lastSentAt: Int64 = 0
        var lastPing: Int64 = 0
        var online: Bool?
        var id: Int64 { peer }
    }

    struct Event: Codable, Identifiable {
        var id = UUID()
        var peer: Int64
        var text: String
        var at: Int64
    }

    static let changed = AvraPairHeader.changed
    private static var nowMs: Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    private static var key: String { "avra.pair.\(AvraOnline.selfId)" }
    private static var eventsKey: String { "avra.pair.events.\(AvraOnline.selfId)" }

    private(set) static var pairs: [Int64: Pair] = [:]
    private(set) static var events: [Event] = []
    private static var loadedFor: Int64 = -1
    private static var presenceDisposables: [Int64: Disposable] = [:]

    // MARK: storage

    static func load() {
        guard loadedFor != AvraOnline.selfId else { return }
        loadedFor = AvraOnline.selfId
        if let data = UserDefaults.standard.data(forKey: key), let list = try? JSONDecoder().decode([Pair].self, from: data) {
            pairs = Dictionary(uniqueKeysWithValues: list.map { ($0.peer, $0) })
        } else {
            pairs = [:]
        }
        if let data = UserDefaults.standard.data(forKey: eventsKey), let list = try? JSONDecoder().decode([Event].self, from: data) {
            events = list
        }
    }

    private static func save() {
        if let data = try? JSONEncoder().encode(Array(pairs.values)) { UserDefaults.standard.set(data, forKey: key) }
        watchPresence()
        NotificationCenter.default.post(name: changed, object: nil)
    }

    private static func addEvent(_ peer: Int64, _ text: String) {
        events.insert(Event(peer: peer, text: text, at: nowMs), at: 0)
        if events.count > 60 { events.removeLast(events.count - 60) }
        if let data = try? JSONEncoder().encode(events) { UserDefaults.standard.set(data, forKey: eventsKey) }
    }

    static var list: [Pair] { pairs.values.sorted { $0.since > $1.since } }
    private static var anyActive: Bool { pairs.values.contains { $0.state == active } }

    private static func reachable(_ p: Pair) -> Bool {
        p.state == active && nowMs - max(p.lastHeard, p.since) < silentMs
    }

    // MARK: wire

    private static func enc(_ s: String?) -> String {
        guard let s = s, !s.isEmpty else { return "-" }
        return Data(s.utf8).base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }

    private static func dec(_ s: String?) -> String? {
        guard var s = s, s != "-" else { return nil }
        s = s.replacingOccurrences(of: "-", with: "+").replacingOccurrences(of: "_", with: "/")
        while s.count % 4 != 0 { s += "=" }
        return Data(base64Encoded: s).flatMap { String(data: $0, encoding: .utf8) }
    }

    static func hash(_ id: String, _ code: String) -> String {
        let digest = SHA256.hash(data: Data("\(id):\(code)".utf8))
        return digest.prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    private static func send(_ peer: Int64, _ fields: String) {
        AvraOnline.sendHidden(userId: peer, text: "🤝 Avragram\n\(tag) v=1 \(fields)")
    }

    static func isProtocol(_ text: String) -> Bool { text.contains(tag + " v=") }

    // MARK: actions

    static func invite(peer: Int64, name: String) {
        load()
        var r = SystemRandomNumberGenerator()
        var p = Pair(peer: peer, state: out)
        p.inviter = true
        p.pid = String(UInt64.random(in: 1...UInt64(Int64.max), using: &r), radix: 36)
        p.since = nowMs
        p.name = name
        pairs[peer] = p
        save()
        send(peer, "t=inv i=\(p.pid)")
        let head = "Вам предложили стать доверенной парой"
        let text = "🤝 \(head)\nПосле этого вы можете наблюдать друг за другом и за тем, в каких чатах вы сидите, с кем печатаетесь, кому пересылаете сообщения из чата. Вы можете выключить эту функцию в любой момент, но собеседнику придёт уведомление."
        if let range = text.range(of: head) {
            AvraOnline.sendCard(userId: peer, text: text, linkRange: range, url: AvraOnline.cardUrl + "avrapair-\(p.pid)-inv")
        }
    }

    /// The invited friend pressed Confirm: both get the code window (5 minutes).
    static func confirm(peer: Int64) {
        guard var p = pairs[peer], !p.inviter, p.state == incoming || p.state == code else { return }
        p.state = code
        p.hash = ""
        p.deadline = nowMs + codeMs
        pairs[peer] = p
        save()
        send(peer, "t=cfm i=\(p.pid)")
    }

    static func codeExpired(_ p: Pair) -> Bool { p.state == code && nowMs > p.deadline }

    /// The invited friend typed the code; false when wrong or too late.
    static func accept(peer: Int64, code typed: String) -> Bool {
        guard var p = pairs[peer], p.state == code, !p.inviter, !p.hash.isEmpty, !codeExpired(p),
              hash(p.pid, typed.trimmingCharacters(in: .whitespaces)) == p.hash else { return false }
        p.state = active
        p.since = nowMs
        p.lastHeard = p.since
        pairs[peer] = p
        save()
        send(peer, "t=acc i=\(p.pid) h=\(p.hash)")
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { sendState(peer: peer, force: true) }
        return true
    }

    static func decline(peer: Int64) {
        guard let p = pairs.removeValue(forKey: peer) else { return }
        save()
        send(peer, "t=dec i=\(p.pid)")
    }

    /// Turns the pair (or a pending invitation) off on both sides.
    static func disable(peer: Int64) {
        guard let p = pairs.removeValue(forKey: peer) else { return }
        save()
        send(peer, "t=end i=\(p.pid)")
    }

    static func setBannerHidden(peer: Int64, _ hidden: Bool) {
        guard var p = pairs[peer] else { return }
        p.bannerHidden = hidden
        pairs[peer] = p
        save()
    }

    // MARK: what I do (only sent to active partners)

    private static var openChat: PeerId?
    private static var closeWork: DispatchWorkItem?

    public static func onChatOpened(peerId: PeerId) {
        load()
        guard anyActive else { return }
        closeWork?.cancel()
        openChat = peerId
        broadcast(force: false)
    }

    public static func onChatClosed(peerId: PeerId) {
        guard openChat == peerId else { return }
        openChat = nil
        guard anyActive else { return }
        closeWork?.cancel()
        let work = DispatchWorkItem { if openChat == nil { broadcast(force: true) } }
        closeWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5, execute: work)
    }

    private static func broadcast(force: Bool) {
        for p in pairs.values where p.state == active { sendState(peer: p.peer, force: force) }
    }

    /// The name of a chat as the partner sees it ("you" when it is the chat with them).
    private static func title(for chat: PeerId?, partner: Int64, done: @escaping (String?) -> Void) {
        guard let chat = chat, let context = AvraOnline.context else { done(nil); return }
        if chat.namespace == Namespaces.Peer.CloudUser && AvraOnline.userId(chat) == partner { done(you); return }
        if chat.namespace == Namespaces.Peer.SecretChat { done(L("секретный чат", "a secret chat")); return }
        if chat == context.account.peerId { done(L("Избранное", "Saved Messages")); return }
        let _ = (context.engine.data.get(TelegramEngine.EngineData.Item.Peer.Peer(id: chat))
        |> deliverOnMainQueue).start(next: { peer in
            guard let peer = peer else { done(nil); return }
            if case .user = peer, let username = peer.addressName, !username.isEmpty {
                done(peer.debugDisplayTitle + " (@\(username))")
            } else {
                done(peer.debugDisplayTitle)
            }
        })
    }

    private static func sendState(peer: Int64, force: Bool) {
        guard pairs[peer]?.state == active else { return }
        title(for: openChat, partner: peer) { chat in
            guard var p = pairs[peer], p.state == active else { return }
            let fields = "t=st c=" + enc(chat)
            let now = nowMs
            if !reachable(p) {
                if now - p.lastPing < 24 * 3600_000 { return }
                p.lastPing = now
            }
            if !force && fields == p.lastSent && now - p.lastSentAt < 60_000 { pairs[peer] = p; return }
            p.lastSent = fields
            p.lastSentAt = now
            pairs[peer] = p
            send(peer, fields)
        }
    }

    private static var typingSent: [String: Int64] = [:]

    public static func onTyping(chatPeerId: PeerId) {
        load()
        guard anyActive else { return }
        let now = nowMs
        for p in pairs.values where reachable(p) {
            let k = "\(p.peer):\(chatPeerId.toInt64())"
            if let last = typingSent[k], now - last < 7000 { continue }
            typingSent[k] = now
            let partner = p.peer
            title(for: chatPeerId, partner: partner) { to in
                if let to = to { send(partner, "t=ty to=" + enc(to)) }
            }
        }
    }

    /// Something was forwarded to `toChat`: tell partners whose messages it was.
    static func onForward(toChat: PeerId, sources: [MessageId]) {
        load()
        guard anyActive, let context = AvraOnline.context else { return }
        let _ = (context.engine.data.get(EngineDataMap(sources.map { TelegramEngine.EngineData.Item.Messages.Message(id: $0) }))
        |> deliverOnMainQueue).start(next: { messages in
            var counts: [Int64: Int] = [:]
            for case let message? in messages.values {
                guard let author = message.author, message.flags.contains(.Incoming) else { continue }
                let from = author.id.id._internalGetInt64Value()
                if let p = pairs[from], reachable(p), AvraOnline.userId(toChat) != from || toChat.namespace != Namespaces.Peer.CloudUser {
                    counts[from, default: 0] += 1
                }
            }
            for (partner, n) in counts {
                title(for: toChat, partner: partner) { to in
                    send(partner, "t=fwd n=\(n) to=" + enc(to ?? "?"))
                }
            }
        })
    }

    // MARK: what the partner does

    static func receive(peerId: PeerId, messageId: Int32, outgoing: Bool, text: String, date: Int32) {
        AvraOnline.deleteForBoth([messageId])
        if outgoing { return }
        load()
        process(peer: AvraOnline.userId(peerId), text: text, dateMs: Int64(date) * 1000)
    }

    private static func fields(_ text: String) -> [String: String] {
        guard let r = text.range(of: tag + " v=") else { return [:] }
        var f: [String: String] = [:]
        for part in text[r.lowerBound...].dropFirst(tag.count).split(whereSeparator: { $0 == " " || $0 == "\n" }) {
            if let eq = part.firstIndex(of: "="), eq != part.startIndex {
                f[String(part[..<eq])] = String(part[part.index(after: eq)...])
            }
        }
        return f
    }

    private static func process(peer: Int64, text: String, dateMs: Int64) {
        let f = fields(text)
        guard let t = f["t"] else { return }
        var p = pairs[peer]
        let now = nowMs
        let stale = now - dateMs > 10 * 60_000
        if var current = p, current.state == active {
            current.lastHeard = max(current.lastHeard, dateMs)
            pairs[peer] = current
            p = current
        }
        switch t {
        case "inv":
            var n = Pair(peer: peer, state: incoming)
            n.pid = f["i"] ?? ""
            n.since = now
            pairs[peer] = n
            save()
            resolveName(peer)
            toast(L("Тебя зовут в доверенную парочку", "You are invited to a trusted pair"), L("Открой Avragram → Приватность → Доверенная парочка", "Open Avragram → Privacy → Trusted pair"))
        case "cfm":
            guard var p = p, p.inviter, p.state == out || p.state == code, p.pid == f["i"] else { return }
            p.state = code
            p.code = String(format: "%04d", Int.random(in: 0..<10000))
            p.hash = hash(p.pid, p.code)
            p.deadline = now + codeMs
            pairs[peer] = p
            save()
            send(peer, "t=code i=\(p.pid) h=\(p.hash) d=\(p.deadline)")
            toast(L("\(displayName(p)) подтвердил доверенную пару", "\(displayName(p)) confirmed the trusted pair"), L("Покажи код — он действует 5 минут", "Show them the code: it works for 5 minutes"))
        case "code":
            guard var p = p, !p.inviter, p.state == code, p.pid == f["i"] else { return }
            p.hash = f["h"] ?? ""
            if let d = f["d"].flatMap(Int64.init) { p.deadline = min(d, now + codeMs) }
            pairs[peer] = p
            save()
        case "acc":
            guard var p = p, p.inviter, p.state == code, p.pid == f["i"], p.hash == f["h"] else { return }
            p.state = active
            p.since = now
            p.lastHeard = now
            p.code = ""
            pairs[peer] = p
            save()
            toast(L("Вы с \(displayName(p)) теперь доверенная парочка", "You and \(displayName(p)) are a trusted pair now"), nil)
            sendState(peer: peer, force: true)
        case "dec":
            guard let p = p, p.inviter, p.state != active, p.pid == f["i"] else { return }
            pairs[peer] = nil
            save()
            toast(L("\(displayName(p)) отказался от доверенной парочки", "\(displayName(p)) declined the trusted pair"), nil)
        case "end":
            guard let p = p else { return }
            pairs[peer] = nil
            save()
            toast(L("\(displayName(p)) выключил доверенную парочку", "\(displayName(p)) turned the trusted pair off"), nil)
        case "st":
            guard var p = p, p.state == active, !stale else { return }
            p.chat = dec(f["c"])
            p.chatAt = dateMs
            pairs[peer] = p
            if let chat = p.chat { addEvent(peer, "💬 " + L("в чате с ", "in the chat with ") + chatName(chat)) }
            NotificationCenter.default.post(name: changed, object: nil)
        case "ty":
            guard var p = p, p.state == active, !stale else { return }
            p.typing = dec(f["to"])
            p.typingAt = max(dateMs, now - 2000)
            pairs[peer] = p
            NotificationCenter.default.post(name: changed, object: nil)
            DispatchQueue.main.asyncAfter(deadline: .now() + Double(typingMs + 200) / 1000) {
                NotificationCenter.default.post(name: changed, object: nil)
            }
        case "fwd":
            guard let p = p, p.state == active else { return }
            let to = dec(f["to"]) ?? "?"
            let n = Int(f["n"] ?? "1") ?? 1
            let line = L("\(displayName(p)) переслал твои сообщения (\(n)) → \(to == you ? "тебе" : to)", "\(displayName(p)) forwarded your messages (\(n)) → \(to == you ? "you" : to)")
            addEvent(peer, "↪︎ " + line)
            toast(line, nil)
        default:
            break
        }
    }

    private static func chatName(_ c: String) -> String { c == you ? L("тобой", "you") : c }

    static func displayName(_ p: Pair) -> String { p.name.isEmpty ? L("Друг", "Your friend") : p.name }

    private static func resolveName(_ peer: Int64) {
        guard let context = AvraOnline.context else { return }
        let _ = (context.engine.data.get(TelegramEngine.EngineData.Item.Peer.Peer(id: AvraOnline.peerId(userId: peer)))
        |> deliverOnMainQueue).start(next: { found in
            guard let found = found, var p = pairs[peer] else { return }
            p.name = found.debugDisplayTitle
            pairs[peer] = p
            save()
        })
    }

    /// Chat header with the partner: "✍️ typing → X" / "💬 in the chat with X", nil when nothing fresh.
    static func subtitle(_ peerId: PeerId) -> String? {
        guard peerId.namespace == Namespaces.Peer.CloudUser, let p = pairs[AvraOnline.userId(peerId)], p.state == active, !p.bannerHidden else { return nil }
        let now = nowMs
        if let ty = p.typing, now - p.typingAt < typingMs { return L("✍️ печатает → ", "✍️ typing → ") + chatName(ty) }
        if let c = p.chat, now - p.chatAt < chatMs { return L("💬 в чате с ", "💬 in the chat with ") + chatName(c) }
        return nil
    }

    static func describe(_ p: Pair) -> String {
        switch p.state {
        case out: return L("Ждём, пока друг подтвердит", "Waiting for the friend to confirm")
        case incoming: return L("Зовёт тебя · нажми, чтобы ответить", "Invites you · tap to answer")
        case code: return codeExpired(p) ? L("Код истёк", "The code has expired") : (p.inviter ? L("Покажи код", "Show the code") : L("Введи код", "Enter the code"))
        default:
            if let s = subtitle(AvraOnline.peerId(userId: p.peer)) { return s }
            if let online = p.online { return online ? L("● в сети", "● online") : L("Вкл", "On") }
            return L("Вкл", "On")
        }
    }

    static func emojiCode(_ code: String) -> String { code.compactMap { $0.wholeNumberValue.map { emoji[$0] } }.joined() }

    // MARK: online / offline of the partner (iPhone)

    private static func watchPresence() {
        guard let context = AvraOnline.context else { return }
        let activePeers = Set(pairs.values.filter { $0.state == active }.map { $0.peer })
        for (peer, d) in presenceDisposables where !activePeers.contains(peer) {
            d.dispose()
            presenceDisposables[peer] = nil
        }
        for peer in activePeers where presenceDisposables[peer] == nil {
            let signal = context.engine.data.subscribe(TelegramEngine.EngineData.Item.Peer.Presence(id: AvraOnline.peerId(userId: peer)))
            let ticks: Signal<Void, NoError> = (Signal<Void, NoError>.single(Void()) |> then(Signal<Void, NoError>.complete() |> delay(30.0, queue: .mainQueue()))) |> restart
            presenceDisposables[peer] = (combineLatest(signal, ticks) |> deliverOnMainQueue).start(next: { presence, _ in
                var isOnline = false
                if let presence = presence, case let .present(until) = presence.status {
                    isOnline = Int64(until) * 1000 > nowMs
                }
                guard var p = pairs[peer], p.state == active else { return }
                let before = p.online
                p.online = isOnline
                pairs[peer] = p
                if let before = before, before != isOnline {
                    let line = isOnline ? L("\(displayName(p)) в сети", "\(displayName(p)) is online") : L("\(displayName(p)) вышел(ла) из сети", "\(displayName(p)) went offline")
                    addEvent(peer, (isOnline ? "🟢 " : "⚪️ ") + line)
                    if UserDefaults.standard.object(forKey: "avra.pair.notifyOnline") as? Bool ?? true { toast(line, nil) }
                    NotificationCenter.default.post(name: changed, object: nil)
                }
            })
        }
    }

    static func attach() {
        loadedFor = -1
        load()
        AvraPairHeader.subtitle = { peerId in subtitle(peerId) }
        AvraMessageHook.shared.forwarded = { toChat, sources in
            DispatchQueue.main.async { onForward(toChat: toChat, sources: sources) }
        }
        watchPresence()
    }

    // MARK: in-app notice

    static func toast(_ title: String, _ text: String?) {
        AvraToast.show(title: title, text: text)
    }
}

/// A small banner at the top of the app (in-app notices of the trusted pair).
enum AvraToast {
    private static var window: UIWindow?

    static func show(title: String, text: String?) {
        guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first(where: { $0.activationState == .foregroundActive }) else { return }
        window?.isHidden = true
        let w = UIWindow(windowScene: scene)
        w.windowLevel = .alert + 1
        w.backgroundColor = .clear
        w.isUserInteractionEnabled = false
        let host = UIHostingController(rootView: AvraToastView(title: title, text: text))
        host.view.backgroundColor = .clear
        w.rootViewController = host
        w.isHidden = false
        window = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 3.5) {
            if window === w {
                UIView.animate(withDuration: 0.3, animations: { w.alpha = 0 }, completion: { _ in
                    w.isHidden = true
                    if window === w { window = nil }
                })
            }
        }
    }
}

private struct AvraToastView: View {
    let title: String
    let text: String?
    @State private var shown = false

    var body: some View {
        VStack {
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.subheadline.bold()).foregroundColor(.white)
                if let text = text { Text(text).font(.footnote).foregroundColor(.white.opacity(0.85)) }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(RoundedRectangle(cornerRadius: 16).fill(Color(red: 0.24, green: 0.16, blue: 0.40).opacity(0.96)))
            .padding(.horizontal, 12)
            .offset(y: shown ? 0 : -120)
            .animation(.spring(response: 0.4, dampingFraction: 0.8), value: shown)
            Spacer()
        }
        .padding(.top, 8)
        .onAppear { shown = true }
    }
}

/// Avragram → Privacy → Trusted pair.
struct AvraPairScreen: View {
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    @State var pairs = AvraPair.list
    @State var events = AvraPair.events
    @State var tick = Date()
    @State var codeInput: [Int64: String] = [:]
    @State var showDigits = false
    @State var message: String? = nil
    @State var notifyOnline = UserDefaults.standard.object(forKey: "avra.pair.notifyOnline") as? Bool ?? true
    private let timer = Timer.publish(every: 1, on: .main, in: .common).autoconnect()

    var body: some View {
        Form {
            ForEach(pairs) { p in
                Section(header: Text(AvraPair.displayName(p))) {
                    Text(AvraPair.describe(p)).foregroundColor(p.state == AvraPair.active ? theme.accentColor : theme.secondaryTextColor)
                    pairControls(p)
                }
            }
            if !events.isEmpty {
                Section(header: Text(L("События", "Events"))) {
                    ForEach(events.prefix(20)) { e in
                        HStack(alignment: .top) {
                            Text(e.text).font(.footnote)
                            Spacer()
                            Text(Self.time(e.at)).font(.caption).foregroundColor(theme.secondaryTextColor)
                        }
                    }
                }
            }
            Section(footer: Text(L("Вы оба видите, в каком чате сидит другой, кому он печатает, получаете уведомление, когда один пересылает сообщения другого, и (на iPhone) когда друг заходит в сеть или выходит. Начинается только после того, как друг введёт код, который ты ему скажешь, и любой из вас может выключить сразу. Работает между пользователями Avragram, совместимо с Android.", "Both of you see which chat the other has open and whom they type to, get a notice when one forwards the other's messages, and (on iPhone) when the friend comes online or goes offline. It starts only after the friend enters the code you tell them, and either of you can turn it off at once. Works between Avragram users, Android included."))) {
                Button(L("+ Пригласить друга", "+ Invite a friend")) { pickFriend() }
                Toggle(L("Уведомлять о входе и выходе из сети", "Notify when the friend comes online / goes offline"), isOn: $notifyOnline)
                    .onChange(of: notifyOnline) { UserDefaults.standard.set($0, forKey: "avra.pair.notifyOnline") }
                if let message = message { Text(message).font(.footnote) }
            }
        }
        .onAppear { AvraPair.load(); reload() }
        .onReceive(NotificationCenter.default.publisher(for: AvraPair.changed)) { _ in reload() }
        .onReceive(timer) { tick = $0 }
        .sgNavigationTitle(L("Доверенная парочка", "Trusted pair"))
    }

    private func reload() {
        pairs = AvraPair.list
        events = AvraPair.events
    }

    @ViewBuilder
    private func pairControls(_ p: AvraPair.Pair) -> some View {
        switch p.state {
        case AvraPair.incoming:
            Button(L("Подтвердить", "Confirm")) { AvraPair.confirm(peer: p.peer) }
            Button(L("Отказаться", "Decline"), role: .destructive) { AvraPair.decline(peer: p.peer) }
        case AvraPair.code where p.inviter:
            if AvraPair.codeExpired(p) {
                Text(L("Код истёк. Отмени приглашение и пригласи заново.", "The code has expired. Cancel and invite again.")).font(.footnote)
            } else {
                VStack(spacing: 6) {
                    Text(showDigits ? p.code : AvraPair.emojiCode(p.code)).font(.system(size: 40)).tracking(6)
                    Text(L("ещё ", "valid for ") + Self.left(p.deadline)).font(.caption).foregroundColor(theme.secondaryTextColor)
                    Button(showDigits ? L("Показать эмодзи", "Show as emoji") : L("Показать цифрами", "Show as 4 digits")) { showDigits.toggle() }.font(.footnote)
                }
                .frame(maxWidth: .infinity)
            }
            Button(L("Отменить приглашение", "Cancel the invitation"), role: .destructive) { AvraPair.disable(peer: p.peer) }
        case AvraPair.code:
            if p.hash.isEmpty {
                Text(L("Ждём код от друга…", "Waiting for the code…")).font(.footnote)
            } else if AvraPair.codeExpired(p) {
                Text(L("Код истёк", "The code has expired")).font(.footnote)
            } else {
                TextField(L("Код из 4 цифр", "4-digit code"), text: Binding(get: { codeInput[p.peer] ?? "" }, set: { codeInput[p.peer] = String($0.filter(\.isNumber).prefix(4)) }))
                    .keyboardType(.numberPad)
                HStack(spacing: 6) {
                    ForEach(0..<10, id: \.self) { d in
                        Button(AvraPair.emoji[d]) {
                            let cur = codeInput[p.peer] ?? ""
                            if cur.count < 4 { codeInput[p.peer] = cur + String(d) }
                        }.buttonStyle(.borderless)
                    }
                }
                Button(L("Принять", "Accept")) {
                    if AvraPair.accept(peer: p.peer, code: codeInput[p.peer] ?? "") {
                        message = L("Готово: вы доверенная парочка", "Done: you are a trusted pair")
                    } else {
                        message = L("Неверный код", "Wrong code")
                    }
                }
            }
            Button(L("Отказаться", "Decline"), role: .destructive) { AvraPair.decline(peer: p.peer) }
        case AvraPair.out:
            Button(L("Отменить приглашение", "Cancel the invitation"), role: .destructive) { AvraPair.disable(peer: p.peer) }
        default:
            Toggle(L("Метка в шапке чата", "Label in the chat header"), isOn: Binding(get: { !p.bannerHidden }, set: { AvraPair.setBannerHidden(peer: p.peer, !$0) }))
            Button(L("Выключить доверенную парочку", "Turn off trusted pair"), role: .destructive) { AvraPair.disable(peer: p.peer) }
        }
    }

    private static func left(_ deadline: Int64) -> String {
        let s = max(0, (deadline - Int64(Date().timeIntervalSince1970 * 1000)) / 1000)
        return String(format: "%d:%02d", s / 60, s % 60)
    }

    private static func time(_ ms: Int64) -> String {
        let f = DateFormatter()
        f.dateStyle = .none
        f.timeStyle = .short
        return f.string(from: Date(timeIntervalSince1970: TimeInterval(ms) / 1000))
    }

    private func pickFriend() {
        guard let context = AvraOnline.context else { return }
        let controller = context.sharedContext.makePeerSelectionController(PeerSelectionControllerParams(context: context, filter: [.onlyPrivateChats, .onlyWriteable, .excludeDisabled], hasChatListSelector: true, hasContactSelector: true, hasGlobalSearch: false, title: L("Кого пригласить", "Who to invite")))
        controller.peerSelected = { [weak controller] peer, _ in
            controller?.dismiss()
            guard case let .user(user) = peer, user.botInfo == nil, peer.id != context.account.peerId else { return }
            if let existing = AvraPair.pairs[AvraOnline.userId(peer.id)], existing.state == AvraPair.active {
                message = L("Вы уже доверенная парочка", "You are already a trusted pair")
                return
            }
            AvraPair.invite(peer: AvraOnline.userId(peer.id), name: peer.debugDisplayTitle)
            message = L("Приглашение отправлено: ", "Invitation sent to ") + peer.debugDisplayTitle
        }
        navigation?.push(controller)
    }
}
