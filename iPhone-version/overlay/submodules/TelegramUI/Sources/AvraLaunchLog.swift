import Foundation
import UIKit

/// Avragram: a record of the launch steps. If the first screen has not appeared 12 seconds after launch
/// (the "black screen"), the steps are shown on screen so the stuck one can be seen and copied, and they are
/// also kept in Documents/avragram-launch.log.
enum AvraLaunchLog {
    private static var lines: [String] = []
    private static let lock = NSLock()
    private static let start = CFAbsoluteTimeGetCurrent()
    static var done = false
    private static var window: UIWindow?

    static func mark(_ s: String) {
        NSLog("%@", s)
        let line = String(format: "%6.2f  ", CFAbsoluteTimeGetCurrent() - start) + s
        lock.lock()
        lines.append(line)
        if lines.count > 300 { lines.removeFirst(lines.count - 300) }
        let all = lines.joined(separator: "\n")
        lock.unlock()
        if let dir = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask).first {
            try? all.write(to: dir.appendingPathComponent("avragram-launch.log"), atomically: true, encoding: .utf8)
        }
    }

    static func startWatchdog() {
        DispatchQueue.main.asyncAfter(deadline: .now() + 12.0) {
            if !done { show() }
        }
    }

    private static func text() -> String {
        lock.lock()
        defer { lock.unlock() }
        let info = Bundle.main.infoDictionary
        let head = "Avragram \(info?["CFBundleShortVersionString"] as? String ?? "?") (\(info?["CFBundleVersion"] as? String ?? "?")), iOS \(UIDevice.current.systemVersion), bundle \(Bundle.main.bundleIdentifier ?? "?")"
        return head + "\n" + lines.joined(separator: "\n")
    }

    private static func show() {
        guard window == nil, let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first else { return }
        let w = UIWindow(windowScene: scene)
        w.windowLevel = .alert + 1
        let vc = UIViewController()
        vc.view.backgroundColor = UIColor(white: 0.06, alpha: 1)
        let title = UILabel()
        title.text = "Avragram не смог запуститься. Сделай скриншот или нажми «Скопировать» и отправь разработчику."
        title.numberOfLines = 0
        title.textColor = .white
        title.font = .boldSystemFont(ofSize: 15)
        let log = UITextView()
        log.isEditable = false
        log.backgroundColor = .clear
        log.textColor = UIColor(red: 0.6, green: 1, blue: 0.6, alpha: 1)
        log.font = .monospacedSystemFont(ofSize: 11, weight: .regular)
        log.text = text()
        let copy = UIButton(type: .system)
        copy.setTitle("Скопировать", for: .normal)
        copy.titleLabel?.font = .boldSystemFont(ofSize: 17)
        copy.addAction(UIAction { _ in UIPasteboard.general.string = text() }, for: .touchUpInside)
        let close = UIButton(type: .system)
        close.setTitle("Закрыть", for: .normal)
        close.titleLabel?.font = .systemFont(ofSize: 17)
        close.addAction(UIAction { _ in
            window?.isHidden = true
            window = nil
        }, for: .touchUpInside)
        let buttons = UIStackView(arrangedSubviews: [copy, close])
        buttons.distribution = .fillEqually
        let stack = UIStackView(arrangedSubviews: [title, log, buttons])
        stack.axis = .vertical
        stack.spacing = 10
        stack.translatesAutoresizingMaskIntoConstraints = false
        vc.view.addSubview(stack)
        let g = vc.view.safeAreaLayoutGuide
        NSLayoutConstraint.activate([
            stack.leadingAnchor.constraint(equalTo: g.leadingAnchor, constant: 16),
            stack.trailingAnchor.constraint(equalTo: g.trailingAnchor, constant: -16),
            stack.topAnchor.constraint(equalTo: g.topAnchor, constant: 12),
            stack.bottomAnchor.constraint(equalTo: g.bottomAnchor, constant: -12),
            buttons.heightAnchor.constraint(equalToConstant: 44)
        ])
        w.rootViewController = vc
        w.makeKeyAndVisible()
        window = w
        // keep the list fresh while it is open
        Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { t in
            guard window != nil else { t.invalidate(); return }
            log.text = text()
        }
    }
}
