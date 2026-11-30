import Foundation
import UIKit
import Display
import TelegramCore

/// Avragram: one row of the «Avragram» submenu in a chat's long-press menu in the chat list.
public struct AvraChatMenuItem {
    public let title: String
    /// SF Symbol name
    public let icon: String
    /// Runs after the menu closes; `push` shows a screen on the chat list's navigation stack.
    public let action: (_ push: @escaping (ViewController) -> Void) -> Void

    public init(title: String, icon: String, action: @escaping (_ push: @escaping (ViewController) -> Void) -> Void) {
        self.title = title
        self.icon = icon
        self.action = action
    }
}

/// Filled by AvraUI when an account becomes active; ChatListUI only reads it (no dependency on AvraUI).
public enum AvraChatMenu {
    public static var provider: ((AccountContext, EnginePeer) -> [AvraChatMenuItem])?
}

/// Avragram trusted pair: the line shown instead of "online / last seen" in the chat header with the
/// partner ("✍️ typing → X", "💬 in the chat with X"). Filled by AvraUI; the header re-reads it when
/// `changed` is posted.
public enum AvraPairHeader {
    public static let changed = Notification.Name("AvraPairChanged")
    public static var subtitle: ((EnginePeer.Id) -> String?)?
}
