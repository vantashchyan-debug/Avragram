import Foundation
import UIKit
import AVKit
import ImageIO
import SwiftUI
import SGSwiftUI

/// Theme ⚙︎ → Wallpaper: a live MP4 wallpaper or a shuffle of your photos, per theme. The active
/// theme's settings are copied to UserDefaults "avra.wall", which the chat background reads.
enum AvraWallpaper {
    static let changed = Notification.Name("AvraWallpaperChanged")

    static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("avra_wall", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    private static func key(_ style: AvraStyle) -> String { "avra.theme.\(style.id).wall" }

    static func settings(_ style: AvraStyle) -> [String: Any] {
        UserDefaults.standard.dictionary(forKey: key(style)) ?? [:]
    }

    static func set(_ style: AvraStyle, _ field: String, _ value: Any?) {
        var s = settings(style)
        s[field] = value
        UserDefaults.standard.set(s, forKey: key(style))
        if UserDefaults.standard.string(forKey: AvraAppearance.styleKey) == style.id { writeEffective(style) }
    }

    static func writeEffective(_ style: AvraStyle) {
        UserDefaults.standard.set(settings(style), forKey: "avra.wall")
        NotificationCenter.default.post(name: changed, object: nil)
    }

    /// Copies a picked file in; returns its stored name.
    static func store(_ url: URL, ext: String) -> String? {
        let name = UUID().uuidString.prefix(8) + "." + (url.pathExtension.isEmpty ? ext : url.pathExtension.lowercased())
        let target = directory.appendingPathComponent(String(name))
        guard (try? FileManager.default.copyItem(at: url, to: target)) != nil else { return nil }
        return String(name)
    }

    /// Removes files no theme uses any more.
    static func cleanUp() {
        var used = Set<String>()
        for style in AvraStyle.all {
            let s = settings(style)
            if let v = s["video"] as? String { used.insert(v) }
            for p in (s["photos"] as? [String]) ?? [] { used.insert(p) }
        }
        for name in (try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? [] where !used.contains(name) {
            try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        }
    }
}

struct AvraWallpaperScreen: View {
    let style: AvraStyle
    @Environment(\.sgTheme) var theme
    @State var s: [String: Any] = [:]
    @State var picking: Int? = nil   // 1 video, 2 photos
    @State var message: String? = nil

    private func str(_ k: String, _ d: String) -> String { s[k] as? String ?? d }
    private func num(_ k: String, _ d: Double) -> Double { (s[k] as? NSNumber)?.doubleValue ?? d }
    private func flag(_ k: String, _ d: Bool) -> Bool { (s[k] as? NSNumber)?.boolValue ?? d }
    private func put(_ k: String, _ v: Any?) {
        AvraWallpaper.set(style, k, v)
        s = AvraWallpaper.settings(style)
    }
    private func binding(_ k: String, _ d: Double) -> Binding<Double> {
        Binding(get: { num(k, d) }, set: { put(k, $0) })
    }
    private func toggle(_ k: String, _ d: Bool) -> Binding<Bool> {
        Binding(get: { flag(k, d) }, set: { put(k, $0) })
    }
    private func choice(_ k: String, _ d: String) -> Binding<String> {
        Binding(get: { str(k, d) }, set: { put(k, $0) })
    }

    var body: some View {
        let mode = str("mode", "none")
        Form {
            Section {
                Picker("", selection: choice("mode", "none")) {
                    Text(L("Обои темы", "Theme wallpaper")).tag("none")
                    Text(L("Видео", "Video")).tag("video")
                    Text(L("Фото", "Photos")).tag("photos")
                }
                .pickerStyle(.segmented)
            }
            if mode == "video" { videoSections }
            if mode == "photos" { photoSections }
            if mode != "none" {
                Section(header: Text(L("Вид", "Look"))) {
                    sliderRow(L("Затемнение", "Dim"), "dim", 0, 0...0.8, percent: true)
                    sliderRow(L("Размытие", "Blur"), "blur", 0, 0...1, percent: true)
                    Picker(L("Заполнение", "Fill"), selection: choice("fill", "fill")) {
                        Text(L("Обрезать по экрану", "Fill the screen")).tag("fill")
                        Text(L("Вписать целиком", "Fit whole")).tag("fit")
                    }
                }
                Section(header: Text(L("Экономия", "Saving power")), footer: Text(L("Живые обои и фон чата не работают, пока чат не на экране или приложение свёрнуто.", "The live wallpaper and background run only while a chat is on screen and the app is open."))) {
                    Toggle(L("Пауза в режиме энергосбережения", "Pause in Low Power Mode"), isOn: toggle("pauseLowPower", true))
                    Toggle(L("Пауза при заряде ниже 20%", "Pause below 20% battery"), isOn: toggle("pauseBattery", true))
                }
            }
            if let message = message {
                Section { Text(message).font(.footnote) }
            }
        }
        .onAppear { s = AvraWallpaper.settings(style) }
        .onDisappear { AvraWallpaper.cleanUp() }
        .sheet(item: Binding(get: { picking.map { AvraPickKind(id: $0) } }, set: { picking = $0?.id })) { kind in
            if kind.id == 1 {
                AvraMediaPicker(photo: false) { url in
                    picking = nil
                    guard let url = url, let name = AvraWallpaper.store(url, ext: "mp4") else {
                        if url != nil { message = L("Не удалось прочитать видео", "Could not read the video") }
                        return
                    }
                    put("video", name)
                }
            } else {
                AvraMediaPicker(photo: true, limit: 0, doneMany: { urls in
                    picking = nil
                    var photos = (s["photos"] as? [String]) ?? []
                    for url in urls { if let name = AvraWallpaper.store(url, ext: "jpg") { photos.append(name) } }
                    put("photos", photos)
                }) { _ in }
            }
        }
        .sgNavigationTitle(L("Обои: ", "Wallpaper: ") + style.title)
    }

    @ViewBuilder
    private var videoSections: some View {
        Section(header: Text(L("Видео", "Video")), footer: Text(L("MP4 или MOV из галереи; звук выключен, видео идёт по кругу.", "An MP4 or MOV from your library; muted, looping."))) {
            if let name = s["video"] as? String {
                AvraLoopingVideo(url: AvraWallpaper.directory.appendingPathComponent(name), rate: Float(num("speed", 1)))
                    .frame(height: 220)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .listRowInsets(EdgeInsets(top: 8, leading: 8, bottom: 8, trailing: 8))
                Button(L("Заменить видео", "Replace video")) { picking = 1 }
            } else {
                Button(L("Выбрать видео", "Choose video")) { picking = 1 }
            }
            sliderRow(L("Скорость", "Speed"), "speed", 1, 0.25...2, percent: false)
        }
    }

    @ViewBuilder
    private var photoSections: some View {
        let photos = (s["photos"] as? [String]) ?? []
        Section(header: Text(L("Подборка · \(photos.count)", "Set · \(photos.count)")), footer: Text(L("Удержи фото, чтобы убрать его из подборки.", "Long-press a photo to remove it."))) {
            LazyVGrid(columns: [GridItem(.flexible(), spacing: 6), GridItem(.flexible(), spacing: 6), GridItem(.flexible(), spacing: 6)], spacing: 6) {
                ForEach(photos, id: \.self) { name in
                    AvraThumb(url: AvraWallpaper.directory.appendingPathComponent(name))
                        .frame(height: 120)
                        .clipShape(RoundedRectangle(cornerRadius: 10))
                        .contextMenu {
                            Button(role: .destructive) {
                                put("photos", photos.filter { $0 != name })
                            } label: { Text(L("Убрать", "Remove")) }
                        }
                }
                Button(action: { picking = 2 }) {
                    RoundedRectangle(cornerRadius: 10).strokeBorder(style: StrokeStyle(lineWidth: 2, dash: [6]))
                        .foregroundColor(theme.secondaryTextColor)
                        .frame(height: 120)
                        .overlay(Image(systemName: "plus").font(.title2).foregroundColor(theme.secondaryTextColor))
                }.buttonStyle(.plain)
            }
            .padding(.vertical, 6)
        }
        Section(header: Text(L("Когда менять", "When to change")), footer: Text(L("Двойной тап по пустому месту в чате — следующее фото. Тап по сообщению работает как обычно.", "Double-tap an empty part of a chat for the next photo. Tapping a message works as usual."))) {
            Picker("", selection: choice("trigger", "tap")) {
                Text(L("По тапу", "On tap")).tag("tap")
                Text(L("По таймеру", "On a timer")).tag("timer")
                Text(L("Оба", "Both")).tag("both")
            }
            .pickerStyle(.segmented)
            if str("trigger", "tap") != "tap" {
                Picker(L("Каждые", "Every"), selection: binding("interval", 900)) {
                    Text(L("1 мин", "1 min")).tag(60.0)
                    Text(L("5 мин", "5 min")).tag(300.0)
                    Text(L("15 мин", "15 min")).tag(900.0)
                    Text(L("30 мин", "30 min")).tag(1800.0)
                    Text(L("1 час", "1 hour")).tag(3600.0)
                }
            }
            Picker(L("Порядок", "Order"), selection: choice("order", "random")) {
                Text(L("Вперемешку", "Shuffled")).tag("random")
                Text(L("По очереди", "In order")).tag("order")
            }
            Picker(L("Переход", "Transition"), selection: choice("transition", "fade")) {
                Text(L("Плавный", "Fade")).tag("fade")
                Text(L("Сразу", "Instant")).tag("none")
            }
        }
    }

    private func sliderRow(_ title: String, _ k: String, _ d: Double, _ range: ClosedRange<Double>, percent: Bool) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            HStack {
                Text(title)
                Spacer()
                Text(percent ? "\(Int(num(k, d) * 100))%" : String(format: "%.2g×", num(k, d))).foregroundColor(theme.secondaryTextColor)
            }
            Slider(value: binding(k, d), in: range)
        }
    }
}

