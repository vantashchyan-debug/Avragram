import Foundation
import AVFoundation
import SwiftUI
import UniformTypeIdentifiers
import SGSwiftUI

/// Message sent / received sounds. A choice is "" (Telegram's own), "none", "avra_snd_<id>" (bundled,
/// synthesized by tools/make_msg_sounds.py) or "file:<name>" (your own, Application Support/avra_sounds).
/// The global choice can be overridden per theme (theme ⚙︎); the effective one is written to
/// "avra.sound.sent" / "avra.sound.received", which the app's sound player reads.
enum AvraMessageSounds {
    enum Direction: String, CaseIterable { case sent, received }

    struct Sound: Identifiable, Hashable { let id: String; let title: String }
    struct Pack: Identifiable { let id: String; let title: String; let sounds: [Sound] }

    static var packs: [Pack] {
        [
            Pack(id: "soft", title: L("Мягкие", "Soft"), sounds: [
                Sound(id: "avra_snd_bubble", title: L("Пузырь", "Bubble")),
                Sound(id: "avra_snd_drop", title: L("Капля", "Drop")),
                Sound(id: "avra_snd_click", title: L("Щелчок", "Click")),
                Sound(id: "avra_snd_whoosh", title: L("Вжух", "Whoosh")),
            ]),
            Pack(id: "game", title: L("8 бит", "8-bit"), sounds: [
                Sound(id: "avra_snd_pew", title: L("Пиу", "Pew")),
                Sound(id: "avra_snd_coin", title: L("Монетка", "Coin")),
                Sound(id: "avra_snd_jump", title: L("Прыжок", "Jump")),
            ]),
            Pack(id: "melodic", title: L("Мелодичные", "Melodic"), sounds: [
                Sound(id: "avra_snd_bell", title: L("Колокольчик", "Bell")),
                Sound(id: "avra_snd_marimba", title: L("Маримба", "Marimba")),
                Sound(id: "avra_snd_harp", title: L("Арфа", "Harp")),
                Sound(id: "avra_snd_twotone", title: L("Два тона", "Two tones")),
            ]),
            Pack(id: "themes", title: L("Под темы", "For themes"), sounds: [
                Sound(id: "avra_snd_gothic", title: L("Колокол (Готика)", "Church bell (Gothic)")),
                Sound(id: "avra_snd_glitch", title: L("Глитч (Киберпанк)", "Glitch (Cyberpunk)")),
                Sound(id: "avra_snd_windchime", title: L("Ветряной колокольчик (Сакура)", "Wind chime (Sakura)")),
                Sound(id: "avra_snd_digital", title: L("Цифровой писк (Матрица)", "Digital beep (Matrix)")),
            ]),
        ]
    }

    static var directory: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        let dir = base.appendingPathComponent("avra_sounds", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir
    }

    static var customFiles: [String] {
        ((try? FileManager.default.contentsOfDirectory(atPath: directory.path)) ?? []).filter { !$0.hasPrefix(".") }.sorted()
    }

    // MARK: choices

    static func globalKey(_ d: Direction) -> String { "avra.sound.global.\(d.rawValue)" }
    static func themeKey(_ d: Direction, theme: String) -> String { "avra.sound.theme.\(theme).\(d.rawValue)" }

    static func global(_ d: Direction) -> String { UserDefaults.standard.string(forKey: globalKey(d)) ?? "" }
    static func setGlobal(_ d: Direction, _ value: String) {
        UserDefaults.standard.set(value, forKey: globalKey(d))
        refresh()
    }

    /// nil = the theme follows the global choice
    static func themeOverride(_ d: Direction, theme: String) -> String? { UserDefaults.standard.string(forKey: themeKey(d, theme: theme)) }
    static func setThemeOverride(_ d: Direction, theme: String, _ value: String?) {
        if let value = value { UserDefaults.standard.set(value, forKey: themeKey(d, theme: theme)) } else { UserDefaults.standard.removeObject(forKey: themeKey(d, theme: theme)) }
        refresh()
    }

    /// Writes the effective sounds for the current theme (call after a theme change too).
    static func refresh() {
        let theme = UserDefaults.standard.string(forKey: AvraAppearance.styleKey) ?? ""
        for d in Direction.allCases {
            let value = (theme.isEmpty ? nil : themeOverride(d, theme: theme)) ?? global(d)
            UserDefaults.standard.set(value, forKey: "avra.sound.\(d.rawValue)")
        }
    }

    static func title(_ value: String) -> String {
        if value.isEmpty { return L("Как в Telegram", "Telegram default") }
        if value == "none" { return L("Без звука", "Silent") }
        if value.hasPrefix("file:") { return "🎵 " + String(value.dropFirst(5)) }
        return packs.flatMap { $0.sounds }.first { $0.id == value }?.title ?? value
    }

    // MARK: playback

    private static var player: AVAudioPlayer?

    static func preview(_ value: String) {
        let url: URL?
        if value.hasPrefix("file:") {
            url = directory.appendingPathComponent(String(value.dropFirst(5)))
        } else if value.hasPrefix("avra_snd_") {
            url = Bundle.main.url(forResource: value, withExtension: "wav")
        } else {
            url = nil
        }
        guard let url = url else { return }
        try? AVAudioSession.sharedInstance().setCategory(.ambient, options: [.mixWithOthers])
        player = try? AVAudioPlayer(contentsOf: url)
        player?.play()
    }

