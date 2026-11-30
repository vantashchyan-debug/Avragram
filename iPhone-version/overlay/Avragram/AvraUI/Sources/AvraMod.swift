import Foundation
import UIKit
import SwiftUI
import Security
import SwiftSignalKit
import TelegramCore
import AccountContext
import SGSwiftUI

/// Developer moderation, the same as Android's AvraMod: a JSON list in the GitHub repository (branch
/// "moderation", file "moderation.json") that every Avragram reads; only the developer's admin panel
/// writes it, with a GitHub token kept on the developer's phone (iOS: in the Keychain).
///   {"v":1, "bans":[{"id":123,"u":"name","reason":"…","until":0,"at":1764400000}], "mutes":[…]}
/// Ban: a full-screen notice instead of the app. Mute: that person cannot send from Avragram, and other
/// Avragram apps drop the messages they send after the mute, in every chat.
enum AvraMod {
    static let admin = "obijenniy_baka"
    static let repo = "vantashchyan-debug/Avragram"
    static let branch = "moderation", file = "moderation.json"
    static let changed = Notification.Name("AvraModChanged")
    private static let cacheKey = "avra.mod.json"
    private static let refreshInterval: TimeInterval = 10 * 60

    struct Entry: Codable, Identifiable, Equatable {
        var id: Int64
        var u: String
        var reason: String
        /// unix seconds; 0 = forever
        var until: Int64
        var at: Int64

        func active(_ now: Int64) -> Bool { until == 0 || until > now }
        var title: String { u.isEmpty ? String(id) : "@" + u }
    }

    struct Lists: Codable, Equatable {
        var v: Int = 1
        var bans: [Entry] = []
        var mutes: [Entry] = []

        static func parse(_ data: Data?) -> Lists {
            guard let data = data, let raw = try? JSONSerialization.jsonObject(with: data) as? [String: Any] else { return Lists() }
            func entries(_ key: String) -> [Entry] {
                ((raw[key] as? [[String: Any]]) ?? []).map { o in
                    Entry(id: (o["id"] as? NSNumber)?.int64Value ?? 0, u: o["u"] as? String ?? "", reason: o["reason"] as? String ?? "",
                          until: (o["until"] as? NSNumber)?.int64Value ?? 0, at: (o["at"] as? NSNumber)?.int64Value ?? 0)
                }
            }
            return Lists(v: 1, bans: entries("bans"), mutes: entries("mutes"))
        }

        func json() -> Data {
            let encoder = JSONEncoder()
            encoder.outputFormatting = [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes]
            return (try? encoder.encode(self)) ?? Data("{\"v\":1,\"bans\":[],\"mutes\":[]}".utf8)
        }
    }

    static var now: Int64 { Int64(Date().timeIntervalSince1970) }

    private(set) static var lists: Lists = Lists.parse(UserDefaults.standard.data(forKey: cacheKey))
    private static var lastFetch: Date?
    private(set) static var selfId: Int64 = 0
    private(set) static var isAdmin = false
    private static var banWindow: UIWindow?

    static func setLists(_ l: Lists) {
        lists = l
        UserDefaults.standard.set(l.json(), forKey: cacheKey)
        apply()
    }

    // MARK: lifecycle

    static func attach(context: AccountContext) {
        selfId = context.account.peerId.id._internalGetInt64Value()
        let _ = (context.engine.data.get(TelegramEngine.EngineData.Item.Peer.Peer(id: context.account.peerId))
        |> deliverOnMainQueue).start(next: { peer in
            var admin = false
            if let peer = peer {
                if let name = peer.addressName, name.lowercased() == AvraMod.admin { admin = true }
                if case let .user(user) = peer, user.usernames.contains(where: { $0.flags.contains(.isActive) && $0.username.lowercased() == AvraMod.admin }) { admin = true }
            }
            isAdmin = admin
            apply()
            NotificationCenter.default.post(name: changed, object: nil)
        })
        AvraMessageHook.shared.sendBlocked = {
            guard !isAdmin, let e = muteOf(selfId) else { return false }
            DispatchQueue.main.async { showMutedNotice(e) }
            return true
        }
        apply()
        refresh(force: true)
        NotificationCenter.default.addObserver(forName: UIApplication.didBecomeActiveNotification, object: nil, queue: .main) { _ in
            refresh(force: false)
        }
    }

