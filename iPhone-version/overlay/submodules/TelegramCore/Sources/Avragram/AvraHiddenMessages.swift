import Foundation
import Postbox
import SwiftSignalKit
internal import TelegramApi
import MtProtoKit

/// Avragram: hidden service messages of the online games (AvraChess "#avrachess", AvraSea "#avrasea"),
/// the same protocol as the Android app, and the mute feature.
///
/// Every new private message passes `AvraMessageHook` before it is stored. The handler (set by the
/// Avragram UI module) applies game messages and returns true for them: such a message is never
/// stored, shown or notified. Messages are only inspected, never executed: the handler parses a fixed
/// key=value format.
public final class AvraMessageHook {
    public static let shared = AvraMessageHook()

    private let lock = NSLock()
    private var currentHandler: ((PeerId, Int32, Bool, String, Int32) -> Bool)?
    private var currentMuted: Set<PeerId> = Set()
    private var currentModMuted: [Int64: Int32] = [:]
    private var currentSendBlocked: (() -> Bool)?
    private var currentForwarded: ((PeerId, [MessageId]) -> Void)?

    private init() {
    }

    /// (peer, message id, outgoing, text, date) -> drop the message
    public var handler: ((PeerId, Int32, Bool, String, Int32) -> Bool)? {
        get {
            self.lock.lock()
            defer { self.lock.unlock() }
            return self.currentHandler
        }
        set {
            self.lock.lock()
            self.currentHandler = newValue
            self.lock.unlock()
        }
    }

    /// Developer moderation (moderation.json): user id → muted since (unix time). Their new messages
    /// sent after that are dropped in every chat.
    public var modMuted: [Int64: Int32] {
        get {
            self.lock.lock()
            defer { self.lock.unlock() }
            return self.currentModMuted
        }
        set {
            self.lock.lock()
            self.currentModMuted = newValue
            self.lock.unlock()
        }
    }

    /// Returns true when this account may not send (muted by the developer); it shows the notice itself.
    public var sendBlocked: (() -> Bool)? {
        get {
            self.lock.lock()
            defer { self.lock.unlock() }
            return self.currentSendBlocked
        }
        set {
            self.lock.lock()
            self.currentSendBlocked = newValue
            self.lock.unlock()
        }
    }

    /// (destination chat, source messages) of every forward this account sends (trusted pair).
    public var forwarded: ((PeerId, [MessageId]) -> Void)? {
        get {
            self.lock.lock()
            defer { self.lock.unlock() }
            return self.currentForwarded
        }
        set {
            self.lock.lock()
            self.currentForwarded = newValue
            self.lock.unlock()
        }
    }

    /// People whose new messages go to the handler whatever they say (mute).
    public var mutedPeers: Set<PeerId> {
        get {
            self.lock.lock()
            defer { self.lock.unlock() }
            return self.currentMuted
        }
        set {
            self.lock.lock()
            self.currentMuted = newValue
            self.lock.unlock()
        }
    }
}

func avraFilterHiddenMessages(_ messages: [StoreMessage]) -> [StoreMessage] {
    let modMuted = AvraMessageHook.shared.modMuted
    var messages = messages
    if !modMuted.isEmpty {
        messages = messages.filter { message in
            guard message.flags.contains(.Incoming), let author = message.authorId, let since = modMuted[author.id._internalGetInt64Value()] else {
                return true
            }
            return message.timestamp < since
        }
    }
    guard let handler = AvraMessageHook.shared.handler else {
        return messages
    }
    let muted = AvraMessageHook.shared.mutedPeers
    return messages.filter { message in
        guard case let .Id(id) = message.id, id.peerId.namespace == Namespaces.Peer.CloudUser, id.namespace == Namespaces.Message.Cloud else {
            return true
        }
        let incoming = message.flags.contains(.Incoming)
        if !message.text.contains("#avra") && !(incoming && muted.contains(id.peerId)) {
            return true
        }
        return !handler(id.peerId, id.id, !incoming, message.text, message.timestamp)
    }
}

/// Sends a silent text message without creating a local copy (the game protocol).
public func avraSendHiddenMessage(account: Account, peerId: PeerId, text: String) -> Signal<Never, NoError> {
    return account.postbox.transaction { transaction -> Api.InputPeer? in
        return transaction.getPeer(peerId).flatMap(apiInputPeer)
    }
    |> mapToSignal { inputPeer -> Signal<Never, NoError> in
        guard let inputPeer = inputPeer else {
            return .complete()
        }
        var randomId: Int64 = 0
        arc4random_buf(&randomId, 8)
        // no_webpage (1 << 1), silent (1 << 5)
        let flags: Int32 = (1 << 1) | (1 << 5)
        return account.network.request(Api.functions.messages.sendMessage(flags: flags, peer: inputPeer, replyTo: nil, message: text, randomId: randomId, replyMarkup: nil, entities: nil, scheduleDate: nil, scheduleRepeatPeriod: nil, sendAs: nil, quickReplyShortcut: nil, effect: nil, allowPaidStars: nil, suggestedPost: nil, richMessage: nil))
        |> ignoreValues
        |> `catch` { _ -> Signal<Never, NoError> in
            return .complete()
        }
    }
}

