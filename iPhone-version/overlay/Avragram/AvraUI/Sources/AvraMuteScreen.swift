import Foundation
import SwiftUI
import SGSwiftUI
import SwiftSignalKit
import Postbox
import TelegramCore
import AccountContext

/// Mute (port of Android AvraMute): new private messages of a muted person are deleted for both
/// sides the moment they arrive and never show up here; a local copy goes to "Said behind your back".
struct AvraMuteScreen: View {
    let context: AccountContext
    @Environment(\.sgTheme) var theme
    @Environment(\.sgNavigation) var navigation
    @State var muted: [EnginePeer] = []

    var body: some View {
        Form {
            Section {
                Button(L("Замутить человека", "Mute someone")) { pick() }
            }
            Section(header: Text(L("Замученные · Сказано за спиной", "Muted · Said behind your back"))) {
                if muted.isEmpty { Text(L("Никого", "Nobody")).foregroundColor(theme.secondaryTextColor) }
                ForEach(muted, id: \.id) { peer in
                    HStack {
                        Button(action: {
                            navigation?.push(title: peer.debugDisplayTitle) { AvraBehindScreen(peerId: peer.id) }
                        }) {
                            VStack(alignment: .leading) {
                                Text(peer.debugDisplayTitle).foregroundColor(theme.primaryTextColor)
                                Text(L("Сообщений за спиной: \(AvraMute.behind(peer.id).count)", "Messages behind your back: \(AvraMute.behind(peer.id).count)")).font(.footnote).foregroundColor(theme.secondaryTextColor)
                            }
                        }
                        Spacer()
                        Button(L("Размутить", "Unmute")) {
                            _ = AvraMute.toggle(peer.id)
                            load()
                        }.buttonStyle(.bordered)
                    }
                }
            }
            Section {
                Text(L("Мут работает в личных чатах. Новое сообщение замученного удаляется у вас обоих сразу, как приходит: у тебя оно не появляется ни в чате, ни в уведомлениях. Копия текста хранится только на этом телефоне. Старые сообщения остаются.", "Mute works in private chats. A muted person's new message is deleted for both of you as soon as it arrives: it never shows up in the chat or in notifications. A copy of the text is kept only on this phone. Older messages stay."))
                    .font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
        }
        .onAppear { load() }
        .sgNavigationTitle(L("Мут", "Mute"))
    }

    private func load() {
        let ids = Array(AvraMessageHook.shared.mutedPeers)
        let _ = (context.engine.data.get(EngineDataMap(ids.map { TelegramEngine.EngineData.Item.Peer.Peer(id: $0) }))
        |> deliverOnMainQueue).start(next: { map in
            muted = ids.compactMap { map[$0] ?? nil }
        })
    }

    private func pick() {
        let controller = context.sharedContext.makePeerSelectionController(PeerSelectionControllerParams(context: context, filter: [.onlyPrivateChats], hasChatListSelector: true, hasContactSelector: true, hasGlobalSearch: false, title: L("Кого замутить", "Who to mute")))
        controller.peerSelected = { [weak controller] peer, _ in
            controller?.dismiss()
            guard case .user = peer, peer.id != context.account.peerId, !AvraMute.isMuted(peer.id) else { return }
            _ = AvraMute.toggle(peer.id)
            load()
        }
        navigation?.push(controller)
    }
}

struct AvraBehindScreen: View {
    let peerId: PeerId
    @Environment(\.sgTheme) var theme

    var body: some View {
        let items = AvraMute.behind(peerId)
        List {
            if items.isEmpty { Text(L("Пока ничего", "Nothing yet")).foregroundColor(theme.secondaryTextColor) }
            ForEach(Array(items.enumerated().reversed()), id: \.offset) { item in
                Text(item.element).textSelection(.enabled)
            }
        }
        .sgNavigationTitle(L("Сказано за спиной", "Said behind your back"))
    }
}