    static func refresh(force: Bool) {
        if !force, let last = lastFetch, Date().timeIntervalSince(last) < refreshInterval { return }
        lastFetch = Date()
        let minute = Int(Date().timeIntervalSince1970 / 60)
        guard let url = URL(string: "https://raw.githubusercontent.com/\(repo)/\(branch)/\(file)?t=\(minute)") else { return }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 15)
        request.setValue("Avragram", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: request) { data, response, _ in
            let code = (response as? HTTPURLResponse)?.statusCode ?? 0
            let result: Lists?
            if code == 200 { result = Lists.parse(data) } else if code == 404 { result = Lists() } else { result = nil }
            guard let l = result else { return }
            DispatchQueue.main.async {
                setLists(l)
                NotificationCenter.default.post(name: changed, object: nil)
            }
        }.resume()
    }

    static func muteOf(_ userId: Int64) -> Entry? {
        let n = now
        return lists.mutes.first { $0.id == userId && $0.active(n) }
    }

    static func activeBan() -> Entry? {
        guard !isAdmin, selfId != 0 else { return nil }
        let n = now
        return lists.bans.first { $0.id == selfId && $0.active(n) }
    }

    /// Pushes the lists into the message filter and shows / hides the ban notice.
    static func apply() {
        let n = now
        var muted: [Int64: Int32] = [:]
        for e in lists.mutes where e.active(n) && e.id != selfId { muted[e.id] = Int32(clamping: e.at) }
        AvraMessageHook.shared.modMuted = muted
        updateBanNotice()
    }

    // MARK: notices

    private static func showMutedNotice(_ e: Entry) {
        let text = e.until == 0
            ? L("Разработчик Avragram ограничил тебе отправку сообщений навсегда.", "The Avragram developer has stopped you from sending messages, permanently.")
            : L("Разработчик Avragram ограничил тебе отправку сообщений до ", "The Avragram developer has stopped you from sending messages until ") + date(e.until) + "."
        let alert = UIAlertController(title: L("Отправка недоступна", "Sending is off"), message: e.reason.isEmpty ? text : text + "\n\n" + L("Причина: ", "Reason: ") + e.reason, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "OK", style: .default))
        topController()?.present(alert, animated: true)
    }

    private static func updateBanNotice() {
        guard let e = activeBan() else {
            banWindow?.isHidden = true
            banWindow = nil
            return
        }
        guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        let window = banWindow ?? UIWindow(windowScene: scene)
        window.windowLevel = .alert + 2
        window.rootViewController = UIHostingController(rootView: AvraBanView(entry: e))
        window.isHidden = false
        banWindow = window
    }

    static func date(_ unix: Int64) -> String {
        let f = DateFormatter()
        f.dateStyle = .medium
        f.timeStyle = .short
        return f.string(from: Date(timeIntervalSince1970: TimeInterval(unix)))
    }

    private static func topController() -> UIViewController? {
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first { $0.isKeyWindow } }
        var top = windows.first?.rootViewController
        while let presented = top?.presentedViewController { top = presented }
        return top
    }

    // MARK: GitHub (admin panel)

    enum Token {
        private static let service = "avragram.moderation", account = "github"

        static var value: String {
            let query: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service,
                                        kSecAttrAccount as String: account, kSecReturnData as String: true]
            var item: CFTypeRef?
            guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess, let data = item as? Data else { return "" }
            return String(data: data, encoding: .utf8) ?? ""
        }

        static func set(_ token: String) {
            let base: [String: Any] = [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account]
            SecItemDelete(base as CFDictionary)
            guard !token.isEmpty else { return }
            var add = base
            add[kSecValueData as String] = Data(token.utf8)
            add[kSecAttrAccessible as String] = kSecAttrAccessibleWhenUnlockedThisDeviceOnly
            SecItemAdd(add as CFDictionary, nil)
        }
    }

    struct GitHubError: Error { let message: String }

    private static func call(_ path: String, method: String = "GET", body: [String: Any]? = nil, allow404: Bool = false) async throws -> (Int, [String: Any]) {
        guard let url = URL(string: "https://api.github.com/repos/\(repo)" + path) else { throw GitHubError(message: "url") }
        var request = URLRequest(url: url, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 20)
        request.httpMethod = method
        request.setValue("Avragram", forHTTPHeaderField: "User-Agent")
        request.setValue("application/vnd.github+json", forHTTPHeaderField: "Accept")
        request.setValue("Bearer " + Token.value, forHTTPHeaderField: "Authorization")
        if let body = body {
            request.setValue("application/json", forHTTPHeaderField: "Content-Type")
            request.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        let json = (try? JSONSerialization.jsonObject(with: data) as? [String: Any]) ?? [:]
        if code >= 400 && !(allow404 && code == 404) {
            throw GitHubError(message: "HTTP \(code) " + (json["message"] as? String ?? ""))
        }
        return (code, json)
    }

    /// The list as stored now, and its sha (nil when the file or branch does not exist yet).
    static func readRemote() async throws -> (Lists, String?) {
        let (code, json) = try await call("/contents/\(file)?ref=\(branch)", allow404: true)
        if code == 404 { return (Lists(), nil) }
        let content = (json["content"] as? String ?? "").replacingOccurrences(of: "\n", with: "")
        return (Lists.parse(Data(base64Encoded: content)), json["sha"] as? String)
    }

    /// Reads, edits and writes the list in one go; returns the new list.
    static func change(message: String, _ edit: (inout Lists) -> Void) async throws -> Lists {
        let (remote, sha) = try await readRemote()
        var l = remote
        edit(&l)
        if sha == nil {
            let (code, _) = try await call("/git/ref/heads/\(branch)", allow404: true)
            if code == 404 {
                let (_, main) = try await call("/git/ref/heads/main")
                guard let object = main["object"] as? [String: Any], let mainSha = object["sha"] as? String else { throw GitHubError(message: "main") }
                _ = try await call("/git/refs", method: "POST", body: ["ref": "refs/heads/\(branch)", "sha": mainSha])
            }
        }
        var body: [String: Any] = ["message": message, "content": l.json().base64EncodedString(), "branch": branch]
        if let sha = sha { body["sha"] = sha }
        _ = try await call("/contents/\(file)", method: "PUT", body: body)
        return l
    }
}