/// Deletes private-chat messages for both sides by id (they were never stored here).
public func avraDeleteHiddenMessages(account: Account, ids: [Int32]) -> Signal<Never, NoError> {
    if ids.isEmpty {
        return .complete()
    }
    let stateManager = account.stateManager
    return account.network.request(Api.functions.messages.deleteMessages(flags: 1, id: ids))
    |> map { result -> Api.messages.AffectedMessages? in
        return result
    }
    |> `catch` { _ -> Signal<Api.messages.AffectedMessages?, NoError> in
        return .single(nil)
    }
    |> mapToSignal { result -> Signal<Never, NoError> in
        if let result = result {
            switch result {
            case let .affectedMessages(affectedMessagesData):
                stateManager?.addUpdateGroups([.updatePts(pts: affectedMessagesData.pts, ptsCount: affectedMessagesData.ptsCount)])
            }
        }
        return .complete()
    }
}

/// Avragram: keep messages that others delete (Avragram → Privacy). Deletions that arrive from the
/// server are skipped; the ids are remembered so they can be shown as deleted.
public enum AvraKeepDeleted {
    public static var enabled: Bool {
        get {
            return UserDefaults.standard.bool(forKey: "avra.keepDeleted")
        }
        set {
            UserDefaults.standard.set(newValue, forKey: "avra.keepDeleted")
        }
    }

    private static let lock = NSLock()
    private static var cachedGlobal: Set<Int32>?
    private static var cachedOther: Set<String>?

    static func remember(globalIds: [Int32]) {
        lock.lock()
        defer { lock.unlock() }
        var list = UserDefaults.standard.array(forKey: "avra.deleted.global") as? [Int] ?? []
        list.append(contentsOf: globalIds.map { Int($0) })
        UserDefaults.standard.set(Array(list.suffix(5000)), forKey: "avra.deleted.global")
        cachedGlobal = nil
    }

    static func remember(messageIds: [MessageId]) {
        lock.lock()
        defer { lock.unlock() }
        var list = UserDefaults.standard.array(forKey: "avra.deleted.channel") as? [String] ?? []
        list.append(contentsOf: messageIds.map { "\($0.peerId.toInt64()):\($0.id)" })
        UserDefaults.standard.set(Array(list.suffix(5000)), forKey: "avra.deleted.channel")
        cachedOther = nil
    }

    /// A message the other side deleted that was kept here (shown with 🗑 next to its time).
    public static func isDeleted(_ id: MessageId) -> Bool {
        guard id.namespace == Namespaces.Message.Cloud else {
            return false
        }
        lock.lock()
        defer { lock.unlock() }
        if cachedGlobal == nil {
            cachedGlobal = Set((UserDefaults.standard.array(forKey: "avra.deleted.global") as? [Int] ?? []).map { Int32(truncatingIfNeeded: $0) })
        }
        if cachedOther == nil {
            cachedOther = Set(UserDefaults.standard.array(forKey: "avra.deleted.channel") as? [String] ?? [])
        }
        if id.peerId.namespace != Namespaces.Peer.CloudChannel, cachedGlobal?.contains(id.id) == true {
            return true
        }
        return cachedOther?.contains("\(id.peerId.toInt64()):\(id.id)") == true
    }

    public static var count: Int {
        return (UserDefaults.standard.array(forKey: "avra.deleted.global")?.count ?? 0) + (UserDefaults.standard.array(forKey: "avra.deleted.channel")?.count ?? 0)
    }
}

/// Avragram badge handshake: an invisible "seen emoji 🅰" typing action to a user.
public func avraSendBadgeHandshake(account: Account, peerId: PeerId) -> Signal<Never, NoError> {
    return account.postbox.transaction { transaction -> Api.InputPeer? in
        return transaction.getPeer(peerId).flatMap(apiInputPeer)
    }
    |> mapToSignal { inputPeer -> Signal<Never, NoError> in
        guard let inputPeer = inputPeer else {
            return .complete()
        }
        return account.network.request(Api.functions.messages.setTyping(flags: 0, peer: inputPeer, topMsgId: nil, action: .sendMessageEmojiInteractionSeen(.init(emoticon: AvraBadge.emoticon))))
        |> ignoreValues
        |> `catch` { _ -> Signal<Never, NoError> in
            return .complete()
        }
    }
}
