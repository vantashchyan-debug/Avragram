import Foundation
import SwiftUI
import SGSwiftUI
import TelegramCore

/// Avragram → Privacy: keep messages that others delete.
struct AvraPrivacyScreen: View {
    @Environment(\.sgTheme) var theme
    @State var keep = AvraKeepDeleted.enabled
    @State var badge = AvraBadge.enabled

    var body: some View {
        Form {
            Section {
                Toggle(L("Сохранять удалённые сообщения", "Keep deleted messages"), isOn: $keep)
                    .onChange(of: keep) { AvraKeepDeleted.enabled = $0 }
            }
            Section {
                Toggle(L("Значок 🅰 у пользователей Avragram", "🅰 badge for Avragram users"), isOn: $badge)
                    .onChange(of: badge) { AvraBadge.enabled = $0 }
                Text(L("Когда открываешь личку, Avragram незаметно спрашивает, есть ли Avragram у собеседника. Если есть, рядом с его именем в шапке чата появится 🅰. Работает вместе с Android-версией.", "When you open a private chat, Avragram quietly asks whether the other person has Avragram. If they do, 🅰 appears next to their name in the chat header. Works with the Android version too."))
                    .font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
            Section {
                Text(L("Когда собеседник удаляет сообщение, у тебя оно остаётся. Работает для сообщений, которые пришли после включения. Сохранено удалений: \(AvraKeepDeleted.count).", "When the other person deletes a message, you keep it. Works for messages that arrived after you turned this on. Deletions kept: \(AvraKeepDeleted.count)."))
                    .font(.footnote).foregroundColor(theme.secondaryTextColor)
            }
        }
        .sgNavigationTitle(L("Приватность", "Privacy"))
    }
}