/// The full-screen ban notice.
struct AvraBanView: View {
    let entry: AvraMod.Entry

    var body: some View {
        VStack(spacing: 14) {
            Text("⛔").font(.system(size: 56))
            Text(L("Доступ к Avragram закрыт", "Avragram access is closed")).font(.title2.bold()).foregroundColor(.white)
            if !entry.reason.isEmpty {
                Text(L("Причина: ", "Reason: ") + entry.reason).foregroundColor(Color(white: 0.9))
            }
            Text(entry.until == 0 ? L("Навсегда", "Forever") : L("До ", "Until ") + AvraMod.date(entry.until)).foregroundColor(Color(white: 0.7))
            Text(L("Это решение разработчика Avragram. Telegram-аккаунт при этом работает: можно войти через официальное приложение.", "This is the Avragram developer's decision. Your Telegram account still works: you can use the official app."))
                .font(.footnote).foregroundColor(Color(white: 0.55)).padding(.top, 8)
            Button(L("Закрыть", "Close")) { exit(0) }
                .font(.headline).foregroundColor(.white)
                .padding(.horizontal, 28).padding(.vertical, 12)
                .background(Capsule().fill(Color(white: 0.23)))
                .padding(.top, 12)
        }
        .multilineTextAlignment(.center)
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(Color(red: 0.06, green: 0.06, blue: 0.08).ignoresSafeArea())
    }
}

/// Avragram → Admin panel (only for @obijenniy_baka).
struct AvraAdminScreen: View {
    let context: AccountContext
    @Environment(\.sgTheme) var theme
    @State var lists = AvraMod.lists
    @State var tokenSet = !AvraMod.Token.value.isEmpty
    @State var editingToken = false
    @State var tokenText = ""
    @State var composing: Bool? = nil   // true ban, false mute
    @State var username = ""
    @State var reason = ""
    @State var duration = 0
    @State var busy = false
    @State var message: String? = nil

