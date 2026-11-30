import Foundation
import UIKit
import AVFoundation
import SwiftUI
import PhotosUI
import SGSwiftUI

/// The launch video (port of Android AvraIntro): one of the three Avragram videos, shuffled so the
/// same one never plays twice in a row, or your own video / photo with a chosen duration.
/// Tap to skip. Shown over the app window once per launch.
public enum AvraIntro {
    static let enabledKey = "avra.intro.enabled", shuffleKey = "avra.intro.shuffle", typeKey = "avra.intro.type"
    static let photoSecondsKey = "avra.intro.photoSeconds", lastKey = "avra.intro.last"
    static let videos = ["avra_intro", "avra_intro2", "avra_intro3"]
    private static var shown = false

    static var enabled: Bool {
        get { UserDefaults.standard.object(forKey: enabledKey) as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: enabledKey) }
    }
    static var shuffle: Bool {
        get { UserDefaults.standard.object(forKey: shuffleKey) as? Bool ?? true }
        set { UserDefaults.standard.set(newValue, forKey: shuffleKey) }
    }
    /// 0 Avragram videos, 1 own video, 2 own photo, 3 own videos shuffled
    static var type: Int {
        get { UserDefaults.standard.integer(forKey: typeKey) }
        set { UserDefaults.standard.set(newValue, forKey: typeKey) }
    }
    static var photoSeconds: Int {
        get { max(1, min(10, UserDefaults.standard.object(forKey: photoSecondsKey) as? Int ?? 3)) }
        set { UserDefaults.standard.set(newValue, forKey: photoSecondsKey) }
    }

    static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("avra_intro", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }
    static var customVideo: URL { directory.appendingPathComponent("intro.mov") }
    static var shuffleDirectory: URL {
        let dir = directory.appendingPathComponent("shuffle", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }
    static var shuffleVideos: [URL] {
        ((try? FileManager.default.contentsOfDirectory(at: shuffleDirectory, includingPropertiesForKeys: nil)) ?? [])
            .filter { !$0.lastPathComponent.hasPrefix(".") }
            .sorted { $0.lastPathComponent < $1.lastPathComponent }
    }
    /// One of your own videos, never the same one twice in a row.
    static func pickOwnVideo() -> URL? {
        let all = shuffleVideos
        guard !all.isEmpty else { return nil }
        let last = UserDefaults.standard.string(forKey: lastKey)
        let pick = all.filter { $0.lastPathComponent != last }.randomElement() ?? all[0]
        UserDefaults.standard.set(pick.lastPathComponent, forKey: lastKey)
        return pick
    }
    static func addShuffleVideo(_ url: URL) -> Bool {
        let ext = url.pathExtension.isEmpty ? "mov" : url.pathExtension
        let target = shuffleDirectory.appendingPathComponent("\(Int(Date().timeIntervalSince1970 * 1000))-\(UUID().uuidString.prefix(6)).\(ext)")
        return (try? FileManager.default.copyItem(at: url, to: target)) != nil
    }
    static func removeShuffleVideo(_ url: URL) {
        try? FileManager.default.removeItem(at: url)
    }
    static var customPhoto: URL { directory.appendingPathComponent("intro.jpg") }

    static func pickVideo() -> URL? {
        var name = videos[0]
        if shuffle {
            let last = UserDefaults.standard.string(forKey: lastKey)
            name = videos.filter { $0 != last }.randomElement() ?? videos[0]
            UserDefaults.standard.set(name, forKey: lastKey)
        }
        return Bundle.main.url(forResource: name, withExtension: "mp4")
    }

    /// The intro has its own window above the app: Telegram's window routes touches through its own
    /// hitTest, so a view added to it never got the skip tap.
    private static var introWindow: UIWindow?

    /// Called once the main window is visible.
    public static func show(in window: UIWindow) {
        NSLog("[Avra] launch hook reached")
        if AvraDemo.showIfRequested(in: window) { return }
        guard !shown, enabled else { return }
        shown = true
        let view = AvraIntroView(frame: window.bounds)
        view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        if type == 2, let image = UIImage(contentsOfFile: customPhoto.path) {
            view.showPhoto(image, seconds: photoSeconds)
        } else if type == 3, let url = pickOwnVideo() {
            view.playVideo(url)
        } else if type == 1, FileManager.default.fileExists(atPath: customVideo.path) {
            view.playVideo(customVideo)
        } else if let url = pickVideo() {
            view.playVideo(url)
        } else {
            return
        }
        guard let scene = window.windowScene else {
            window.addSubview(view)
            return
        }
        let host = UIWindow(windowScene: scene)
        host.frame = window.bounds
        host.windowLevel = .alert + 1
        host.backgroundColor = .clear
        let controller = AvraIntroController()
        controller.view.backgroundColor = .clear
        view.frame = controller.view.bounds
        controller.view.addSubview(view)
        host.rootViewController = controller
        host.isHidden = false
        view.onFinish = {
            introWindow?.isHidden = true
            introWindow = nil
        }
        introWindow = host
    }

    /// Plays the intro on demand (preview in settings).
    static func preview() {
        let windows = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.windows.first { $0.isKeyWindow } }
        guard let window = windows.first else { return }
        shown = false
        show(in: window)
    }

    /// Saves a picked file as your own intro; returns false if it could not be read.
    static func importFile(_ url: URL, photo: Bool) -> Bool {
        let target = photo ? customPhoto : customVideo
        try? FileManager.default.removeItem(at: target)
        do {
            if photo {
                guard let data = try? Data(contentsOf: url), let image = UIImage(data: data), let jpeg = image.jpegData(compressionQuality: 0.9) else { return false }
                try jpeg.write(to: target, options: .completeFileProtectionUntilFirstUserAuthentication)
            } else {
                try FileManager.default.copyItem(at: url, to: target)
            }
            type = photo ? 2 : 1
            return true
        } catch {
            return false
        }
    }

    static func reset() {
        try? FileManager.default.removeItem(at: customVideo)
        try? FileManager.default.removeItem(at: customPhoto)
        type = 0
    }
}

