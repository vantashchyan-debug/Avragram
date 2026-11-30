import Foundation
import UIKit
import Display
import AsyncDisplayKit
import ChatMessageItemView

/// Avragram: a double tap on an empty part of a chat shows the next photo of the wallpaper shuffle
/// (theme ⚙︎ → Wallpaper → photos, trigger "tap" or "both"). A double tap on a message is left to
/// Telegram (quick reaction).
final class AvraWallTapHandler: NSObject, UIGestureRecognizerDelegate {
    private weak var listNode: ChatHistoryListNodeImpl?

    init(listNode: ChatHistoryListNodeImpl) {
        self.listNode = listNode
        super.init()
        let recognizer = UITapGestureRecognizer(target: self, action: #selector(self.tapped(_:)))
        recognizer.numberOfTapsRequired = 2
        recognizer.cancelsTouchesInView = false
        recognizer.delaysTouchesEnded = false
        recognizer.delegate = self
        listNode.view.addGestureRecognizer(recognizer)
    }

    @objc private func tapped(_ recognizer: UITapGestureRecognizer) {
        guard recognizer.state == .ended, let list = self.listNode else {
            return
        }
        guard let wall = UserDefaults.standard.dictionary(forKey: "avra.wall"), wall["mode"] as? String == "photos", (wall["trigger"] as? String ?? "tap") != "timer" else {
            return
        }
        let point = recognizer.location(in: list.view)
        var onMessage = false
        list.forEachVisibleItemNode { node in
            if onMessage {
                return
            }
            guard let item = node as? ChatMessageItemView else {
                return
            }
            if let source = item.getMessageContextSourceNode(stableId: nil) {
                let rect = source.view.convert(source.contentRect, to: list.view)
                if rect.insetBy(dx: -6.0, dy: -6.0).contains(point) {
                    onMessage = true
                }
            } else if item.view.convert(item.bounds, to: list.view).contains(point) {
                onMessage = true
            }
        }
        if !onMessage {
            NotificationCenter.default.post(name: Notification.Name("AvraWallpaperNextPhoto"), object: nil)
        }
    }

    func gestureRecognizer(_ gestureRecognizer: UIGestureRecognizer, shouldRecognizeSimultaneouslyWith otherGestureRecognizer: UIGestureRecognizer) -> Bool {
        return true
    }
}