/// A small looping, muted video (wallpaper preview).
struct AvraLoopingVideo: UIViewRepresentable {
    let url: URL
    let rate: Float

    final class PlayerView: UIView {
        override class var layerClass: AnyClass { AVPlayerLayer.self }
        var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
        var looper: AVPlayerLooper?
        var url: URL?
    }

    func makeUIView(context: Context) -> PlayerView {
        let v = PlayerView()
        v.playerLayer.videoGravity = .resizeAspectFill
        return v
    }

    func updateUIView(_ v: PlayerView, context: Context) {
        if v.url != url {
            v.url = url
            let player = AVQueuePlayer()
            player.isMuted = true
            v.looper = AVPlayerLooper(player: player, templateItem: AVPlayerItem(url: url))
            v.playerLayer.player = player
        }
        v.playerLayer.player?.rate = rate
    }
}

/// A downsampled thumbnail of a stored photo.
struct AvraThumb: View {
    let url: URL
    @State private var image: UIImage?

    var body: some View {
        ZStack {
            Color.gray.opacity(0.2)
            if let image = image { Image(uiImage: image).resizable().scaledToFill() }
        }
        .onAppear {
            guard image == nil else { return }
            DispatchQueue.global(qos: .userInitiated).async {
                guard let src = CGImageSourceCreateWithURL(url as CFURL, nil),
                      let cg = CGImageSourceCreateThumbnailAtIndex(src, 0, [kCGImageSourceCreateThumbnailFromImageAlways: true, kCGImageSourceCreateThumbnailWithTransform: true, kCGImageSourceThumbnailMaxPixelSize: 300] as CFDictionary) else { return }
                let ui = UIImage(cgImage: cg)
                DispatchQueue.main.async { image = ui }
            }
        }
    }
}