    static let durations: [Int64] = [0, 3600, 86400, 7 * 86400, 30 * 86400]
    static var durationNames: [String] { [L("Навсегда", "Forever"), L("1 час", "1 hour"), L("1 день", "1 day"), L("7 дней", "7 days"), L("30 дней", "30 days")] }

    var body: some View {
        Form {
            Section(header: Text(L("Доступ", "Access")), footer: Text(L("Fine-grained токен GitHub: Contents — read and write, только репозиторий Avragram. Хранится только на этом телефоне (Keychain).", "A fine-grained GitHub token with Contents: read and write, Avragram repository only. Kept only on this phone (Keychain)."))) {
                Button(action: { tokenText = ""; editingToken = true }) {
                    HStack {
                        Text(L("Токен GitHub", "GitHub token")).foregroundColor(theme.primaryTextColor)
                        Spacer()
                        Text(tokenSet ? L("Сохранён", "Saved") : L("Не задан", "Not set")).foregroundColor(theme.secondaryTextColor)
                    }
                }
            }
            Section(header: Text(L("Действия", "Actions"))) {
                Button(L("Забанить пользователя", "Ban a user"), role: .destructive) { startCompose(true) }
                Button(L("Замутить пользователя", "Mute a user")) { startCompose(false) }
                Button(busy ? L("Загрузка…", "Loading…") : L("Обновить список", "Refresh the list")) { reload() }.disabled(busy)
                if let message = message { Text(message).font(.footnote) }
            }
            listSection(L("Забанены", "Banned"), lists.bans, ban: true)
            listSection(L("Замучены", "Muted"), lists.mutes, ban: false)
        }
        .disabled(busy)
        .sheet(isPresented: $editingToken) {
            NavigationView {
                Form {
                    Section(footer: Text(L("Токен хранится только в Keychain этого iPhone.", "The token is kept only in this iPhone's Keychain."))) {
                        SecureField("github_pat_…", text: $tokenText)
                            .textInputAutocapitalization(.never).autocorrectionDisabled()
                    }
                    Section {
                        Button(L("Сохранить", "Save")) {
                            AvraMod.Token.set(tokenText.trimmingCharacters(in: .whitespacesAndNewlines))
                            tokenSet = !AvraMod.Token.value.isEmpty
                            editingToken = false
                        }
                        .disabled(tokenText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                        if tokenSet {
                            Button(L("Удалить токен", "Remove token"), role: .destructive) {
                                AvraMod.Token.set("")
                                tokenSet = false
                                editingToken = false
                            }
                        }
                    }
                }
                .navigationTitle(L("Токен GitHub", "GitHub token"))
                .navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("Отмена", "Cancel")) { editingToken = false } } }
            }
        }
        .sheet(isPresented: Binding(get: { composing != nil }, set: { if !$0 { composing = nil } })) {
            composeSheet
        }
        .onAppear { reload() }
        .onReceive(NotificationCenter.default.publisher(for: AvraMod.changed)) { _ in lists = AvraMod.lists }
        .sgNavigationTitle(L("Админ-панель", "Admin panel"))
    }

    private func listSection(_ title: String, _ all: [AvraMod.Entry], ban: Bool) -> some View {
        let n = AvraMod.now
        let active = all.filter { $0.active(n) }.sorted { $0.at > $1.at }
        return Section(header: Text("\(title): \(active.count)"), footer: Text(active.isEmpty ? L("Никого", "Nobody") : L("Смахни влево, чтобы снять.", "Swipe left to lift it."))) {
            ForEach(active) { e in
                VStack(alignment: .leading, spacing: 2) {
                    Text(e.title).foregroundColor(theme.primaryTextColor)
                    Text((e.until == 0 ? L("Навсегда", "Forever") : L("до ", "until ") + AvraMod.date(e.until)) + (e.reason.isEmpty ? "" : " · " + e.reason))
                        .font(.footnote).foregroundColor(theme.secondaryTextColor)
                }
                .swipeActions {
                    Button(ban ? L("Разбанить", "Unban") : L("Размутить", "Unmute")) { lift(e, ban: ban) }.tint(.green)
                }
            }
        }
    }

    private var composeSheet: some View {
        let ban = composing ?? false
        return NavigationView {
            Form {
                Section {
                    TextField(L("Username, например @name", "Username, e.g. @name"), text: $username)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    TextField(ban ? L("Причина (человек её увидит)", "Reason (the person will see it)") : L("Причина (необязательно)", "Reason (optional)"), text: $reason)
                    Picker(L("Срок", "Duration"), selection: $duration) {
                        ForEach(0..<Self.durations.count, id: \.self) { Text(Self.durationNames[$0]).tag($0) }
                    }
                }
                Section {
                    Button(ban ? L("Забанить", "Ban") : L("Замутить", "Mute"), role: ban ? .destructive : nil) { submit(ban: ban) }
                        .disabled(username.trimmingCharacters(in: .whitespaces).isEmpty || (ban && reason.trimmingCharacters(in: .whitespaces).isEmpty))
                }
            }
            .navigationTitle(ban ? L("Бан", "Ban") : L("Мут", "Mute"))
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button(L("Отмена", "Cancel")) { composing = nil } } }
        }
    }

    private func startCompose(_ ban: Bool) {
        guard tokenSet else { message = L("Сначала задай токен GitHub", "Set the GitHub token first"); return }
        username = ""; reason = ""; duration = 0
        composing = ban
    }

    private func reload() {
        guard tokenSet else { AvraMod.refresh(force: true); return }
        busy = true
        Task {
            let result = try? await AvraMod.readRemote()
            await MainActor.run {
                if let remote = result {
                    AvraMod.setLists(remote.0)
                    lists = remote.0
                }
                busy = false
            }
        }
    }

    private func submit(ban: Bool) {
        let name = username.trimmingCharacters(in: .whitespaces).replacingOccurrences(of: "@", with: "")
        let why = reason.trimmingCharacters(in: .whitespacesAndNewlines)
        let seconds = Self.durations[duration]
        composing = nil
        busy = true
        let _ = (context.engine.peers.resolvePeerByName(name: name, referrer: nil)
        |> deliverOnMainQueue).start(next: { result in
            guard case let .result(peer) = result else { return }
            guard let peer = peer, case .user = peer else {
                busy = false
                message = L("Пользователь @\(name) не найден", "User @\(name) not found")
                return
            }
            let id = peer.id.id._internalGetInt64Value()
            if id == AvraMod.selfId {
                busy = false
                message = L("Себя забанить или замутить нельзя", "You cannot ban or mute yourself")
                return
            }
            let n = AvraMod.now
            let entry = AvraMod.Entry(id: id, u: peer.addressName ?? name, reason: why, until: seconds == 0 ? 0 : n + seconds, at: n)
            write(message: "\(ban ? "ban" : "mute") @\(entry.u)", done: ban ? L("@\(entry.u) забанен", "@\(entry.u) is banned") : L("@\(entry.u) замучен", "@\(entry.u) is muted")) { l in
                if ban {
                    l.bans.removeAll { $0.id == id }
                    l.bans.append(entry)
                } else {
                    l.mutes.removeAll { $0.id == id }
                    l.mutes.append(entry)
                }
            }
        })
    }

    private func lift(_ e: AvraMod.Entry, ban: Bool) {
        guard tokenSet else { message = L("Сначала задай токен GitHub", "Set the GitHub token first"); return }
        busy = true
        write(message: "\(ban ? "unban" : "unmute") \(e.title)", done: ban ? L("\(e.title) разбанен", "\(e.title) is unbanned") : L("\(e.title) размучен", "\(e.title) is unmuted")) { l in
            if ban { l.bans.removeAll { $0.id == e.id } } else { l.mutes.removeAll { $0.id == e.id } }
        }
    }

    private func write(message commit: String, done: String, _ edit: @escaping (inout AvraMod.Lists) -> Void) {
        Task {
            do {
                let l = try await AvraMod.change(message: commit, edit)
                await MainActor.run {
                    AvraMod.setLists(l)
                    lists = l
                    message = done
                    busy = false
                }
            } catch {
                let text = (error as? AvraMod.GitHubError)?.message ?? error.localizedDescription
                await MainActor.run {
                    message = L("Не удалось сохранить: ", "Could not save: ") + text
                    busy = false
                }
            }
        }
    }
}