    // MARK: your own

    /// Imports any audio file: the first 3 seconds, as 16-bit PCM WAV (what system sounds play
    /// reliably). Returns the stored name, or nil if it could not be read.
    static func importFile(_ url: URL) -> String? {
        let scoped = url.startAccessingSecurityScopedResource()
        defer { if scoped { url.stopAccessingSecurityScopedResource() } }
        guard let input = try? AVAudioFile(forReading: url) else { return nil }
        let format = input.processingFormat
        let frames = AVAudioFrameCount(min(Double(input.length), format.sampleRate * 3))
        guard frames > 0, let buffer = AVAudioPCMBuffer(pcmFormat: format, frameCapacity: frames) else { return nil }
        guard (try? input.read(into: buffer, frameCount: frames)) != nil else { return nil }
        let stem = url.deletingPathExtension().lastPathComponent
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: ":", with: "_")
        let name = String(stem.prefix(40)) + ".wav"
        let target = directory.appendingPathComponent(name)
        try? FileManager.default.removeItem(at: target)
        let settings: [String: Any] = [
            AVFormatIDKey: kAudioFormatLinearPCM,
            AVSampleRateKey: format.sampleRate,
            AVNumberOfChannelsKey: format.channelCount,
            AVLinearPCMBitDepthKey: 16,
            AVLinearPCMIsFloatKey: false,
            AVLinearPCMIsBigEndianKey: false
        ]
        do {
            let output = try AVAudioFile(forWriting: target, settings: settings, commonFormat: format.commonFormat, interleaved: format.isInterleaved)
            try output.write(from: buffer)
        } catch {
            try? FileManager.default.removeItem(at: target)
            return nil
        }
        return name
    }

    static func deleteFile(_ name: String) {
        try? FileManager.default.removeItem(at: directory.appendingPathComponent(name))
        for d in Direction.allCases where global(d) == "file:" + name { setGlobal(d, "") }
        refresh()
    }
}

/// Avragram → Appearance → Message sounds; with `theme` set it edits that theme's override.
struct AvraMessageSoundsScreen: View {
    var theme: AvraStyle? = nil
    @Environment(\.sgTheme) var sgTheme
    @State var direction: AvraMessageSounds.Direction = .sent
    @State var tick = 0
    @State var importing = false
    @State var message: String? = nil

    private func current() -> String? {
        if let t = theme { return AvraMessageSounds.themeOverride(direction, theme: t.id) }
        return AvraMessageSounds.global(direction)
    }

    private func choose(_ value: String?) {
        if let t = theme {
            AvraMessageSounds.setThemeOverride(direction, theme: t.id, value)
        } else {
            AvraMessageSounds.setGlobal(direction, value ?? "")
        }
        if let value = value { AvraMessageSounds.preview(value) }
        tick += 1
    }

    var body: some View {
        let selected = current()
        Form {
            Section {
                Picker("", selection: $direction) {
                    Text(L("↑ Отправка", "↑ Sent")).tag(AvraMessageSounds.Direction.sent)
                    Text(L("↓ Получение", "↓ Received")).tag(AvraMessageSounds.Direction.received)
                }
                .pickerStyle(.segmented)
            }
            Section {
                if theme != nil {
                    row(L("Как в общих настройках", "Same as the general setting"), selected == nil) { choose(nil) }
                }
                row(AvraMessageSounds.title(""), selected == "") { choose("") }
                row(AvraMessageSounds.title("none"), selected == "none") { choose("none") }
            }
            ForEach(AvraMessageSounds.packs) { pack in
                Section(header: Text(pack.title)) {
                    ForEach(pack.sounds) { s in
                        row(s.title, selected == s.id) { choose(s.id) }
                    }
                }
            }
            Section(header: Text(L("Свои", "Your own")), footer: Text(L("Любой аудиофайл; берутся первые 3 секунды. Смахни влево, чтобы удалить.", "Any audio file; the first 3 seconds are used. Swipe left to delete."))) {
                ForEach(AvraMessageSounds.customFiles, id: \.self) { name in
                    row("🎵 " + name, selected == "file:" + name) { choose("file:" + name) }
                        .swipeActions {
                            Button(role: .destructive) {
                                AvraMessageSounds.deleteFile(name)
                                tick += 1
                            } label: { Text(L("Удалить", "Delete")) }
                        }
                }
                Button(L("+ Загрузить свой звук", "+ Add your own sound")) { importing = true }
                if let message = message { Text(message).font(.footnote) }
            }
        }
        .id(tick)
        .fileImporter(isPresented: $importing, allowedContentTypes: [UTType.audio]) { result in
            if case let .success(url) = result {
                if let name = AvraMessageSounds.importFile(url) {
                    message = L("Звук добавлен", "Sound added")
                    choose("file:" + name)
                } else {
                    message = L("Не удалось прочитать этот файл", "Could not read this file")
                }
            }
        }
        .sgNavigationTitle(theme.map { L("Звуки: ", "Sounds: ") + $0.title } ?? L("Звуки сообщений", "Message sounds"))
    }

    private func row(_ title: String, _ on: Bool, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            HStack {
                Text(title).foregroundColor(sgTheme.primaryTextColor)
                Spacer()
                if on { Image(systemName: "checkmark").foregroundColor(sgTheme.accentColor) }
            }
        }
    }
}
