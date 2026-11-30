import Foundation
import UIKit
import SwiftUI
import Display
import TelegramCore
import AccountContext

/// The «Avragram» submenu of a chat's long-press menu: spam into this chat, voice changer, fun,
/// and in a private chat a chess or sea battle challenge.
enum AvraChatMenuProvider {
    static func install() {
        AvraChatMenu.provider = { context, peer in
            items(context: context, peer: peer)
        }
    }

    private static func items(context: AccountContext, peer: EnginePeer) -> [AvraChatMenuItem] {
        let presentationData = context.sharedContext.currentPresentationData.with { $0 }
        var out: [AvraChatMenuItem] = []
        out.append(AvraChatMenuItem(title: L("Спам сюда", "Spam here"), icon: "paperplane") { push in
            push(SGSwiftUIControllerFactory.make(title: L("Спам", "Spam"), context: context, presentationData: presentationData) {
                AvraSpamScreen(context: context, initialPeer: peer)
            })
        })
        out.append(AvraChatMenuItem(title: "Voice changer", icon: "waveform") { push in
            push(SGSwiftUIControllerFactory.make(title: "Voice changer", context: context, presentationData: presentationData) {
                AvraVoiceScreen()
            })
        })
        if case let .user(user) = peer, user.botInfo == nil, peer.id != context.account.peerId {
            let name = user.addressName.map { "@" + $0 } ?? peer.debugDisplayTitle
            out.append(AvraChatMenuItem(title: L("Вызвать на шахматы", "Challenge to chess"), icon: "crown") { push in
                let g = AvraChessNet.invite(peer: AvraOnline.userId(peer.id), name: name, tc: 2, color: 0)
                push(SGSwiftUIControllerFactory.make(title: "AvraChess", context: context, presentationData: presentationData) {
                    AvraChessOnlineGameScreen(gameId: g.id, cardKind: "")
                })
            })
            out.append(AvraChatMenuItem(title: L("Вызвать на шашки", "Challenge to draughts"), icon: "circle.grid.2x2") { push in
                let g = AvraDraughtsNet.invite(peer: AvraOnline.userId(peer.id), name: name, tc: 2, color: 0, ranked: true)
                push(SGSwiftUIControllerFactory.make(title: L("Шашки", "Draughts"), context: context, presentationData: presentationData) {
                    AvraDraughtsOnlineGameScreen(gameId: g.id)
                })
            })
            out.append(AvraChatMenuItem(title: L("Морской бой", "Sea battle"), icon: "ferry") { push in
                let g = AvraSeaNet.invite(peer: AvraOnline.userId(peer.id), name: name, fleet: AvraSeaBoard.random())
                push(SGSwiftUIControllerFactory.make(title: L("Морской бой", "Sea battle"), context: context, presentationData: presentationData) {
                    AvraSeaOnlineScreen(gameId: g.id)
                })
            })
        }
        out.append(AvraChatMenuItem(title: L("Развлекуха…", "Fun…"), icon: "gamecontroller") { push in
            push(avragramSettingsController(context: context))
        })
        return out
    }
}
