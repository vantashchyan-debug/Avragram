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