private final class AvraIntroController: UIViewController {
    override var prefersStatusBarHidden: Bool { true }
}

final class AvraIntroView: UIView {
    var onFinish: (() -> Void)?
    private var player: AVPlayer?
    private var layerView: AVPlayerLayer?
    private var finished = false
    private var statusObservation: NSKeyValueObservation?

    override init(frame: CGRect) {
        super.init(frame: frame)
        backgroundColor = .black
        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(skip)))
        let hint = UILabel()
        hint.text = L("Нажми, чтобы пропустить", "Tap to skip")
        hint.font = .systemFont(ofSize: 13, weight: .medium)
        hint.textColor = UIColor.white.withAlphaComponent(0.75)
        hint.textAlignment = .center
        hint.layer.shadowColor = UIColor.black.cgColor
        hint.layer.shadowOpacity = 0.6
        hint.layer.shadowRadius = 3
        hint.layer.shadowOffset = .zero
        hint.translatesAutoresizingMaskIntoConstraints = false
        hint.alpha = 0
        addSubview(hint)
        NSLayoutConstraint.activate([
            hint.centerXAnchor.constraint(equalTo: centerXAnchor),
            hint.bottomAnchor.constraint(equalTo: safeAreaLayoutGuide.bottomAnchor, constant: -18)
        ])
        UIView.animate(withDuration: 0.4, delay: 0.8, options: [], animations: { hint.alpha = 1 })
        self.hint = hint
    }
    private var hint: UILabel?

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    func playVideo(_ url: URL) {
        try? AVAudioSession.sharedInstance().setCategory(.ambient, options: [.mixWithOthers])
        let player = AVPlayer(url: url)
        let layer = AVPlayerLayer(player: player)
        // the whole video stays on screen (bars if its shape differs from the screen's)
        layer.videoGravity = .resizeAspect
        layer.frame = bounds
        self.layer.insertSublayer(layer, at: 0)
        self.player = player
        self.layerView = layer
        NotificationCenter.default.addObserver(self, selector: #selector(skip), name: .AVPlayerItemDidPlayToEndTime, object: player.currentItem)
        NotificationCenter.default.addObserver(self, selector: #selector(skip), name: .AVPlayerItemFailedToPlayToEndTime, object: player.currentItem)
        // a file that cannot be played must never leave a black screen
        statusObservation = player.currentItem?.observe(\.status, options: [.new]) { [weak self] item, _ in
            if item.status == .failed {
                DispatchQueue.main.async { self?.skip() }
            }
        }
        player.play()
        // never keep the app hidden longer than 12 s, whatever the file
        DispatchQueue.main.asyncAfter(deadline: .now() + 12) { [weak self] in self?.skip() }
        // nothing started after 3 s (no video decoder, broken file): go on to the app
        DispatchQueue.main.asyncAfter(deadline: .now() + 3) { [weak self] in
            guard let self = self, let player = self.player else { return }
            if player.currentItem?.status != .readyToPlay || player.currentTime().seconds <= 0 { self.skip() }
        }
    }

    func showPhoto(_ image: UIImage, seconds: Int) {
        let iv = UIImageView(image: image)
        iv.contentMode = .scaleAspectFit
        iv.frame = bounds
        iv.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        iv.clipsToBounds = true
        insertSubview(iv, at: 0)
        DispatchQueue.main.asyncAfter(deadline: .now() + .seconds(seconds)) { [weak self] in self?.skip() }
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        layerView?.frame = bounds
    }

    @objc private func skip() {
        guard !finished else { return }
        finished = true
        statusObservation = nil
        NotificationCenter.default.removeObserver(self)
        UIView.animate(withDuration: 0.35, animations: { self.alpha = 0 }, completion: { _ in
            self.player?.pause()
            self.removeFromSuperview()
            self.onFinish?()
        })
    }
}

/// Avragram → Launch video.
struct AvraIntroSettingsScreen: View {
    @Environment(\.sgTheme) var theme
    @State var enabled = AvraIntro.enabled
    @State var shuffle = AvraIntro.shuffle
    @State var type = AvraIntro.type
    @State var seconds = Double(AvraIntro.photoSeconds)
    @State var picking: Int? = nil
    @State var message: String? = nil
    @State var ownVideos: [URL] = AvraIntro.shuffleVideos
    /// "Video from <date it was added>" (the file name starts with the time in ms).
    static func videoTitle(_ url: URL) -> String {
        let name = url.deletingPathExtension().lastPathComponent
        let prefix = name.split(separator: "-").first.map(String.init) ?? ""
        guard let ms = Double(prefix) else { return "🎞 " + name }
        let date = Date(timeIntervalSince1970: ms / 1000)
        return "🎞 " + L("Видео от ", "Video from ") + dateFormatter.string(from: date)
    }
    static let dateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.dateStyle = .short
        f.timeStyle = .short
        return f
    }()

    var body: some View {
        Form {
            Section {
                Toggle(L("Видео при запуске", "Launch video"), isOn: $enabled).onChange(of: enabled) { AvraIntro.enabled = $0 }
            }
            Section(header: Text(L("Что показывать", "What to show"))) {
                Picker(L("Заставка", "Intro"), selection: $type) {
                    Text(L("Видео Avragram", "Avragram videos")).tag(0)
                    Text(L("Своё видео", "My video")).tag(1)
                    Text(L("Своё фото", "My photo")).tag(2)
                    Text(L("Свои видео вперемешку", "My videos, shuffled")).tag(3)
                }
                .pickerStyle(.inline)
                .onChange(of: type) { AvraIntro.type = $0 }
                if type == 0 {
                    Toggle(L("Перемешивать видео", "Shuffle videos"), isOn: $shuffle).onChange(of: shuffle) { AvraIntro.shuffle = $0 }
                }
                if type == 1 {
                    Button(L("Выбрать видео", "Choose video")) { picking = 1 }
                }
                if type == 3 {
                    ForEach(ownVideos, id: \.self) { url in
                        HStack {
                            Text(Self.videoTitle(url))
                            Spacer()
                            Button(role: .destructive) {
                                AvraIntro.removeShuffleVideo(url)
                                ownVideos = AvraIntro.shuffleVideos
                            } label: { Image(systemName: "trash") }
                            .buttonStyle(.borderless)
                        }
                    }
                    Button(L("Добавить видео", "Add videos")) { picking = 3 }
                    if ownVideos.count < 2 {
                        Text(L("Добавь хотя бы два видео — они будут чередоваться, одно и то же не повторится два раза подряд.", "Add at least two videos: they take turns and the same one never plays twice in a row.")).font(.footnote).foregroundColor(theme.secondaryTextColor)
                    }
                }
                if type == 2 {
                    Button(L("Выбрать фото", "Choose photo")) { picking = 2 }
                    Stepper(L("Показывать \(Int(seconds)) с", "Show for \(Int(seconds)) s"), value: $seconds, in: 1...10).onChange(of: seconds) { AvraIntro.photoSeconds = Int($0) }
                }
            }
            Section {
                Button(L("Посмотреть заставку", "Preview")) { AvraIntro.preview() }
                Button(L("Сбросить на видео Avragram", "Reset to Avragram videos"), role: .destructive) {
                    AvraIntro.reset()
                    type = 0
                }
            }
            if let message = message {
                Section { Text(message).font(.footnote) }
            }
        }
        .sheet(item: Binding(get: { picking.map { AvraPickKind(id: $0) } }, set: { picking = $0?.id })) { kind in
            if kind.id == 3 {
                AvraMediaPicker(photo: false, limit: 0, doneMany: { urls in
                    picking = nil
                    let added = urls.filter { AvraIntro.addShuffleVideo($0) }.count
                    ownVideos = AvraIntro.shuffleVideos
                    if !urls.isEmpty {
                        message = added == urls.count ? L("Добавлено видео: \(added)", "Videos added: \(added)") : L("Не удалось прочитать часть файлов", "Some files could not be read")
                    }
                }) { _ in }
            } else {
                AvraMediaPicker(photo: kind.id == 2) { url in
                    picking = nil
                    guard let url = url else { return }
                    message = AvraIntro.importFile(url, photo: kind.id == 2) ? L("Готово: заставка заменена", "Done: the intro is replaced") : L("Не удалось прочитать файл", "Could not read the file")
                    type = AvraIntro.type
                }
            }
        }
        .sgNavigationTitle(L("Видео при запуске", "Launch video"))
    }
}

struct AvraPickKind: Identifiable { let id: Int }

/// System photo / video picker (no photo library permission needed).
struct AvraMediaPicker: UIViewControllerRepresentable {
    let photo: Bool
    /// 1 = one file (done), 0 = any number (doneMany)
    var limit: Int = 1
    var doneMany: (([URL]) -> Void)? = nil
    let done: (URL?) -> Void

    func makeUIViewController(context: Context) -> PHPickerViewController {
        var config = PHPickerConfiguration()
        config.filter = photo ? .images : .videos
        config.selectionLimit = limit
        let picker = PHPickerViewController(configuration: config)
        picker.delegate = context.coordinator
        return picker
    }

    func updateUIViewController(_ uiViewController: PHPickerViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, PHPickerViewControllerDelegate {
        let parent: AvraMediaPicker
        init(_ parent: AvraMediaPicker) { self.parent = parent }

        func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
            if let doneMany = parent.doneMany {
                let type = parent.photo ? "public.image" : "public.movie"
                let group = DispatchGroup()
                let lock = NSLock()
                var copies: [URL] = []
                for result in results {
                    group.enter()
                    result.itemProvider.loadFileRepresentation(forTypeIdentifier: type) { url, _ in
                        if let url = url {
                            let tmp = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "." + url.pathExtension)
                            if (try? FileManager.default.copyItem(at: url, to: tmp)) != nil {
                                lock.lock(); copies.append(tmp); lock.unlock()
                            }
                        }
                        group.leave()
                    }
                }
                group.notify(queue: .main) { doneMany(copies) }
                return
            }
            guard let provider = results.first?.itemProvider else {
                parent.done(nil)
                return
            }
            let type = parent.photo ? "public.image" : "public.movie"
            provider.loadFileRepresentation(forTypeIdentifier: type) { url, _ in
                // the file is deleted when this block returns: copy it first
                var copy: URL? = nil
                if let url = url {
                    let tmp = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString + "." + url.pathExtension)
                    if (try? FileManager.default.copyItem(at: url, to: tmp)) != nil { copy = tmp }
                }
                let result = copy
                DispatchQueue.main.async { self.parent.done(result) }
            }
        }
    }
}
